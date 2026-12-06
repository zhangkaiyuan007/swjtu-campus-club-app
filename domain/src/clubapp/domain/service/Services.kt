package clubapp.domain.service

import clubapp.domain.codec.PasswordHasher
import clubapp.domain.model.*
import clubapp.domain.policy.ActivityLifecycle
import clubapp.domain.policy.EligibilityEvaluator
import clubapp.domain.port.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Simulated SWJTU Unified Identity Authentication Provider (AUTH-01, NF-03).
 * Replaceable behind IdentityProvider interface for future OAuth2 / CAS integration.
 */
class SimulatedCasIdentityProvider(
    private val userRepo: UserRepository,
    private val auditRepo: AuditRepository,
    private val clock: Clock
) : IdentityProvider {
    override fun authenticate(userId: String, rawPassword: String): UserAccount? {
        val trimmed = userId.trim()
        val account = userRepo.findById(trimmed) ?: return null
        val ok = PasswordHasher.verify(rawPassword, account.passwordHash)
        if (ok) {
            auditRepo.append(
                AuditEntry(
                    id = UUID.randomUUID().toString(),
                    actorId = account.userId,
                    action = "SSO_SIGN_IN",
                    targetType = "USER",
                    targetId = account.userId,
                    detail = "Authenticated via simulated SWJTU SSO",
                    createdAt = clock.instant()
                )
            )
            return account
        }
        return null
    }
}

/**
 * Per-activity striped Mutex registry shared between RegistrationService and ActivityService
 * so seat allocation, cancellations, and capacity increases are 100% serialized (NF-02).
 */
class ActivityLockRegistry {
    private val locks = ConcurrentHashMap<String, Mutex>()
    fun mutexFor(activityId: String): Mutex = locks.computeIfAbsent(activityId) { Mutex() }
}

