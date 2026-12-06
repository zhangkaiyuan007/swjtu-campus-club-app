package clubapp.database

import clubapp.domain.model.*
import clubapp.domain.port.*
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant

class CampusDbHandle internal constructor(internal val exposedDb: Database)

class ExposedTransactionRunner(private val handle: CampusDbHandle) : TransactionRunner {
    override suspend fun <T> inTransaction(block: () -> T): T {
        return transaction(handle.exposedDb) {
            block()
        }
    }
}

class ExposedUserRepository : UserRepository {
    private fun ResultRow.toUser() = UserAccount(
        userId = this[UsersTable.userId],
        passwordHash = this[UsersTable.passwordHash],
        nameEn = this[UsersTable.nameEn],
        nameZh = this[UsersTable.nameZh],
        initials = this[UsersTable.initials],
        yearOfStudy = this[UsersTable.yearOfStudy],
        campus = this[UsersTable.campus],
        collegeEn = this[UsersTable.collegeEn],
        collegeZh = this[UsersTable.collegeZh],
        isAdmin = this[UsersTable.isAdmin]
    )

    override fun findById(userId: String): UserAccount? =
        UsersTable.selectAll().where { UsersTable.userId eq userId }.singleOrNull()?.toUser()

    override fun findAll(): List<UserAccount> =
        UsersTable.selectAll().orderBy(UsersTable.userId to SortOrder.ASC).map { it.toUser() }

    override fun resolveRoleContext(userId: String): UserRoleContext? {
        val user = findById(userId) ?: return null
        val rows = ClubRolesTable.selectAll().where { ClubRolesTable.userId eq userId }.toList()
        val officers = rows.filter { it[ClubRolesTable.roleType] == "OFFICER" }.map { it[ClubRolesTable.clubId] }.toSet()
        val teachers = rows.filter { it[ClubRolesTable.roleType] == "TEACHER" }.map { it[ClubRolesTable.clubId] }.toSet()
        val members = rows.filter { it[ClubRolesTable.roleType] == "MEMBER" }.map { it[ClubRolesTable.clubId] }.toSet()
        return UserRoleContext(user, officers, teachers, members)
    }

    override fun insert(user: UserAccount) {
        UsersTable.insert {
            it[userId] = user.userId
            it[passwordHash] = user.passwordHash
            it[nameEn] = user.nameEn
            it[nameZh] = user.nameZh
            it[initials] = user.initials
            it[yearOfStudy] = user.yearOfStudy
            it[campus] = user.campus
            it[collegeEn] = user.collegeEn
            it[collegeZh] = user.collegeZh
            it[isAdmin] = user.isAdmin
        }
    }
}

class ExposedClubRepository : ClubRepository {
    private fun ResultRow.toClub() = Club(
        id = this[ClubsTable.id],
        code = this[ClubsTable.code],
        colorHex = this[ClubsTable.colorHex],
        nameEn = this[ClubsTable.nameEn],
        nameZh = this[ClubsTable.nameZh],
        category = ActivityCategory.valueOf(this[ClubsTable.category]),
        rankTagEn = this[ClubsTable.rankTagEn],
        rankTagZh = this[ClubsTable.rankTagZh],
        advisorUnitEn = this[ClubsTable.advisorUnitEn],
        advisorUnitZh = this[ClubsTable.advisorUnitZh],
        descEn = this[ClubsTable.descEn],
        descZh = this[ClubsTable.descZh],
        membersCount = this[ClubsTable.membersCount],
        recruiting = this[ClubsTable.recruiting],
        recruitNoteEn = this[ClubsTable.recruitNoteEn],
        recruitNoteZh = this[ClubsTable.recruitNoteZh],
        active = this[ClubsTable.active]
    )

    override fun findById(clubId: String): Club? =
        ClubsTable.selectAll().where { ClubsTable.id eq clubId }.singleOrNull()?.toClub()

    override fun findAllActive(): List<Club> =
        ClubsTable.selectAll()
            .where { ClubsTable.active eq true }
            .orderBy(ClubsTable.membersCount to SortOrder.DESC, ClubsTable.id to SortOrder.ASC)
            .map { it.toClub() }

    override fun search(query: String?, category: ActivityCategory?, recruitingOnly: Boolean): List<Club> {
        val q = query?.trim()?.lowercase().orEmpty()
        return findAllActive().filter { c ->
            (category == null || c.category == category) &&
                (!recruitingOnly || c.recruiting) &&
                (q.isEmpty() ||
                    c.nameEn.lowercase().contains(q) ||
                    c.nameZh.lowercase().contains(q) ||
                    c.code.lowercase().contains(q) ||
                    c.advisorUnitZh.lowercase().contains(q))
        }
    }
}

