package clubapp.server

import clubapp.database.CampusDatabase
import clubapp.domain.codec.CalendarIcsCodec
import clubapp.domain.codec.QrCodeSvg
import clubapp.domain.codec.SafeCsvCodec
import clubapp.domain.model.*
import clubapp.domain.policy.ActivityLifecycle
import clubapp.domain.policy.EligibilityEvaluator
import clubapp.domain.policy.ScheduleConflictDetector
import clubapp.domain.service.ActivityService
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import java.time.LocalDateTime
import java.util.UUID

// Clean Pebble View-Models (zero template reflection ambiguity)
data class ActivityCardVm(
    val id: String,
    val shortCode: String,
    val title: String,
    val clubName: String,
    val clubCode2: String,
    val clubColor: String,
    val location: String,
    val prevLocation: String?,
    val zoneId: String,
    val coverPath: String,
    val startHhMm: String,
    val endHhMm: String,
    val monthShort: String,
    val dayNum: String,
    val dateLabel: String,
    val weekdayLabel: String,
    val deadlineFormatted: String,
    val capacity: Int,
    val confirmedCount: Int,
    val spotsLeft: Int,
    val waitlistedCount: Int,
    val derivedStatus: String,
    val storedState: String,
    val myStatus: String,      // "", "REGISTERED", "WAITLISTED"
    val myRefCode: String,
    val myWaitlistPos: Int,
    val hasConflict: Boolean,
    val conflictTitle: String,
    val eligible: Boolean,
    val ineligReason: String,
    val intro: String,
    val reqText: String,
    val returnReason: String?,
    val vibe: VibeTheme
)

data class DateGroupVm(
    val dateLabel: String,
    val weekdayLabel: String,
    val items: List<ActivityCardVm>
)

data class ClubVm(
    val id: String,
    val code: String,
    val code2: String,
    val colorHex: String,
    val name: String,
    val categoryName: String,
    val rankTag: String,
    val advisorUnit: String,
    val desc: String,
    val membersCount: Int,
    val recruiting: Boolean,
    val recruitNote: String
)

data class NewsVm(
    val id: String,
    val clubName: String,
    val dateShort: String,
    val title: String,
    val body: String,
    val isRecruitment: Boolean,
    val linkedActivityId: String?,
    val linkedActivityTitle: String?
)

data class PassVm(
    val regId: String,
    val refCode: String,
    val status: String,
    val studentId: String,
    val activityId: String,
    val shortCode: String,
    val title: String,
    val clubName: String,
    val clubCode2: String,
    val clubColor: String,
    val dateLabel: String,
    val startHhMm: String,
    val endHhMm: String,
    val location: String,
    val prevLocation: String?,
    val reminders: List<String>,
    val has1d: Boolean,
    val has3h: Boolean,
    val has1h: Boolean,
    val has30m: Boolean
)

data class NotificationVm(
    val id: String,
    val title: String,
    val body: String,
    val timeShort: String,
    val unread: Boolean,
    val activityId: String?
)

