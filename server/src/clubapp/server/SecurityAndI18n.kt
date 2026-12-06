package clubapp.server

import clubapp.domain.model.CAMPUS_ZONE
import clubapp.domain.model.UserRoleContext
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.pebble.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.sessions.*
import java.security.SecureRandom
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Base64

data class AppSession(
    val userId: String = "",
    val lang: String = "zh",
    val csrfToken: String = newCsrfToken(),
    val flash: String = ""
) {
    companion object {
        private val rng = SecureRandom()
        fun newCsrfToken(): String {
            val bytes = ByteArray(18).also { rng.nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}

data class LandmarkView(
    val id: String,
    val code: String,
    val photo: String,
    val nameEn: String,
    val nameZh: String
) {
    fun displayName(lang: String): String = if (lang == "zh") nameZh else nameEn
}

val CAMPUS_LANDMARKS = listOf(
    LandmarkView("library", "LIB", "/assets/photos/real_library.jpg", "Xipu Library", "犀浦图书馆"),
    LandmarkView("x3", "X3", "/assets/photos/real_x3_leeds.jpg", "Bldg 3 · Leeds", "三号教学楼"),
    LandmarkView("saucer", "GYM", "/assets/photos/real_gym.jpg", "Flying Saucer Gym", "飞碟体育馆"),
    LandmarkView("innovation", "SIEETC", "/assets/photos/real_innovation.jpg", "Innovation Ctr", "双创中心"),
    LandmarkView("locomotive", "LOCO", "/assets/photos/real_locomotive.jpg", "Locomotive Park", "机车博物园"),
    LandmarkView("gate", "GATE", "/assets/photos/real_south_gate.jpg", "South Gate", "南大门校史馆")
)

object UiBundle {
    private val zh = mapOf(
        "ssoTitle" to "西南交通大学统一身份认证",
        "ssoBadge" to "模拟校园统一身份认证服务",
        "userIdLabel" to "学工号",
        "passwordLabel" to "密码",
        "signInBtn" to "登录",
        "signOutBtn" to "退出",
        "authError" to "学工号或密码错误",
        "navEvents" to "活动",
        "navClubs" to "社团",
        "navPasses" to "票夹",
        "navManage" to "管理",
        "navReview" to "审核",
        "searchPh" to "搜索活动、社团、地点...",
        "catAll" to "全部",
        "catTech" to "科创",
        "catArts" to "文艺",
        "catSports" to "体育",
        "catLit" to "人文",
        "openOnly" to "有余票",
        "campusMap" to "犀浦场馆",
        "resetMap" to "复位",
        "expandMap" to "大图",
        "allVenues" to "全部场馆",
        "eventsUnit" to "场活动",
        "recruitingHeading" to "近期招新",
        "recruitingBadge" to "招新",
        "spotsLeft" to "余",
        "fullWaitlist" to "满员候补",
        "goingBadge" to "已出票",
        "waitlistBadge" to "候补 #",
        "overlapBadge" to "时间冲突",
        "cancelledBadge" to "已取消",
        "closedBadge" to "已截止",
        "goingCount" to "人报名",
        "registerNow" to "立即报名",
        "joinWaitlist" to "加入候补",
        "cancelReg" to "取消报名",
        "viewPass" to "查看票根",
        "addCalendar" to "写入日历",
        "posterBtn" to "海报",
        "movedFrom" to "原地点：",
        "overlapNotice" to "与已报名活动时间重叠：",
        "bumpCap" to "+2 名额",
        "extend48h" to "延期 48h",
        "changeVenue" to "改地点",
        "exportCsv" to "名单 CSV",
        "cancelEvent" to "取消活动",
        "submitDraft" to "提交审核",
        "newActivity" to "发布新活动",
        "saveDraft" to "存为草稿",
        "approveBtn" to "通过并发布",
        "returnBtn" to "退回修改",
        "notiTitle" to "通知",
        "markAllRead" to "全部已读",
        "postNews" to "发布社团公告"
    )

    private val en = mapOf(
        "ssoTitle" to "SWJTU Unified Identity Sign-In",
        "ssoBadge" to "Simulated University Unified Identity Service",
        "userIdLabel" to "University ID",
        "passwordLabel" to "Password",
        "signInBtn" to "Sign In",
        "signOutBtn" to "Sign Out",
        "authError" to "ID or password is incorrect",
        "navEvents" to "Events",
        "navClubs" to "Societies",
        "navPasses" to "Passes",
        "navManage" to "Manage",
        "navReview" to "Review",
        "searchPh" to "Search events, societies, venues...",
        "catAll" to "All",
        "catTech" to "Sci-Tech",
        "catArts" to "Arts",
        "catSports" to "Sports",
        "catLit" to "Letters",
        "openOnly" to "Open",
        "campusMap" to "Campus Map",
        "resetMap" to "Reset",
        "expandMap" to "Expand",
        "allVenues" to "All Venues",
        "eventsUnit" to "events",
        "recruitingHeading" to "RECRUITING",
        "recruitingBadge" to "Recruiting",
        "spotsLeft" to "left",
        "fullWaitlist" to "Full · Waitlist",
        "goingBadge" to "Going",
        "waitlistBadge" to "Waitlist #",
        "overlapBadge" to "Overlap",
        "cancelledBadge" to "Cancelled",
        "closedBadge" to "Closed",
        "goingCount" to "going",
        "registerNow" to "Register",
        "joinWaitlist" to "Join Waitlist",
        "cancelReg" to "Cancel",
        "viewPass" to "View Pass",
        "addCalendar" to "Calendar",
        "posterBtn" to "Poster",
        "movedFrom" to "Moved from ",
        "overlapNotice" to "Overlaps with registered event: ",
        "bumpCap" to "+2 Seats",
        "extend48h" to "+48h",
        "changeVenue" to "Venue",
        "exportCsv" to "CSV",
        "cancelEvent" to "Cancel",
        "submitDraft" to "Submit",
        "newActivity" to "New Activity",
        "saveDraft" to "Save Draft",
        "approveBtn" to "Approve & Publish",
        "returnBtn" to "Return",
        "notiTitle" to "Notifications",
        "markAllRead" to "Mark all read",
        "postNews" to "Post Announcement"
    )

    fun forLang(lang: String): Map<String, String> = if (lang == "en") en else zh
}

/**
 * Sanitizes returnTo paths to prevent open-redirect vulnerabilities (AUTH-02 / NF-03).
 */
fun sanitizeReturnPath(raw: String?): String {
    if (raw.isNullOrBlank()) return "/"
    val trimmed = raw.trim()
    if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.contains("://") || trimmed.contains("\\")) {
        return "/"
    }
    return trimmed
}

fun ApplicationCall.currentSession(): AppSession {
    val existing = sessions.get<AppSession>()
    if (existing != null) return existing
    val fresh = AppSession()
    sessions.set(fresh)
    return fresh
}

suspend fun ApplicationCall.resolveAuthContext(appCtx: AppContext): UserRoleContext? {
    val sess = currentSession()
    if (sess.userId.isBlank()) return null
    return appCtx.txRunner.inTransaction {
        appCtx.userRepo.resolveRoleContext(sess.userId)
    }
}

suspend fun ApplicationCall.requireSignedIn(appCtx: AppContext): UserRoleContext? {
    val ctx = resolveAuthContext(appCtx)
    if (ctx != null) return ctx
    val target = sanitizeReturnPath(request.uri)
    val encoded = target.encodeURLParameter()
    respondRedirect("/login?returnTo=$encoded")
    return null
}

fun ApplicationCall.verifyCsrf(params: Parameters): Boolean {
    val sess = currentSession()
    val submitted = params["_csrf"] ?: request.headers["X-CSRF-Token"]
    return !submitted.isNullOrBlank() && submitted == sess.csrfToken
}

suspend fun ApplicationCall.respondPage(
    appCtx: AppContext,
    template: String,
    activeNav: String,
    extra: Map<String, Any?> = emptyMap(),
    status: HttpStatusCode = HttpStatusCode.OK
) {
    val sess = currentSession()
    val flash = sess.flash
    if (flash.isNotEmpty()) {
        sessions.set(sess.copy(flash = ""))
    }
    val roleCtx = if (sess.userId.isNotBlank()) {
        appCtx.txRunner.inTransaction { appCtx.userRepo.resolveRoleContext(sess.userId) }
    } else null

    val (myPassCount, unreadNotis, pendingReviews, demoUsers) = if (roleCtx != null) {
        appCtx.txRunner.inTransaction {
            val passes = appCtx.regRepo.findByStudent(roleCtx.user.userId).count {
                it.status == clubapp.domain.model.RegistrationStatus.REGISTERED ||
                    it.status == clubapp.domain.model.RegistrationStatus.WAITLISTED
            }
            val unread = appCtx.notiRepo.countUnread(roleCtx.user.userId)
            val pending = if (roleCtx.isTeacher || roleCtx.isAdmin) {
                appCtx.activityRepo.findPendingByClubIds(roleCtx.assignedClubIds).size
            } else 0
            val demos = if (appCtx.devMode) {
                appCtx.userRepo.findAll().filter { it.userId in setOf("2024116952", "2023110418", "T-00891", "2022110901") }
            } else emptyList()
            Quad(passes, unread, pending, demos)
        }
    } else Quad(0, 0, 0, emptyList())

    val clockStr = Instant.now(appCtx.clock).atZone(CAMPUS_ZONE)
        .format(DateTimeFormatter.ofPattern("HH:mm")) + " GMT+8"

    // Pebble requires non-null values in model map; omit null keys cleanly
    val model = LinkedHashMap<String, Any>()
    model["lang"] = sess.lang
    model["ui"] = UiBundle.forLang(sess.lang)
    model["csrfToken"] = sess.csrfToken
    model["flash"] = flash
    model["activeNav"] = activeNav
    model["clockReadout"] = clockStr
    model["devMode"] = appCtx.devMode
    model["currentUri"] = sanitizeReturnPath(request.uri)
    model["myPassCount"] = myPassCount
    model["unreadNotis"] = unreadNotis
    model["pendingReviews"] = pendingReviews
    model["demoUsers"] = demoUsers
    if (roleCtx != null) {
        model["auth"] = roleCtx
        model["currentUser"] = roleCtx.user
    }
    for ((k, v) in extra) {
        if (v != null) model[k] = v
    }

    response.headers.append(HttpHeaders.CacheControl, "no-store")
    respond(status, PebbleContent(template, model))
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