class ExposedActivityRepository : ActivityRepository {
    internal fun ResultRow.toActivity(): Activity {
        val years = this[ActivitiesTable.allowedYearsCsv]
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
        return Activity(
            id = this[ActivitiesTable.id],
            shortCode = this[ActivitiesTable.shortCode],
            clubId = this[ActivitiesTable.clubId],
            titleEn = this[ActivitiesTable.titleEn],
            titleZh = this[ActivitiesTable.titleZh],
            category = ActivityCategory.valueOf(this[ActivitiesTable.category]),
            vibe = VibeTheme.fromId(this[ActivitiesTable.vibe]),
            zoneId = this[ActivitiesTable.zoneId],
            coverPath = this[ActivitiesTable.coverPath],
            locationEn = this[ActivitiesTable.locationEn],
            locationZh = this[ActivitiesTable.locationZh],
            prevLocationEn = this[ActivitiesTable.prevLocationEn],
            prevLocationZh = this[ActivitiesTable.prevLocationZh],
            startTime = Instant.ofEpochMilli(this[ActivitiesTable.startEpochMs]),
            endTime = Instant.ofEpochMilli(this[ActivitiesTable.endEpochMs]),
            registrationDeadline = Instant.ofEpochMilli(this[ActivitiesTable.deadlineEpochMs]),
            capacity = this[ActivitiesTable.capacity],
            storedState = StoredActivityState.valueOf(this[ActivitiesTable.storedState]),
            eligibility = EligibilityRule(
                allowedCampus = this[ActivitiesTable.allowedCampus],
                allowedYears = years,
                membersOnly = this[ActivitiesTable.membersOnly]
            ),
            requirementTextEn = this[ActivitiesTable.requirementTextEn],
            requirementTextZh = this[ActivitiesTable.requirementTextZh],
            introEn = this[ActivitiesTable.introEn],
            introZh = this[ActivitiesTable.introZh],
            returnReason = this[ActivitiesTable.returnReason],
            cancelReason = this[ActivitiesTable.cancelReason],
            createdBy = this[ActivitiesTable.createdBy],
            createdAt = Instant.ofEpochMilli(this[ActivitiesTable.createdAtMs])
        )
    }

    override fun findById(id: String): Activity? =
        ActivitiesTable.selectAll().where { ActivitiesTable.id eq id }.singleOrNull()?.toActivity()

    override fun findByShortCode(shortCode: String): Activity? =
        ActivitiesTable.selectAll()
            .where { ActivitiesTable.shortCode eq shortCode.trim().uppercase() }
            .singleOrNull()?.toActivity()

    override fun findAllPublishedAndCancelled(): List<Activity> =
        ActivitiesTable.selectAll()
            .where {
                (ActivitiesTable.storedState eq StoredActivityState.PUBLISHED.name) or
                    (ActivitiesTable.storedState eq StoredActivityState.CANCELLED.name)
            }
            .orderBy(ActivitiesTable.startEpochMs to SortOrder.ASC)
            .map { it.toActivity() }

    override fun findByClubIds(clubIds: Set<String>): List<Activity> {
        if (clubIds.isEmpty()) return emptyList()
        return ActivitiesTable.selectAll()
            .where { ActivitiesTable.clubId inList clubIds }
            .orderBy(ActivitiesTable.createdAtMs to SortOrder.DESC)
            .map { it.toActivity() }
    }

    override fun findPendingByClubIds(clubIds: Set<String>): List<Activity> {
        if (clubIds.isEmpty()) return emptyList()
        return ActivitiesTable.selectAll()
            .where {
                (ActivitiesTable.clubId inList clubIds) and
                    (ActivitiesTable.storedState eq StoredActivityState.PENDING_REVIEW.name)
            }
            .orderBy(ActivitiesTable.createdAtMs to SortOrder.ASC)
            .map { it.toActivity() }
    }