fun Application.configureRoutes(ctx: AppContext) {
    routing {
        staticResources("/assets", "static/assets")
        staticResources("/css", "static/css")
        staticResources("/js", "static/js")

        get("/manifest.webmanifest") {
            val stream = javaClass.classLoader.getResourceAsStream("static/manifest.webmanifest")
            if (stream == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respondBytes(stream.readBytes(), ContentType("application", "manifest+json"))
            }
        }

        get("/sw.js") {
            val stream = javaClass.classLoader.getResourceAsStream("static/sw.js")
            if (stream == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respondBytes(stream.readBytes(), ContentType.Application.JavaScript)
            }
        }

        // ------------------------------------------------------------------
        // LOCALE & DEV PERSONA SWITCHER
        // ------------------------------------------------------------------
        post("/locale") {
            val params = call.receiveParameters()
            val sess = call.currentSession()
            val nextLang = if (sess.lang == "zh") "en" else "zh"
            call.sessions.set(sess.copy(lang = nextLang))
            call.respondRedirect(sanitizeReturnPath(params["returnTo"]), permanent = false)
        }

        post("/dev/switch") {
            if (!ctx.devMode) {
                call.respond(HttpStatusCode.NotFound)
                return@post
            }
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val targetUser = params["userId"]?.trim().orEmpty()
            val exists = ctx.txRunner.inTransaction { ctx.userRepo.findById(targetUser) != null }
            if (!exists) {
                call.respond(HttpStatusCode.BadRequest)
                return@post
            }
            val sess = call.currentSession()
            call.sessions.set(sess.copy(userId = targetUser, csrfToken = AppSession.newCsrfToken()))
            val dest = when (targetUser) {
                "T-00891" -> "/review"
                "2023110418" -> "/manage"
                else -> "/"
            }
            call.respondRedirect(dest, permanent = false)
        }

        post("/dev/reset") {
            if (!ctx.devMode) {
                call.respond(HttpStatusCode.NotFound)
                return@post
            }
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            CampusDatabase.resetSeedData(ctx.db, ctx.snapshotDir)
            val sess = call.currentSession()
            call.sessions.set(sess.copy(flash = if (sess.lang == "zh") "演示数据已重置" else "Demo dataset reset"))
            call.respondRedirect("/", permanent = false)
        }

        // ------------------------------------------------------------------
        // SIMULATED SWJTU UNIFIED IDENTITY SSO (AUTH-01, AUTH-02)
        // ------------------------------------------------------------------
        get("/login") {
            val sess = call.currentSession()
            val returnTo = sanitizeReturnPath(call.request.queryParameters["returnTo"])
            val err = call.request.queryParameters["error"] == "1"
            call.respondPage(
                ctx,
                "login.peb",
                "",
                mapOf("returnTo" to returnTo, "loginError" to err)
            )
        }

        post("/login") {
            val params = call.receiveParameters()
            val userId = params["userId"]?.trim().orEmpty()
            val password = params["password"].orEmpty()
            val returnTo = sanitizeReturnPath(params["returnTo"])

            val account = ctx.txRunner.inTransaction {
                ctx.identityProvider.authenticate(userId, password)
            }
            if (account == null) {
                val enc = returnTo.encodeURLParameter()
                call.respondRedirect("/login?error=1&returnTo=$enc", permanent = false)
                return@post
            }
            val old = call.currentSession()
            // Renew CSRF token upon authentication (OWASP Session Fixation guard NF-03)
            call.sessions.set(
                AppSession(
                    userId = account.userId,
                    lang = old.lang,
                    csrfToken = AppSession.newCsrfToken()
                )
            )
            call.respondRedirect(returnTo, permanent = false)
        }

        post("/logout") {
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val lang = call.currentSession().lang
            call.sessions.clear<AppSession>()
            call.sessions.set(AppSession(lang = lang))
            call.respondRedirect("/login", permanent = false)
        }

        // ------------------------------------------------------------------
        // QR VECTOR ENDPOINT (Publicly scannable SVG)
        // ------------------------------------------------------------------
        get("/qr/{shortCode}.svg") {
            val code = call.parameters["shortCode"]?.trim()?.uppercase().orEmpty()
            val targetUrl = "${call.effectivePublicBaseUrl(ctx)}/r/$code"
            val svg = QrCodeSvg.renderSvg(targetUrl)
            call.respondText(svg, ContentType.Image.SVG)
        }

        // ------------------------------------------------------------------
        // DISCOVER STREAM + 3D XIPU CAMPUS RADAR (DISC-01, DISC-03)
        // ------------------------------------------------------------------
        get("/") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val lang = call.currentSession().lang
            val catParam = call.request.queryParameters["cat"]?.uppercase().orEmpty()
            val zoneParam = call.request.queryParameters["zone"]?.lowercase().orEmpty()
            val openOnly = call.request.queryParameters["open"] == "1"
            val query = call.request.queryParameters["q"]?.trim().orEmpty()
            val expandMap = call.request.queryParameters["map"] == "full"

            val model = ctx.txRunner.inTransaction {
                val now = ctx.clock.instant()
                val clubsById = ctx.clubRepo.findAllActive().associateBy { it.id }
                val myRegs = ctx.regRepo.findByStudent(auth.user.userId)
                val myConfirmedActs = myRegs.filter { it.status == RegistrationStatus.REGISTERED }
                    .mapNotNull { ctx.activityRepo.findById(it.activityId) }

                val allPub = ctx.activityRepo.findAllPublishedAndCancelled()
                val zoneCounts = allPub
                    .filter { it.storedState == StoredActivityState.PUBLISHED }
                    .groupingBy { it.zoneId }
                    .eachCount()

                val vms = allPub.mapNotNull { act ->
                    val club = clubsById[act.clubId] ?: return@mapNotNull null
                    val vm = buildActivityVm(ctx, act, club, auth, myRegs, myConfirmedActs, lang, now)
                    if (catParam.isNotEmpty() && catParam != "ALL" && act.category.name != catParam) return@mapNotNull null
                    if (zoneParam.isNotEmpty() && zoneParam != "all" && act.zoneId != zoneParam) return@mapNotNull null
                    if (openOnly && vm.derivedStatus != "OPEN") return@mapNotNull null
                    if (query.isNotEmpty()) {
                        val hay = "${act.titleEn} ${act.titleZh} ${act.locationEn} ${act.locationZh} ${club.nameEn} ${club.nameZh} ${act.shortCode}".lowercase()
                        if (!hay.contains(query.lowercase())) return@mapNotNull null
                    }
                    vm
                }

                val groups = vms.groupBy { it.dateLabel to it.weekdayLabel }
                    .map { (k, items) -> DateGroupVm(k.first, k.second, items) }

                val recruitingClubs = ctx.clubRepo.findAllActive()
                    .filter { it.recruiting }
                    .take(5)
                    .map { it.toVm(lang) }

                val activeLandmark = CAMPUS_LANDMARKS.firstOrNull { it.id == zoneParam }
                val landmarksJson = buildLandmarksJson(zoneCounts)

                mapOf(
                    "groups" to groups,
                    "totalMatching" to vms.size,
                    "selectedCat" to (catParam.ifEmpty { "ALL" }),
                    "selectedZone" to (zoneParam.ifEmpty { "all" }),
                    "openOnly" to openOnly,
                    "searchQuery" to query,
                    "expandMap" to expandMap,
                    "activeLandmark" to activeLandmark,
                    "activeLandmarkName" to activeLandmark?.displayName(lang),
                    "recruitingClubs" to recruitingClubs,
                    "landmarksJson" to landmarksJson
                )
            }
            call.respondPage(ctx, "discover.peb", "events", model)
        }

        // ------------------------------------------------------------------
        // ACTIVITY DETAIL & SAFE 2-STEP QR CONFIRMATION (DISC-02, REG-02)
        // ------------------------------------------------------------------
        get("/activities/{id}") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val actId = call.parameters["id"].orEmpty()
            renderActivityPage(call, ctx, auth, byShortCode = false, key = actId, qrMode = false)
        }

        get("/r/{shortCode}") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val code = call.parameters["shortCode"]?.trim()?.uppercase().orEmpty()
            renderActivityPage(call, ctx, auth, byShortCode = true, key = code, qrMode = true)
        }

        post("/activities/{id}/register") {
            handleRegistrationPost(call, ctx, byShortCode = false, key = call.parameters["id"].orEmpty())
        }

        post("/r/{shortCode}/confirm") {
            handleRegistrationPost(call, ctx, byShortCode = true, key = call.parameters["shortCode"].orEmpty())
        }

        get("/activities/{id}/poster") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val actId = call.parameters["id"].orEmpty()
            val lang = call.currentSession().lang
            val data = ctx.txRunner.inTransaction {
                val act = ctx.activityRepo.findById(actId) ?: return@inTransaction null
                if (act.storedState != StoredActivityState.PUBLISHED && !auth.canManageClub(act.clubId) && !auth.canReviewClub(act.clubId)) {
                    return@inTransaction null
                }
                val club = ctx.clubRepo.findById(act.clubId) ?: return@inTransaction null
                val confirmed = ctx.regRepo.countConfirmed(act.id)
                Triple(act, club, confirmed)
            }
            if (data == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            val (act, club, confirmed) = data
            call.respondPage(
                ctx,
                "poster.peb",
                "events",
                mapOf(
                    "act" to act,
                    "title" to act.displayTitle(lang),
                    "clubName" to club.displayName(lang),
                    "location" to act.displayLocation(lang),
                    "dateLabel" to act.dateLabel(lang),
                    "spotsLeft" to (act.capacity - confirmed).coerceAtLeast(0),
                    "qrLink" to "${call.effectivePublicBaseUrl(ctx)}/r/${act.shortCode}"
                )
            )
        }

        // ------------------------------------------------------------------
        // 108 SWJTU SOCIETIES DIRECTORY & RECRUITMENT NEWS (CLUB-01, CLUB-02)
        // ------------------------------------------------------------------
        get("/clubs") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val lang = call.currentSession().lang
            val q = call.request.queryParameters["q"]?.trim()
            val recOnly = call.request.queryParameters["recruiting"] == "1"

            val data = ctx.txRunner.inTransaction {
                val clubs = ctx.clubRepo.search(q, null, recOnly).map { it.toVm(lang) }
                val clubMap = ctx.clubRepo.findAllActive().associateBy { it.id }
                val news = ctx.newsRepo.findRecent(limit = 20).map { n ->
                    val club = clubMap[n.clubId]
                    val linked = n.linkedActivityId?.let { ctx.activityRepo.findById(it) }
                    NewsVm(
                        id = n.id,
                        clubName = club?.displayName(lang) ?: n.clubId,
                        dateShort = n.dateShort,
                        title = n.displayTitle(lang),
                        body = n.displayBody(lang),
                        isRecruitment = n.isRecruitment,
                        linkedActivityId = linked?.id,
                        linkedActivityTitle = linked?.displayTitle(lang)
                    )
                }
                val managedClubs = auth.officerClubIds.mapNotNull { clubMap[it]?.toVm(lang) }
                Triple(clubs, news, managedClubs)
            }
            call.respondPage(
                ctx,
                "clubs.peb",
                "clubs",
                mapOf(
                    "clubs" to data.first,
                    "totalClubs" to data.first.size,
                    "newsList" to data.second,
                    "managedClubs" to data.third,
                    "searchQuery" to q.orEmpty(),
                    "recruitingOnly" to recOnly
                )
            )
        }

        post("/clubs/news") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val clubId = params["clubId"].orEmpty()
            if (!auth.canManageClub(clubId)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val title = params["title"]?.trim().orEmpty()
            val body = params["body"]?.trim().orEmpty()
            val isRec = params["isRecruitment"] == "on"
            if (title.isNotBlank() && body.isNotBlank()) {
                ctx.txRunner.inTransaction {
                    ctx.newsRepo.insert(
                        NewsPost(
                            id = "news-${UUID.randomUUID().toString().take(8)}",
                            clubId = clubId,
                            titleEn = title.take(80),
                            titleZh = title.take(80),
                            bodyEn = body.take(5000),
                            bodyZh = body.take(5000),
                            isRecruitment = isRec,
                            linkedActivityId = null,
                            publishedAt = ctx.clock.instant()
                        )
                    )
                }
            }
            call.respondRedirect("/clubs", permanent = false)
        }

        // ------------------------------------------------------------------
        // REGISTERED ACTIVITIES · PASS WALLET & .ICS (MY-01, MY-02, MY-03)
        // ------------------------------------------------------------------
        get("/passes") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val lang = call.currentSession().lang
            val passes = ctx.txRunner.inTransaction {
                val regs = ctx.regRepo.findByStudent(auth.user.userId)
                    .filter { it.status != RegistrationStatus.CANCELLED_BY_STUDENT }
                regs.mapNotNull { reg ->
                    val act = ctx.activityRepo.findById(reg.activityId) ?: return@mapNotNull null
                    val club = ctx.clubRepo.findById(act.clubId) ?: return@mapNotNull null
                    PassVm(
                        regId = reg.id,
                        refCode = reg.refCode,
                        status = reg.status.name,
                        studentId = reg.studentId,
                        activityId = act.id,
                        shortCode = act.shortCode,
                        title = act.displayTitle(lang),
                        clubName = club.displayName(lang),
                        clubCode2 = club.code.take(2),
                        clubColor = club.colorHex,
                        dateLabel = act.dateLabel(lang),
                        startHhMm = act.startHhMm,
                        endHhMm = act.endHhMm,
                        location = act.displayLocation(lang),
                        prevLocation = act.displayPrevLocation(lang),
                        reminders = reg.reminderOffsets,
                        has1d = "1d" in reg.reminderOffsets,
                        has3h = "3h" in reg.reminderOffsets,
                        has1h = "1h" in reg.reminderOffsets,
                        has30m = "30m" in reg.reminderOffsets
                    )
                }
            }
            call.respondPage(ctx, "passes.peb", "passes", mapOf("passes" to passes))
        }

        post("/passes/{regId}/reminders") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val regId = call.parameters["regId"].orEmpty()
            val toggle = params["toggleOffset"].orEmpty()
            val current = ctx.txRunner.inTransaction { ctx.regRepo.findById(regId) }
            if (current == null) {
                call.respond(HttpStatusCode.NotFound)
                return@post
            }
            if (current.studentId != auth.user.userId) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val updated = if (toggle in current.reminderOffsets) {
                current.reminderOffsets - toggle
            } else {
                (current.reminderOffsets + toggle).distinct().take(3)
            }
            ctx.registrationService.updateReminders(regId, auth.user.userId, updated)
            call.respondRedirect("/passes", permanent = false)
        }

        post("/passes/{regId}/cancel") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val regId = call.parameters["regId"].orEmpty()
            when (val res = ctx.registrationService.cancelByStudent(regId, auth.user.userId)) {
                is MutationOutcome.Forbidden -> call.respond(HttpStatusCode.Forbidden)
                is MutationOutcome.NotFound -> call.respond(HttpStatusCode.NotFound)
                is MutationOutcome.ValidationFailed -> {
                    val s = call.currentSession()
                    call.sessions.set(s.copy(flash = if (s.lang == "zh") res.messageZh else res.messageEn))
                    call.respondRedirect("/passes", permanent = false)
                }
                is MutationOutcome.Success -> {
                    val s = call.currentSession()
                    call.sessions.set(s.copy(flash = if (s.lang == "zh") "已取消报名" else "Cancelled"))
                    call.respondRedirect("/passes", permanent = false)
                }
            }
        }

        get("/passes/{regId}/calendar.ics") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val regId = call.parameters["regId"].orEmpty()
            val lang = call.currentSession().lang
            val pair = ctx.txRunner.inTransaction {
                val reg = ctx.regRepo.findById(regId) ?: return@inTransaction null
                if (reg.studentId != auth.user.userId) return@inTransaction "FORBIDDEN" to null
                val act = ctx.activityRepo.findById(reg.activityId) ?: return@inTransaction null
                reg to act
            }
            if (pair == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            if (pair.first == "FORBIDDEN") {
                call.respond(HttpStatusCode.Forbidden)
                return@get
            }
            val reg = pair.first as Registration
            val act = pair.second!!
            val ics = CalendarIcsCodec.formatEventIcs(act, reg, lang, ctx.clock.instant())
            call.response.headers.append(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "SWJTU-${reg.refCode}.ics").toString()
            )
            call.respondText(ics, ContentType("text", "calendar"))
        }

        // ------------------------------------------------------------------
        // ORGANIZER LIVE OPERATIONS & STUDIO (MGMT-01..04, ACT-01..02)
        // ------------------------------------------------------------------
        get("/manage") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            if (!auth.isOfficer && !auth.isAdmin) {
                call.respond(HttpStatusCode.Forbidden)
                return@get
            }
            val lang = call.currentSession().lang
            val selectedRosterId = call.request.queryParameters["roster"]
            val data = ctx.txRunner.inTransaction {
                val now = ctx.clock.instant()
                val clubMap = ctx.clubRepo.findAllActive().associateBy { it.id }
                val managedIds = if (auth.isAdmin) clubMap.keys else auth.officerClubIds
                val acts = ctx.activityRepo.findByClubIds(managedIds).mapNotNull { act ->
                    val club = clubMap[act.clubId] ?: return@mapNotNull null
                    buildActivityVm(ctx, act, club, auth, emptyList(), emptyList(), lang, now)
                }
                val managedClubs = managedIds.mapNotNull { clubMap[it]?.toVm(lang) }
                val roster = if (!selectedRosterId.isNullOrBlank()) {
                    val targetAct = ctx.activityRepo.findById(selectedRosterId)
                    if (targetAct != null && auth.canManageClub(targetAct.clubId)) {
                        ctx.regRepo.findByActivity(selectedRosterId)
                    } else emptyList()
                } else emptyList()
                Triple(acts, managedClubs, roster)
            }
            call.respondPage(
                ctx,
                "manage.peb",
                "manage",
                mapOf(
                    "managedActivities" to data.first,
                    "managedClubs" to data.second,
                    "rosterList" to data.third,
                    "selectedRosterId" to selectedRosterId,
                    "vibeOptions" to VibeTheme.entries,
                    "landmarks" to CAMPUS_LANDMARKS
                )
            )
        }

        post("/manage/activities") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val clubId = params["clubId"].orEmpty()
            if (!auth.canManageClub(clubId)) {
                call.respond(HttpStatusCode.Forbidden)
                return@post
            }
            val saveAsDraft = params["action"] == "draft"
            val nowZoned = ctx.clock.instant().atZone(CAMPUS_ZONE)
            val start = parseLocalDateTimeOrDefault(params["startTime"], nowZoned.plusDays(7).withHour(19).withMinute(0).toLocalDateTime())
            val end = parseLocalDateTimeOrDefault(params["endTime"], start.plusHours(2))
            val deadline = parseLocalDateTimeOrDefault(params["deadline"], start.minusHours(12))

            val res = ctx.activityService.createActivity(
                auth,
                ActivityService.CreateCommand(
                    clubId = clubId,
                    title = params["title"].orEmpty(),
                    category = runCatching { ActivityCategory.valueOf(params["category"].orEmpty()) }.getOrDefault(ActivityCategory.TECH),
                    vibe = VibeTheme.fromId(params["vibe"]),
                    zoneId = params["zoneId"].orEmpty(),
                    location = params["location"].orEmpty(),
                    startTime = start.atZone(CAMPUS_ZONE).toInstant(),
                    endTime = end.atZone(CAMPUS_ZONE).toInstant(),
                    deadline = deadline.atZone(CAMPUS_ZONE).toInstant(),
                    capacity = params["capacity"]?.toIntOrNull() ?: 45,
                    requirements = params["requirements"].orEmpty(),
                    intro = params["intro"].orEmpty(),
                    saveAsDraft = saveAsDraft
                )
            )
            val s = call.currentSession()
            res.fold(
                onSuccess = { act ->
                    val msg = if (s.lang == "zh") {
                        if (saveAsDraft) "草稿已保存 · ${act.shortCode}" else "已送交审核 · ${act.shortCode}"
                    } else {
                        if (saveAsDraft) "Draft saved · ${act.shortCode}" else "Submitted · ${act.shortCode}"
                    }
                    call.sessions.set(s.copy(flash = msg))
                },
                onFailure = { err ->
                    call.sessions.set(s.copy(flash = err.message ?: "Validation failed"))
                }
            )
            call.respondRedirect("/manage", permanent = false)
        }

        post("/manage/activities/{id}/submit") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            respondMutationRedirect(call, ctx.activityService.submitDraft(auth, call.parameters["id"].orEmpty()), "/manage", "已送审", "Submitted")
        }

        post("/manage/activities/{id}/capacity") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            val delta = params["delta"]?.toIntOrNull() ?: 2
            val res = ctx.activityService.increaseCapacity(auth, call.parameters["id"].orEmpty(), delta)
            val zhMsg = if (res is MutationOutcome.Success && res.promotedCount > 0) "已扩容 · 候补自动转正 ${res.promotedCount} 人" else "已扩充名额"
            val enMsg = if (res is MutationOutcome.Success && res.promotedCount > 0) "Expanded · ${res.promotedCount} promoted" else "Seats added"
            respondMutationRedirect(call, res, "/manage", zhMsg, enMsg)
        }

        post("/manage/activities/{id}/deadline") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            respondMutationRedirect(call, ctx.activityService.extendDeadlineHours(auth, call.parameters["id"].orEmpty(), 48), "/manage", "截止已顺延", "Deadline extended")
        }

        post("/manage/activities/{id}/venue") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            val loc = params["newLocation"].orEmpty()
            respondMutationRedirect(call, ctx.activityService.changeLocation(auth, call.parameters["id"].orEmpty(), loc), "/manage", "地点已更新并通知参与者", "Venue updated")
        }

        post("/manage/activities/{id}/cancel") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            val reason = params["reason"].orEmpty()
            respondMutationRedirect(call, ctx.activityService.cancelActivity(auth, call.parameters["id"].orEmpty(), reason), "/manage", "活动已取消", "Cancelled")
        }

        post("/manage/activities/{id}/theme") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            val id = call.parameters["id"].orEmpty()
            val vibe = VibeTheme.fromId(params["vibe"])
            respondMutationRedirect(call, ctx.activityService.updateTheme(auth, id, vibe), "/activities/$id", "主题已更新", "Theme updated")
        }

        get("/manage/activities/{id}/roster.csv") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val actId = call.parameters["id"].orEmpty()
            val csvPayload = ctx.txRunner.inTransaction {
                val act = ctx.activityRepo.findById(actId) ?: return@inTransaction null
                if (!auth.canManageClub(act.clubId) && !auth.canReviewClub(act.clubId)) {
                    return@inTransaction "FORBIDDEN" to ""
                }
                val regs = ctx.regRepo.findByActivity(actId)
                val rows = regs.map {
                    listOf(it.refCode, it.studentId, it.studentNameZh, it.collegeZh, it.status.name, it.createdFormatted)
                }
                val csv = SafeCsvCodec.encodeWithBom(
                    listOf("RefCode", "StudentID", "Name", "College", "Status", "RegisteredAt"),
                    rows
                )
                act.shortCode to csv
            }
            if (csvPayload == null) return@get call.respond(HttpStatusCode.NotFound)
            if (csvPayload.first == "FORBIDDEN") return@get call.respond(HttpStatusCode.Forbidden)

            call.response.headers.append(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "Roster-${csvPayload.first}.csv").toString()
            )
            call.respondText(csvPayload.second, ContentType.Text.CSV.withCharset(Charsets.UTF_8))
        }

        // ------------------------------------------------------------------
        // ASSIGNED TEACHER SPLIT-PANE REVIEW WORKBENCH (REV-01, REV-02)
        // ------------------------------------------------------------------
        get("/review") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            if (!auth.isTeacher && !auth.isAdmin) {
                call.respond(HttpStatusCode.Forbidden)
                return@get
            }
            val lang = call.currentSession().lang
            val selectedId = call.request.queryParameters["selected"]
            val data = ctx.txRunner.inTransaction {
                val now = ctx.clock.instant()
                val clubMap = ctx.clubRepo.findAllActive().associateBy { it.id }
                val assigned = if (auth.isAdmin) clubMap.keys else auth.assignedClubIds
                val queue = ctx.activityRepo.findPendingByClubIds(assigned).mapNotNull { act ->
                    val club = clubMap[act.clubId] ?: return@mapNotNull null
                    buildActivityVm(ctx, act, club, auth, emptyList(), emptyList(), lang, now)
                }
                val active = queue.firstOrNull { it.id == selectedId } ?: queue.firstOrNull()
                queue to active
            }
            call.respondPage(
                ctx,
                "review.peb",
                "review",
                mapOf("reviewQueue" to data.first, "activeReview" to data.second)
            )
        }

        post("/review/{id}/approve") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            respondMutationRedirect(call, ctx.activityService.approve(auth, call.parameters["id"].orEmpty()), "/review", "已通过并签发二维码", "Approved & QR active")
        }

        post("/review/{id}/return") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            val reason = params["reason"].orEmpty()
            respondMutationRedirect(call, ctx.activityService.returnForRevision(auth, call.parameters["id"].orEmpty(), reason), "/review", "已退回修改", "Returned")
        }

        // ------------------------------------------------------------------
        // NOTIFICATIONS CENTER (NOTI-01)
        // ------------------------------------------------------------------
        get("/notifications") {
            val auth = call.requireSignedIn(ctx) ?: return@get
            val lang = call.currentSession().lang
            val items = ctx.txRunner.inTransaction {
                ctx.notiRepo.findByRecipient(auth.user.userId).map {
                    NotificationVm(
                        id = it.id,
                        title = it.displayTitle(lang),
                        body = it.displayBody(lang),
                        timeShort = it.timeShort,
                        unread = it.unread,
                        activityId = it.activityId
                    )
                }
            }
            call.respondPage(ctx, "notifications.peb", "notifications", mapOf("notifications" to items))
        }

        post("/notifications/read-all") {
            val auth = call.requireSignedIn(ctx) ?: return@post
            val params = call.receiveParameters()
            if (!call.verifyCsrf(params)) return@post call.respond(HttpStatusCode.Forbidden)
            ctx.txRunner.inTransaction { ctx.notiRepo.markAllRead(auth.user.userId) }
            call.respondRedirect("/notifications", permanent = false)
        }
    }
}