class RegistrationService(
    private val txRunner: TransactionRunner,
    private val locks: ActivityLockRegistry,
    private val activityRepo: ActivityRepository,
    private val clubRepo: ClubRepository,
    private val userRepo: UserRepository,
    private val regRepo: RegistrationRepository,
    private val notiRepo: NotificationRepository,
    private val auditRepo: AuditRepository,
    private val clock: Clock
) {

    suspend fun register(activityId: String, studentId: String): RegistrationOutcome {
        val mutex = locks.mutexFor(activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val activity = activityRepo.findById(activityId)
                    ?: return@inTransaction RegistrationOutcome.NotPublishedOrCancelled
                if (activity.storedState != StoredActivityState.PUBLISHED) {
                    return@inTransaction RegistrationOutcome.NotPublishedOrCancelled
                }

                val existing = regRepo.findActiveForStudent(activityId, studentId)
                if (existing != null) {
                    return@inTransaction RegistrationOutcome.AlreadyRegistered(existing)
                }

                if (!now.isBefore(activity.registrationDeadline) || !now.isBefore(activity.startTime)) {
                    return@inTransaction RegistrationOutcome.DeadlinePassed
                }

                val ctx = userRepo.resolveRoleContext(studentId)
                    ?: return@inTransaction RegistrationOutcome.NotPublishedOrCancelled
                val elig = EligibilityEvaluator.evaluate(
                    user = ctx.user,
                    rule = activity.eligibility,
                    isMemberOfClub = activity.clubId in ctx.memberClubIds
                )
                if (!elig.eligible) {
                    return@inTransaction RegistrationOutcome.Ineligible(elig.reasonEn, elig.reasonZh)
                }

                val club = clubRepo.findById(activity.clubId)
                val prefix = club?.code ?: "ACT"
                val refCode = "$prefix-${randomRefSuffix()}"
                val confirmedCount = regRepo.countConfirmed(activityId)

                if (confirmedCount < activity.capacity) {
                    val reg = Registration(
                        id = UUID.randomUUID().toString(),
                        refCode = refCode,
                        activityId = activityId,
                        studentId = studentId,
                        studentNameEn = ctx.user.nameEn,
                        studentNameZh = ctx.user.nameZh,
                        collegeEn = ctx.user.collegeEn,
                        collegeZh = ctx.user.collegeZh,
                        status = RegistrationStatus.REGISTERED,
                        createdAt = now,
                        hasUnreadChange = false,
                        reminderOffsets = listOf("1h")
                    )
                    regRepo.insert(reg)
                    auditRepo.append(
                        AuditEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = studentId,
                            action = "REGISTER_CONFIRMED",
                            targetType = "ACTIVITY",
                            targetId = activityId,
                            detail = "Ref ${reg.refCode}",
                            createdAt = now
                        )
                    )
                    RegistrationOutcome.Confirmed(reg)
                } else {
                    val reg = Registration(
                        id = UUID.randomUUID().toString(),
                        refCode = refCode,
                        activityId = activityId,
                        studentId = studentId,
                        studentNameEn = ctx.user.nameEn,
                        studentNameZh = ctx.user.nameZh,
                        collegeEn = ctx.user.collegeEn,
                        collegeZh = ctx.user.collegeZh,
                        status = RegistrationStatus.WAITLISTED,
                        createdAt = now,
                        hasUnreadChange = false,
                        reminderOffsets = listOf("1h")
                    )
                    regRepo.insert(reg)
                    val pos = regRepo.findWaitlistOrdered(activityId).indexOfFirst { it.id == reg.id } + 1
                    RegistrationOutcome.Waitlisted(reg, pos.coerceAtLeast(1))
                }
            }
        }
    }

    suspend fun cancelByStudent(regId: String, studentId: String): MutationOutcome {
        val regSnapshot = txRunner.inTransaction { regRepo.findById(regId) }
            ?: return MutationOutcome.NotFound
        if (regSnapshot.studentId != studentId) return MutationOutcome.Forbidden

        val mutex = locks.mutexFor(regSnapshot.activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val reg = regRepo.findById(regId) ?: return@inTransaction MutationOutcome.NotFound
                if (reg.studentId != studentId) return@inTransaction MutationOutcome.Forbidden
                val act = activityRepo.findById(reg.activityId) ?: return@inTransaction MutationOutcome.NotFound
                if (!now.isBefore(act.registrationDeadline)) {
                    return@inTransaction MutationOutcome.ValidationFailed(
                        "Registration deadline has passed",
                        "报名截止时间已过，无法退票"
                    )
                }
                regRepo.update(reg.copy(status = RegistrationStatus.CANCELLED_BY_STUDENT, reminderOffsets = emptyList()))
                val promoted = promoteWaitlistInTx(act, now)
                MutationOutcome.Success(promoted)
            }
        }
    }

    suspend fun updateReminders(regId: String, studentId: String, offsets: List<String>): MutationOutcome {
        val allowed = setOf("1d", "3h", "1h", "30m")
        val clean = offsets.filter { it in allowed }.distinct().take(3)
        return txRunner.inTransaction {
            val reg = regRepo.findById(regId) ?: return@inTransaction MutationOutcome.NotFound
            if (reg.studentId != studentId) return@inTransaction MutationOutcome.Forbidden
            regRepo.update(reg.copy(reminderOffsets = clean))
            MutationOutcome.Success()
        }
    }

    /**
     * Must be called inside both the activity's striped Mutex and an active DB transaction.
     */
    fun promoteWaitlistInTx(activity: Activity, now: Instant): Int {
        if (activity.storedState != StoredActivityState.PUBLISHED || !now.isBefore(activity.startTime)) return 0
        var confirmed = regRepo.countConfirmed(activity.id)
        val queue = regRepo.findWaitlistOrdered(activity.id)
        var promoted = 0
        for (candidate in queue) {
            if (confirmed >= activity.capacity) break
            regRepo.update(candidate.copy(status = RegistrationStatus.REGISTERED, hasUnreadChange = true))
            confirmed++
            promoted++
            notiRepo.insert(
                NotificationItem(
                    id = UUID.randomUUID().toString(),
                    recipientId = candidate.studentId,
                    type = "WAITLIST_PROMOTED",
                    titleEn = "Waitlist Confirmed · ${activity.titleEn}",
                    titleZh = "候补转正 · ${activity.titleZh}",
                    bodyEn = "Pass ${candidate.refCode} is now active",
                    bodyZh = "名额已释放，电子票 ${candidate.refCode} 已自动签发",
                    activityId = activity.id,
                    unread = true,
                    createdAt = now
                )
            )
        }
        return promoted
    }

    private fun randomRefSuffix(): String {
        val chars = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        return buildString(4) { repeat(4) { append(chars[Random.nextInt(chars.length)]) } }
    }
}