    override fun insert(activity: Activity) {
        ActivitiesTable.insert {
            it[id] = activity.id
            it[shortCode] = activity.shortCode
            it[clubId] = activity.clubId
            it[titleEn] = activity.titleEn
            it[titleZh] = activity.titleZh
            it[category] = activity.category.name
            it[vibe] = activity.vibe.id
            it[zoneId] = activity.zoneId
            it[coverPath] = activity.coverPath
            it[locationEn] = activity.locationEn
            it[locationZh] = activity.locationZh
            it[prevLocationEn] = activity.prevLocationEn
            it[prevLocationZh] = activity.prevLocationZh
            it[startEpochMs] = activity.startTime.toEpochMilli()
            it[endEpochMs] = activity.endTime.toEpochMilli()
            it[deadlineEpochMs] = activity.registrationDeadline.toEpochMilli()
            it[capacity] = activity.capacity
            it[storedState] = activity.storedState.name
            it[allowedCampus] = activity.eligibility.allowedCampus
            it[allowedYearsCsv] = activity.eligibility.allowedYears.joinToString(",")
            it[membersOnly] = activity.eligibility.membersOnly
            it[requirementTextEn] = activity.requirementTextEn
            it[requirementTextZh] = activity.requirementTextZh
            it[introEn] = activity.introEn
            it[introZh] = activity.introZh
            it[returnReason] = activity.returnReason
            it[cancelReason] = activity.cancelReason
            it[createdBy] = activity.createdBy
            it[createdAtMs] = activity.createdAt.toEpochMilli()
        }
    }

    override fun update(activity: Activity) {
        ActivitiesTable.update({ ActivitiesTable.id eq activity.id }) {
            it[titleEn] = activity.titleEn
            it[titleZh] = activity.titleZh
            it[vibe] = activity.vibe.id
            it[locationEn] = activity.locationEn
            it[locationZh] = activity.locationZh
            it[prevLocationEn] = activity.prevLocationEn
            it[prevLocationZh] = activity.prevLocationZh
            it[startEpochMs] = activity.startTime.toEpochMilli()
            it[endEpochMs] = activity.endTime.toEpochMilli()
            it[deadlineEpochMs] = activity.registrationDeadline.toEpochMilli()
            it[capacity] = activity.capacity
            it[storedState] = activity.storedState.name
            it[returnReason] = activity.returnReason
            it[cancelReason] = activity.cancelReason
        }
    }
}

class ExposedRegistrationRepository(private val actRepo: ExposedActivityRepository) : RegistrationRepository {
    private fun ResultRow.toReg() = Registration(
        id = this[RegistrationsTable.id],
        refCode = this[RegistrationsTable.refCode],
        activityId = this[RegistrationsTable.activityId],
        studentId = this[RegistrationsTable.studentId],
        studentNameEn = this[RegistrationsTable.studentNameEn],
        studentNameZh = this[RegistrationsTable.studentNameZh],
        collegeEn = this[RegistrationsTable.collegeEn],
        collegeZh = this[RegistrationsTable.collegeZh],
        status = RegistrationStatus.valueOf(this[RegistrationsTable.status]),
        createdAt = Instant.ofEpochMilli(this[RegistrationsTable.createdAtMs]),
        hasUnreadChange = this[RegistrationsTable.hasUnreadChange],
        reminderOffsets = this[RegistrationsTable.reminderOffsetsCsv]
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    )

    override fun findActiveForStudent(activityId: String, studentId: String): Registration? =
        RegistrationsTable.selectAll()
            .where {
                (RegistrationsTable.activityId eq activityId) and
                    (RegistrationsTable.studentId eq studentId) and
                    ((RegistrationsTable.status eq RegistrationStatus.REGISTERED.name) or
                        (RegistrationsTable.status eq RegistrationStatus.WAITLISTED.name))
            }
            .firstOrNull()?.toReg()

    override fun findById(regId: String): Registration? =
        RegistrationsTable.selectAll().where { RegistrationsTable.id eq regId }.singleOrNull()?.toReg()

    override fun findByStudent(studentId: String): List<Registration> =
        RegistrationsTable.selectAll()
            .where { RegistrationsTable.studentId eq studentId }
            .orderBy(RegistrationsTable.createdAtMs to SortOrder.DESC)
            .map { it.toReg() }

    override fun findByActivity(activityId: String): List<Registration> =
        RegistrationsTable.selectAll()
            .where { RegistrationsTable.activityId eq activityId }
            .orderBy(RegistrationsTable.createdAtMs to SortOrder.ASC)
            .map { it.toReg() }

    override fun countConfirmed(activityId: String): Int =
        RegistrationsTable.selectAll()
            .where {
                (RegistrationsTable.activityId eq activityId) and
                    (RegistrationsTable.status eq RegistrationStatus.REGISTERED.name)
            }
            .count().toInt()