private suspend fun renderActivityPage(
    call: ApplicationCall,
    ctx: AppContext,
    auth: UserRoleContext,
    byShortCode: Boolean,
    key: String,
    qrMode: Boolean
) {
    val lang = call.currentSession().lang
    val vm = ctx.txRunner.inTransaction {
        val now = ctx.clock.instant()
        val act = if (byShortCode) ctx.activityRepo.findByShortCode(key) else ctx.activityRepo.findById(key)
        if (act == null) return@inTransaction null
        val visible = act.storedState == StoredActivityState.PUBLISHED ||
            act.storedState == StoredActivityState.CANCELLED ||
            auth.canManageClub(act.clubId) ||
            auth.canReviewClub(act.clubId)
        if (!visible) return@inTransaction null
        val club = ctx.clubRepo.findById(act.clubId) ?: return@inTransaction null
        val myRegs = ctx.regRepo.findByStudent(auth.user.userId)
        val myConfirmed = myRegs.filter { it.status == RegistrationStatus.REGISTERED }
            .mapNotNull { ctx.activityRepo.findById(it.activityId) }
        buildActivityVm(ctx, act, club, auth, myRegs, myConfirmed, lang, now) to auth.canManageClub(act.clubId)
    }
    if (vm == null) {
        call.respond(HttpStatusCode.NotFound)
        return
    }
    call.respondPage(
        ctx,
        "activity_detail.peb",
        "events",
        mapOf(
            "item" to vm.first,
            "canManageThis" to vm.second,
            "qrMode" to qrMode,
            "vibeOptions" to VibeTheme.entries
        )
    )
}