class ActivityService(
    private val txRunner: TransactionRunner,
    private val locks: ActivityLockRegistry,
    private val activityRepo: ActivityRepository,
    private val clubRepo: ClubRepository,
    private val regRepo: RegistrationRepository,
    private val notiRepo: NotificationRepository,
    private val auditRepo: AuditRepository,
    private val registrationService: RegistrationService,
    private val clock: Clock
) {

    data class CreateCommand(
        val clubId: String,
        val title: String,
        val category: ActivityCategory,
        val vibe: VibeTheme,
        val zoneId: String,
        val location: String,
        val startTime: Instant,
        val endTime: Instant,
        val deadline: Instant,
        val capacity: Int,
        val requirements: String,
        val intro: String,
        val saveAsDraft: Boolean
    )

    suspend fun createActivity(actor: UserRoleContext, cmd: CreateCommand): Result<Activity> {
        if (!actor.canManageClub(cmd.clubId)) {
            return Result.failure(IllegalAccessException("Forbidden"))
        }
        val now = clock.instant()
        if (!cmd.saveAsDraft) {
            val err = ActivityLifecycle.validateForSubmission(
                title = cmd.title,
                location = cmd.location,
                intro = cmd.intro,
                requirements = cmd.requirements,
                capacity = cmd.capacity,
                deadline = cmd.deadline,
                start = cmd.startTime,
                end = cmd.endTime,
                now = now
            )
            if (err != null) return Result.failure(IllegalArgumentException(err.second))
        }

        return txRunner.inTransaction {
            val club = clubRepo.findById(cmd.clubId) ?: return@inTransaction Result.failure(IllegalArgumentException("Club not found"))
            val cover = when (cmd.category) {
                ActivityCategory.ARTS -> "/assets/covers/cover_guitar.jpg"
                ActivityCategory.SPORTS -> "/assets/covers/cover_bball.jpg"
                ActivityCategory.LITERATURE -> "/assets/covers/cover_zine.jpg"
                else -> "/assets/covers/cover_acm.jpg"
            }
            val shortCode = "${club.code}-${Random.nextInt(1000, 9999)}"
            val state = if (cmd.saveAsDraft) StoredActivityState.DRAFT else StoredActivityState.PENDING_REVIEW
            val act = Activity(
                id = "act-${UUID.randomUUID().toString().take(8)}",
                shortCode = shortCode,
                clubId = cmd.clubId,
                titleEn = cmd.title.trim(),
                titleZh = cmd.title.trim(),
                category = cmd.category,
                vibe = cmd.vibe,
                zoneId = cmd.zoneId.ifBlank { "x3" },
                coverPath = cover,
                locationEn = cmd.location.trim(),
                locationZh = cmd.location.trim(),
                prevLocationEn = null,
                prevLocationZh = null,
                startTime = cmd.startTime,
                endTime = cmd.endTime,
                registrationDeadline = cmd.deadline,
                capacity = cmd.capacity.coerceIn(1, 5000),
                storedState = state,
                eligibility = EligibilityRule(),
                requirementTextEn = cmd.requirements.trim().ifBlank { "Open to all SWJTU students" },
                requirementTextZh = cmd.requirements.trim().ifBlank { "全校学生" },
                introEn = cmd.intro.trim(),
                introZh = cmd.intro.trim(),
                returnReason = null,
                cancelReason = null,
                createdBy = actor.user.userId,
                createdAt = now
            )
            activityRepo.insert(act)
            auditRepo.append(
                AuditEntry(
                    id = UUID.randomUUID().toString(),
                    actorId = actor.user.userId,
                    action = if (cmd.saveAsDraft) "SAVE_DRAFT" else "SUBMIT_REVIEW",
                    targetType = "ACTIVITY",
                    targetId = act.id,
                    detail = act.shortCode,
                    createdAt = now
                )
            )
            Result.success(act)
        }
    }

    suspend fun submitDraft(actor: UserRoleContext, activityId: String): MutationOutcome {
        return txRunner.inTransaction {
            val now = clock.instant()
            val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
            if (!actor.canManageClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
            if (act.storedState != StoredActivityState.DRAFT && act.storedState != StoredActivityState.RETURNED) {
                return@inTransaction MutationOutcome.ValidationFailed("Only drafts or returned items can be submitted", "仅草稿或退回状态可提交审核")
            }
            val err = ActivityLifecycle.validateForSubmission(
                act.titleZh, act.locationZh, act.introZh, act.requirementTextZh,
                act.capacity, act.registrationDeadline, act.startTime, act.endTime, now
            )
            if (err != null) return@inTransaction MutationOutcome.ValidationFailed(err.first, err.second)
            activityRepo.update(act.copy(storedState = StoredActivityState.PENDING_REVIEW, returnReason = null))
            MutationOutcome.Success()
        }
    }

    suspend fun approve(actor: UserRoleContext, activityId: String): MutationOutcome {
        val mutex = locks.mutexFor(activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
                if (!actor.canReviewClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
                if (act.storedState != StoredActivityState.PENDING_REVIEW) {
                    return@inTransaction MutationOutcome.ValidationFailed("Already reviewed", "该活动已被处理")
                }
                if (!now.isBefore(act.registrationDeadline)) {
                    return@inTransaction MutationOutcome.ValidationFailed("Deadline has already passed", "报名截止时间已过，请退回修改时间")
                }
                activityRepo.update(act.copy(storedState = StoredActivityState.PUBLISHED, returnReason = null))
                notiRepo.insert(
                    NotificationItem(
                        id = UUID.randomUUID().toString(),
                        recipientId = act.createdBy,
                        type = "REVIEW_APPROVED",
                        titleEn = "Approved · ${act.titleEn}",
                        titleZh = "审核通过 · ${act.titleZh}",
                        bodyEn = "QR code ${act.shortCode} is now live",
                        bodyZh = "二维码 ${act.shortCode} 已自动签发并上架",
                        activityId = act.id,
                        unread = true,
                        createdAt = now
                    )
                )
                auditRepo.append(
                    AuditEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = actor.user.userId,
                        action = "APPROVE_ACTIVITY",
                        targetType = "ACTIVITY",
                        targetId = act.id,
                        detail = "Published & QR active (${act.shortCode})",
                        createdAt = now
                    )
                )
                MutationOutcome.Success()
            }
        }
    }

    suspend fun returnForRevision(actor: UserRoleContext, activityId: String, reason: String): MutationOutcome {
        val clean = reason.trim()
        if (clean.length < 10) {
            return MutationOutcome.ValidationFailed("Reason must be at least 10 characters", "退回意见需不少于 10 个字符")
        }
        val mutex = locks.mutexFor(activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
                if (!actor.canReviewClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
                if (act.storedState != StoredActivityState.PENDING_REVIEW) {
                    return@inTransaction MutationOutcome.ValidationFailed("Not pending review", "当前不在待审状态")
                }
                activityRepo.update(act.copy(storedState = StoredActivityState.RETURNED, returnReason = clean))
                notiRepo.insert(
                    NotificationItem(
                        id = UUID.randomUUID().toString(),
                        recipientId = act.createdBy,
                        type = "REVIEW_RETURNED",
                        titleEn = "Returned · ${act.titleEn}",
                        titleZh = "退回修改 · ${act.titleZh}",
                        bodyEn = clean,
                        bodyZh = clean,
                        activityId = act.id,
                        unread = true,
                        createdAt = now
                    )
                )
                auditRepo.append(
                    AuditEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = actor.user.userId,
                        action = "RETURN_ACTIVITY",
                        targetType = "ACTIVITY",
                        targetId = act.id,
                        detail = clean,
                        createdAt = now
                    )
                )
                MutationOutcome.Success()
            }
        }
    }

    suspend fun increaseCapacity(actor: UserRoleContext, activityId: String, delta: Int): MutationOutcome {
        if (delta <= 0) return MutationOutcome.ValidationFailed("Increase must be positive", "扩充名额需大于 0")
        val mutex = locks.mutexFor(activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
                if (!actor.canManageClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
                if (act.storedState != StoredActivityState.PUBLISHED) {
                    return@inTransaction MutationOutcome.ValidationFailed("Only published events can expand capacity", "仅已发布活动可扩容")
                }
                val newCap = (act.capacity + delta).coerceAtMost(5000)
                val updated = act.copy(capacity = newCap)
                activityRepo.update(updated)
                val promoted = registrationService.promoteWaitlistInTx(updated, now)
                auditRepo.append(
                    AuditEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = actor.user.userId,
                        action = "INCREASE_CAPACITY",
                        targetType = "ACTIVITY",
                        targetId = act.id,
                        detail = "${act.capacity} -> $newCap (promoted=$promoted)",
                        createdAt = now
                    )
                )
                MutationOutcome.Success(promoted)
            }
        }
    }

    suspend fun extendDeadlineHours(actor: UserRoleContext, activityId: String, hours: Long): MutationOutcome {
        return txRunner.inTransaction {
            val now = clock.instant()
            val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
            if (!actor.canManageClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
            if (act.storedState != StoredActivityState.PUBLISHED) {
                return@inTransaction MutationOutcome.ValidationFailed("Activity is not published", "仅已发布活动可延期")
            }
            val candidate = act.registrationDeadline.plusSeconds(hours * 3600)
            val capped = if (candidate.isAfter(act.startTime.minusSeconds(1800))) {
                act.startTime.minusSeconds(1800)
            } else candidate
            if (!capped.isAfter(act.registrationDeadline)) {
                return@inTransaction MutationOutcome.ValidationFailed("Deadline already near start time", "已接近开场时间，无法继续顺延")
            }
            activityRepo.update(act.copy(registrationDeadline = capped))
            auditRepo.append(
                AuditEntry(
                    id = UUID.randomUUID().toString(),
                    actorId = actor.user.userId,
                    action = "EXTEND_DEADLINE",
                    targetType = "ACTIVITY",
                    targetId = act.id,
                    detail = "${act.registrationDeadline} -> $capped",
                    createdAt = now
                )
            )
            MutationOutcome.Success()
        }
    }

    suspend fun changeLocation(actor: UserRoleContext, activityId: String, newLocation: String): MutationOutcome {
        val clean = newLocation.trim()
        if (clean.isBlank()) return MutationOutcome.ValidationFailed("Location cannot be blank", "新地点不能为空")
        return txRunner.inTransaction {
            val now = clock.instant()
            val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
            if (!actor.canManageClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
            if (!now.isBefore(act.startTime)) {
                return@inTransaction MutationOutcome.ValidationFailed("Activity already started", "活动已开始，无法改地点")
            }
            val updated = act.copy(
                prevLocationEn = act.locationEn,
                prevLocationZh = act.locationZh,
                locationEn = clean,
                locationZh = clean
            )
            activityRepo.update(updated)
            regRepo.markUnreadChangeForActivity(activityId)
            val activeRegs = regRepo.findByActivity(activityId).filter {
                it.status == RegistrationStatus.REGISTERED || it.status == RegistrationStatus.WAITLISTED
            }
            for (r in activeRegs) {
                notiRepo.insert(
                    NotificationItem(
                        id = UUID.randomUUID().toString(),
                        recipientId = r.studentId,
                        type = "LOCATION_CHANGE",
                        titleEn = "Venue Changed · ${act.titleEn}",
                        titleZh = "地点变更 · ${act.titleZh}",
                        bodyEn = "${act.locationEn} → $clean",
                        bodyZh = "${act.locationZh} → $clean",
                        activityId = act.id,
                        unread = true,
                        createdAt = now
                    )
                )
            }
            auditRepo.append(
                AuditEntry(
                    id = UUID.randomUUID().toString(),
                    actorId = actor.user.userId,
                    action = "CHANGE_LOCATION",
                    targetType = "ACTIVITY",
                    targetId = act.id,
                    detail = "${act.locationZh} -> $clean",
                    createdAt = now
                )
            )
            MutationOutcome.Success()
        }
    }

    suspend fun cancelActivity(actor: UserRoleContext, activityId: String, reason: String): MutationOutcome {
        val clean = reason.trim()
        if (clean.length < 2) return MutationOutcome.ValidationFailed("Reason required", "请填写取消原因")
        val mutex = locks.mutexFor(activityId)
        return mutex.withLock {
            txRunner.inTransaction {
                val now = clock.instant()
                val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
                if (!actor.canManageClub(act.clubId) && !actor.canReviewClub(act.clubId)) {
                    return@inTransaction MutationOutcome.Forbidden
                }
                if (!now.isBefore(act.startTime)) {
                    return@inTransaction MutationOutcome.ValidationFailed("Activity already started", "活动已开始，无法取消")
                }
                activityRepo.update(act.copy(storedState = StoredActivityState.CANCELLED, cancelReason = clean))
                val affected = regRepo.findByActivity(activityId).filter {
                    it.status == RegistrationStatus.REGISTERED || it.status == RegistrationStatus.WAITLISTED
                }
                regRepo.cancelAllForActivity(activityId)
                for (r in affected) {
                    notiRepo.insert(
                        NotificationItem(
                            id = UUID.randomUUID().toString(),
                            recipientId = r.studentId,
                            type = "CANCELLED",
                            titleEn = "Cancelled · ${act.titleEn}",
                            titleZh = "活动取消 · ${act.titleZh}",
                            bodyEn = clean,
                            bodyZh = clean,
                            activityId = act.id,
                            unread = true,
                            createdAt = now
                        )
                    )
                }
                auditRepo.append(
                    AuditEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = actor.user.userId,
                        action = "CANCEL_ACTIVITY",
                        targetType = "ACTIVITY",
                        targetId = act.id,
                        detail = clean,
                        createdAt = now
                    )
                )
                MutationOutcome.Success()
            }
        }
    }

    suspend fun updateTheme(actor: UserRoleContext, activityId: String, vibe: VibeTheme): MutationOutcome {
        return txRunner.inTransaction {
            val act = activityRepo.findById(activityId) ?: return@inTransaction MutationOutcome.NotFound
            if (!actor.canManageClub(act.clubId)) return@inTransaction MutationOutcome.Forbidden
            activityRepo.update(act.copy(vibe = vibe))
            MutationOutcome.Success()
        }
    }
}

/**
 * Idempotent Reminder Dispatcher (MY-02): fires due reminders once even across restarts.
 */
class ReminderDispatcher(
    private val txRunner: TransactionRunner,
    private val regRepo: RegistrationRepository,
    private val notiRepo: NotificationRepository,
    private val clock: Clock
) {
    suspend fun dispatchDueReminders(): Int {
        return txRunner.inTransaction {
            val now = clock.instant()
            val dueList = regRepo.findDueUndispatchedReminders(now)
            for (due in dueList) {
                notiRepo.insert(
                    NotificationItem(
                        id = UUID.randomUUID().toString(),
                        recipientId = due.studentId,
                        type = "REMINDER",
                        titleEn = "Reminder (${due.offsetKey}) · ${due.activity.titleEn}",
                        titleZh = "行前提醒 (${due.offsetKey}) · ${due.activity.titleZh}",
                        bodyEn = due.activity.locationEn,
                        bodyZh = due.activity.locationZh,
                        activityId = due.activity.id,
                        unread = true,
                        createdAt = now
                    )
                )
                regRepo.markReminderDispatched(due.regId, due.offsetKey, now)
            }
            dueList.size
        }
    }
}