    override fun findWaitlistOrdered(activityId: String): List<Registration> =
        RegistrationsTable.selectAll()
            .where {
                (RegistrationsTable.activityId eq activityId) and
                    (RegistrationsTable.status eq RegistrationStatus.WAITLISTED.name)
            }
            .orderBy(RegistrationsTable.createdAtMs to SortOrder.ASC, RegistrationsTable.id to SortOrder.ASC)
            .map { it.toReg() }

    override fun insert(registration: Registration) {
        RegistrationsTable.insert {
            it[id] = registration.id
            it[refCode] = registration.refCode
            it[activityId] = registration.activityId
            it[studentId] = registration.studentId
            it[studentNameEn] = registration.studentNameEn
            it[studentNameZh] = registration.studentNameZh
            it[collegeEn] = registration.collegeEn
            it[collegeZh] = registration.collegeZh
            it[status] = registration.status.name
            it[createdAtMs] = registration.createdAt.toEpochMilli()
            it[hasUnreadChange] = registration.hasUnreadChange
            it[reminderOffsetsCsv] = registration.reminderOffsets.joinToString(",")
        }
    }

    override fun update(registration: Registration) {
        RegistrationsTable.update({ RegistrationsTable.id eq registration.id }) {
            it[status] = registration.status.name
            it[hasUnreadChange] = registration.hasUnreadChange
            it[reminderOffsetsCsv] = registration.reminderOffsets.joinToString(",")
        }
    }

    override fun markUnreadChangeForActivity(activityId: String) {
        RegistrationsTable.update({
            (RegistrationsTable.activityId eq activityId) and
                ((RegistrationsTable.status eq RegistrationStatus.REGISTERED.name) or
                    (RegistrationsTable.status eq RegistrationStatus.WAITLISTED.name))
        }) {
            it[hasUnreadChange] = true
        }
    }

    override fun cancelAllForActivity(activityId: String) {
        RegistrationsTable.update({
            (RegistrationsTable.activityId eq activityId) and
                ((RegistrationsTable.status eq RegistrationStatus.REGISTERED.name) or
                    (RegistrationsTable.status eq RegistrationStatus.WAITLISTED.name))
        }) {
            it[status] = RegistrationStatus.ACTIVITY_CANCELLED.name
            it[reminderOffsetsCsv] = ""
        }
    }

    override fun findDueUndispatchedReminders(now: Instant): List<DueReminderRecord> {
        val nowMs = now.toEpochMilli()
        val dispatched = DispatchedRemindersTable.selectAll()
            .map { it[DispatchedRemindersTable.regId] to it[DispatchedRemindersTable.offsetKey] }
            .toSet()

        val activeRegs = (RegistrationsTable innerJoin ActivitiesTable)
            .selectAll()
            .where {
                (RegistrationsTable.status eq RegistrationStatus.REGISTERED.name) and
                    (ActivitiesTable.storedState eq StoredActivityState.PUBLISHED.name) and
                    (ActivitiesTable.startEpochMs greater nowMs)
            }
            .toList()

        val due = mutableListOf<DueReminderRecord>()
        for (row in activeRegs) {
            val regId = row[RegistrationsTable.id]
            val studentId = row[RegistrationsTable.studentId]
            val act = with(actRepo) { row.toActivity() }
            val offsets = row[RegistrationsTable.reminderOffsetsCsv]
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }
            for (off in offsets) {
                if ((regId to off) in dispatched) continue
                val leadMs = when (off) {
                    "1d" -> 24L * 3600_000L
                    "3h" -> 3L * 3600_000L
                    "1h" -> 1L * 3600_000L
                    "30m" -> 30L * 60_000L
                    else -> continue
                }
                val fireAtMs = act.startTime.toEpochMilli() - leadMs
                if (nowMs >= fireAtMs) {
                    due.add(DueReminderRecord(regId, studentId, act, off))
                }
            }
        }
        return due
    }

    override fun markReminderDispatched(regId: String, offsetKey: String, sentAt: Instant) {
        DispatchedRemindersTable.insertIgnore {
            it[DispatchedRemindersTable.regId] = regId
            it[DispatchedRemindersTable.offsetKey] = offsetKey
            it[sentAtMs] = sentAt.toEpochMilli()
        }
    }
}