private suspend fun handleRegistrationPost(
    call: ApplicationCall,
    ctx: AppContext,
    byShortCode: Boolean,
    key: String
) {
    val auth = call.requireSignedIn(ctx) ?: return
    val params = call.receiveParameters()
    if (!call.verifyCsrf(params)) {
        call.respond(HttpStatusCode.Forbidden)
        return
    }
    val act = ctx.txRunner.inTransaction {
        if (byShortCode) ctx.activityRepo.findByShortCode(key) else ctx.activityRepo.findById(key)
    }
    if (act == null) {
        call.respond(HttpStatusCode.NotFound)
        return
    }
    val outcome = ctx.registrationService.register(act.id, auth.user.userId)
    val sess = call.currentSession()
    val msg = when (outcome) {
        is RegistrationOutcome.Confirmed ->
            if (sess.lang == "zh") "已出票 · ${outcome.registration.refCode}" else "Pass issued · ${outcome.registration.refCode}"
        is RegistrationOutcome.Waitlisted ->
            if (sess.lang == "zh") "已排候补 #${outcome.queuePosition}" else "Waitlisted #${outcome.queuePosition}"
        is RegistrationOutcome.AlreadyRegistered ->
            if (sess.lang == "zh") "已有生效票券 · ${outcome.existing.refCode}" else "Already registered · ${outcome.existing.refCode}"
        is RegistrationOutcome.Ineligible ->
            if (sess.lang == "zh") outcome.reasonZh else outcome.reasonEn
        RegistrationOutcome.DeadlinePassed ->
            if (sess.lang == "zh") "报名已截止" else "Registration closed"
        RegistrationOutcome.NotPublishedOrCancelled ->
            if (sess.lang == "zh") "活动当前不可报名" else "Unavailable"
    }
    call.sessions.set(sess.copy(flash = msg))
    val dest = if (outcome is RegistrationOutcome.Confirmed || outcome is RegistrationOutcome.Waitlisted) {
        "/passes"
    } else {
        "/activities/${act.id}"
    }
    call.respondRedirect(dest, permanent = false)
}

private suspend fun respondMutationRedirect(
    call: ApplicationCall,
    outcome: MutationOutcome,
    redirectPath: String,
    okZh: String,
    okEn: String
) {
    when (outcome) {
        MutationOutcome.Forbidden -> call.respond(HttpStatusCode.Forbidden)
        MutationOutcome.NotFound -> call.respond(HttpStatusCode.NotFound)
        is MutationOutcome.ValidationFailed -> {
            val s = call.currentSession()
            call.sessions.set(s.copy(flash = if (s.lang == "zh") outcome.messageZh else outcome.messageEn))
            call.respondRedirect(redirectPath, permanent = false)
        }
        is MutationOutcome.Success -> {
            val s = call.currentSession()
            call.sessions.set(s.copy(flash = if (s.lang == "zh") okZh else okEn))
            call.respondRedirect(redirectPath, permanent = false)
        }
    }
}

private fun buildActivityVm(
    ctx: AppContext,
    act: Activity,
    club: Club,
    auth: UserRoleContext,
    myRegs: List<Registration>,
    myConfirmedActs: List<Activity>,
    lang: String,
    now: java.time.Instant
): ActivityCardVm {
    val confirmed = ctx.regRepo.countConfirmed(act.id)
    val waitlist = ctx.regRepo.findWaitlistOrdered(act.id)
    val derived = ActivityLifecycle.deriveStatus(act, confirmed, now)
    val myReg = myRegs.firstOrNull {
        it.activityId == act.id && (it.status == RegistrationStatus.REGISTERED || it.status == RegistrationStatus.WAITLISTED)
    }
    val wlPos = if (myReg?.status == RegistrationStatus.WAITLISTED) {
        waitlist.indexOfFirst { it.id == myReg.id } + 1
    } else 0
    val conflict = if (myReg == null) ScheduleConflictDetector.findOverlappingActivity(act, myConfirmedActs) else null
    val elig = EligibilityEvaluator.evaluate(auth.user, act.eligibility, act.clubId in auth.memberClubIds)

    return ActivityCardVm(
        id = act.id,
        shortCode = act.shortCode,
        title = act.displayTitle(lang),
        clubName = club.displayName(lang),
        clubCode2 = club.code.take(2),
        clubColor = club.colorHex,
        location = act.displayLocation(lang),
        prevLocation = act.displayPrevLocation(lang),
        zoneId = act.zoneId,
        coverPath = act.coverPath,
        startHhMm = act.startHhMm,
        endHhMm = act.endHhMm,
        monthShort = act.monthShort,
        dayNum = act.dayNum,
        dateLabel = act.dateLabel(lang),
        weekdayLabel = act.weekdayLabel(lang),
        deadlineFormatted = act.deadlineFormatted,
        capacity = act.capacity,
        confirmedCount = confirmed,
        spotsLeft = (act.capacity - confirmed).coerceAtLeast(0),
        waitlistedCount = waitlist.size,
        derivedStatus = derived.name,
        storedState = act.storedState.name,
        myStatus = myReg?.status?.name.orEmpty(),
        myRefCode = myReg?.refCode.orEmpty(),
        myWaitlistPos = wlPos,
        hasConflict = conflict != null,
        conflictTitle = conflict?.let { "${it.startHhMm} ${it.displayTitle(lang)}" }.orEmpty(),
        eligible = elig.eligible,
        ineligReason = if (lang == "zh") elig.reasonZh else elig.reasonEn,
        intro = act.displayIntro(lang),
        reqText = act.displayReq(lang),
        returnReason = act.returnReason,
        vibe = act.vibe
    )
}