class ExposedNewsRepository : NewsRepository {
    private fun ResultRow.toPost() = NewsPost(
        id = this[NewsPostsTable.id],
        clubId = this[NewsPostsTable.clubId],
        titleEn = this[NewsPostsTable.titleEn],
        titleZh = this[NewsPostsTable.titleZh],
        bodyEn = this[NewsPostsTable.bodyEn],
        bodyZh = this[NewsPostsTable.bodyZh],
        isRecruitment = this[NewsPostsTable.isRecruitment],
        linkedActivityId = this[NewsPostsTable.linkedActivityId],
        publishedAt = Instant.ofEpochMilli(this[NewsPostsTable.publishedAtMs]),
        deleted = this[NewsPostsTable.deleted]
    )

    override fun findRecent(clubId: String?, limit: Int): List<NewsPost> {
        val base = if (clubId.isNullOrBlank()) {
            NewsPostsTable.selectAll().where { NewsPostsTable.deleted eq false }
        } else {
            NewsPostsTable.selectAll().where { (NewsPostsTable.deleted eq false) and (NewsPostsTable.clubId eq clubId) }
        }
        return base.orderBy(NewsPostsTable.publishedAtMs to SortOrder.DESC).limit(limit).map { it.toPost() }
    }

    override fun insert(post: NewsPost) {
        NewsPostsTable.insert {
            it[id] = post.id
            it[clubId] = post.clubId
            it[titleEn] = post.titleEn
            it[titleZh] = post.titleZh
            it[bodyEn] = post.bodyEn
            it[bodyZh] = post.bodyZh
            it[isRecruitment] = post.isRecruitment
            it[linkedActivityId] = post.linkedActivityId
            it[publishedAtMs] = post.publishedAt.toEpochMilli()
            it[deleted] = post.deleted
        }
    }
}

class ExposedNotificationRepository : NotificationRepository {
    private fun ResultRow.toNoti() = NotificationItem(
        id = this[NotificationsTable.id],
        recipientId = this[NotificationsTable.recipientId],
        type = this[NotificationsTable.type],
        titleEn = this[NotificationsTable.titleEn],
        titleZh = this[NotificationsTable.titleZh],
        bodyEn = this[NotificationsTable.bodyEn],
        bodyZh = this[NotificationsTable.bodyZh],
        activityId = this[NotificationsTable.activityId],
        unread = this[NotificationsTable.unread],
        createdAt = Instant.ofEpochMilli(this[NotificationsTable.createdAtMs])
    )

    override fun findByRecipient(userId: String, limit: Int): List<NotificationItem> =
        NotificationsTable.selectAll()
            .where { NotificationsTable.recipientId eq userId }
            .orderBy(NotificationsTable.createdAtMs to SortOrder.DESC)
            .limit(limit)
            .map { it.toNoti() }

    override fun countUnread(userId: String): Int =
        NotificationsTable.selectAll()
            .where { (NotificationsTable.recipientId eq userId) and (NotificationsTable.unread eq true) }
            .count().toInt()

    override fun insert(item: NotificationItem) {
        NotificationsTable.insert {
            it[id] = item.id
            it[recipientId] = item.recipientId
            it[type] = item.type
            it[titleEn] = item.titleEn
            it[titleZh] = item.titleZh
            it[bodyEn] = item.bodyEn
            it[bodyZh] = item.bodyZh
            it[activityId] = item.activityId
            it[unread] = item.unread
            it[createdAtMs] = item.createdAt.toEpochMilli()
        }
    }

    override fun markAllRead(userId: String) {
        NotificationsTable.update({ NotificationsTable.recipientId eq userId }) {
            it[unread] = false
        }
    }
}

class ExposedAuditRepository : AuditRepository {
    override fun append(entry: AuditEntry) {
        AuditLogsTable.insert {
            it[id] = entry.id
            it[actorId] = entry.actorId
            it[action] = entry.action
            it[targetType] = entry.targetType
            it[targetId] = entry.targetId
            it[detail] = entry.detail
            it[createdAtMs] = entry.createdAt.toEpochMilli()
        }
    }

    override fun findRecent(limit: Int): List<AuditEntry> =
        AuditLogsTable.selectAll()
            .orderBy(AuditLogsTable.createdAtMs to SortOrder.DESC)
            .limit(limit)
            .map {
                AuditEntry(
                    id = it[AuditLogsTable.id],
                    actorId = it[AuditLogsTable.actorId],
                    action = it[AuditLogsTable.action],
                    targetType = it[AuditLogsTable.targetType],
                    targetId = it[AuditLogsTable.targetId],
                    detail = it[AuditLogsTable.detail],
                    createdAt = Instant.ofEpochMilli(it[AuditLogsTable.createdAtMs])
                )
            }
}