private fun Club.toVm(lang: String) = ClubVm(
    id = id,
    code = code,
    code2 = code.take(2),
    colorHex = colorHex,
    name = displayName(lang),
    categoryName = if (lang == "zh") category.labelZh else category.labelEn,
    rankTag = displayRank(lang),
    advisorUnit = displayAdvisor(lang),
    desc = displayDesc(lang),
    membersCount = membersCount,
    recruiting = recruiting,
    recruitNote = displayRecruitNote(lang)
)

private fun buildLandmarksJson(counts: Map<String, Int>): String {
    val entries = CAMPUS_LANDMARKS.joinToString(",") { lm ->
        val c = counts[lm.id] ?: 0
        """{"id":"${lm.id}","code":"${lm.code}","nameEn":"${lm.nameEn}","nameZh":"${lm.nameZh}","count":$c}"""
    }
    return "[$entries]"
}

private fun parseLocalDateTimeOrDefault(raw: String?, fallback: LocalDateTime): LocalDateTime {
    if (raw.isNullOrBlank()) return fallback
    return runCatching { LocalDateTime.parse(raw.trim()) }.getOrDefault(fallback)
}

private fun ApplicationCall.effectivePublicBaseUrl(ctx: AppContext): String {
    if (!System.getenv("PUBLIC_BASE_URL").isNullOrBlank()) return ctx.publicBaseUrl
    val fwdHost = request.headers["X-Forwarded-Host"] ?: request.headers[HttpHeaders.Host]
    val fwdProto = request.headers["X-Forwarded-Proto"] ?: "http"
    if (!fwdHost.isNullOrBlank() && !fwdHost.startsWith("localhost") && !fwdHost.startsWith("127.0.0.1")) {
        return "$fwdProto://$fwdHost"
    }
    return ctx.publicBaseUrl
}
