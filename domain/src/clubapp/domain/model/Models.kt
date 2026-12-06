package clubapp.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val CAMPUS_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

enum class StoredActivityState {
    DRAFT,
    PENDING_REVIEW,
    RETURNED,
    PUBLISHED,
    CANCELLED
}

enum class DerivedActivityStatus {
    DRAFT,
    PENDING_REVIEW,
    RETURNED,
    OPEN,
    FULL,
    CLOSED,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED
}

enum class RegistrationStatus {
    REGISTERED,
    WAITLISTED,
    CANCELLED_BY_STUDENT,
    ACTIVITY_CANCELLED
}

enum class ActivityCategory(val labelEn: String, val labelZh: String) {
    TECH("Sci-Tech", "科创"),
    ARTS("Arts", "文艺"),
    SPORTS("Sports", "体育"),
    LITERATURE("Letters", "人文"),
    VOLUNTEER("Service", "公益")
}

enum class VibeTheme(
    val id: String,
    val nameEn: String,
    val nameZh: String,
    val bgHex: String,
    val surfaceHex: String,
    val inkHex: String,
    val mutedHex: String,
    val accentHex: String,
    val btnTextHex: String
) {
    MINIMAL("minimal", "Minimal", "素白", "#F7F7F8", "#FFFFFF", "#131517", "#687076", "#131517", "#FFFFFF"),
    TWILIGHT("twilight", "Dusk", "暮色", "#161412", "#211E1B", "#F5F2EB", "#A8A096", "#E5A93C", "#161412"),
    COBALT("cobalt", "Klein", "交大蓝", "#F3F6FC", "#FFFFFF", "#0F172A", "#5B677D", "#1849A9", "#FFFFFF"),
    FOREST("forest", "Pine", "松青", "#111916", "#192420", "#ECF4F0", "#94ACA0", "#34D399", "#0B1913"),
    TERRACOTTA("terracotta", "Brick", "红砖", "#FAF5F0", "#FFFFFF", "#1F1612", "#756156", "#9E4B33", "#FFFFFF");

    companion object {
        fun fromId(raw: String?): VibeTheme =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: COBALT
    }
}

data class UserAccount(
    val userId: String,
    val passwordHash: String,
    val nameEn: String,
    val nameZh: String,
    val initials: String,
    val yearOfStudy: Int, // 0 for staff/teachers, 1..4 for undergrads
    val campus: String,   // "Xipu", "Jiuli", "Emei"
    val collegeEn: String,
    val collegeZh: String,
    val isAdmin: Boolean = false
) {
    fun displayName(lang: String): String = if (lang == "zh") nameZh else nameEn
}

data class UserRoleContext(
    val user: UserAccount,
    val officerClubIds: Set<String>,
    val assignedClubIds: Set<String>,
    val memberClubIds: Set<String>
) {
    val isOfficer: Boolean get() = officerClubIds.isNotEmpty()
    val isTeacher: Boolean get() = assignedClubIds.isNotEmpty()
    val isAdmin: Boolean get() = user.isAdmin

    fun canManageClub(clubId: String): Boolean = user.isAdmin || clubId in officerClubIds
    fun canReviewClub(clubId: String): Boolean = user.isAdmin || clubId in assignedClubIds
}

data class Club(
    val id: String,
    val code: String,
    val colorHex: String,
    val nameEn: String,
    val nameZh: String,
    val category: ActivityCategory,
    val rankTagEn: String,
    val rankTagZh: String,
    val advisorUnitEn: String,
    val advisorUnitZh: String,
    val descEn: String,
    val descZh: String,
    val membersCount: Int,
    val recruiting: Boolean,
    val recruitNoteEn: String,
    val recruitNoteZh: String,
    val active: Boolean = true
) {
    fun displayName(lang: String): String = if (lang == "zh") nameZh else nameEn
    fun displayDesc(lang: String): String = if (lang == "zh") descZh else descEn
    fun displayRank(lang: String): String = if (lang == "zh") rankTagZh else rankTagEn
    fun displayAdvisor(lang: String): String = if (lang == "zh") advisorUnitZh else advisorUnitEn
    fun displayRecruitNote(lang: String): String = if (lang == "zh") recruitNoteZh else recruitNoteEn
}

data class EligibilityRule(
    val allowedCampus: String = "Any",
    val allowedYears: Set<Int> = setOf(1, 2, 3, 4),
    val membersOnly: Boolean = false
)

data class Activity(
    val id: String,
    val shortCode: String,
    val clubId: String,
    val titleEn: String,
    val titleZh: String,
    val category: ActivityCategory,
    val vibe: VibeTheme,
    val zoneId: String, // "library", "x3", "saucer", "innovation", "locomotive", "gate"
    val coverPath: String,
    val locationEn: String,
    val locationZh: String,
    val prevLocationEn: String?,
    val prevLocationZh: String?,
    val startTime: Instant,
    val endTime: Instant,
    val registrationDeadline: Instant,
    val capacity: Int,
    val storedState: StoredActivityState,
    val eligibility: EligibilityRule,
    val requirementTextEn: String,
    val requirementTextZh: String,
    val introEn: String,
    val introZh: String,
    val returnReason: String?,
    val cancelReason: String?,
    val createdBy: String,
    val createdAt: Instant
) {
    fun displayTitle(lang: String): String = if (lang == "zh") titleZh else titleEn
    fun displayLocation(lang: String): String = if (lang == "zh") locationZh else locationEn
    fun displayPrevLocation(lang: String): String? = if (lang == "zh") prevLocationZh else prevLocationEn
    fun displayIntro(lang: String): String = if (lang == "zh") introZh else introEn
    fun displayReq(lang: String): String = if (lang == "zh") requirementTextZh else requirementTextEn

    private fun zonedStart(): ZonedDateTime = startTime.atZone(CAMPUS_ZONE)
    private fun zonedEnd(): ZonedDateTime = endTime.atZone(CAMPUS_ZONE)

    val monthShort: String
        get() = zonedStart().format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)).uppercase()

    val dayNum: String
        get() = zonedStart().format(DateTimeFormatter.ofPattern("dd"))

    val startHhMm: String
        get() = zonedStart().format(DateTimeFormatter.ofPattern("HH:mm"))

    val endHhMm: String
        get() = zonedEnd().format(DateTimeFormatter.ofPattern("HH:mm"))

    fun dateLabel(lang: String): String =
        if (lang == "zh") zonedStart().format(DateTimeFormatter.ofPattern("M月d日"))
        else zonedStart().format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))

    fun weekdayLabel(lang: String): String =
        if (lang == "zh") {
            when (zonedStart().dayOfWeek.value) {
                1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"
                5 -> "周五"; 6 -> "周六"; else -> "周日"
            }
        } else {
            zonedStart().format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
        }

    val deadlineFormatted: String
        get() = registrationDeadline.atZone(CAMPUS_ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}

data class Registration(
    val id: String,
    val refCode: String,
    val activityId: String,
    val studentId: String,
    val studentNameEn: String,
    val studentNameZh: String,
    val collegeEn: String,
    val collegeZh: String,
    val status: RegistrationStatus,
    val createdAt: Instant,
    val hasUnreadChange: Boolean = false,
    val reminderOffsets: List<String> = listOf("1h")
) {
    val createdFormatted: String
        get() = createdAt.atZone(CAMPUS_ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}

data class NewsPost(
    val id: String,
    val clubId: String,
    val titleEn: String,
    val titleZh: String,
    val bodyEn: String,
    val bodyZh: String,
    val isRecruitment: Boolean,
    val linkedActivityId: String?,
    val publishedAt: Instant,
    val deleted: Boolean = false
) {
    val dateShort: String
        get() = publishedAt.atZone(CAMPUS_ZONE)
            .format(DateTimeFormatter.ofPattern("MMM dd", Locale.ENGLISH))
            .uppercase()

    fun displayTitle(lang: String): String = if (lang == "zh") titleZh else titleEn
    fun displayBody(lang: String): String = if (lang == "zh") bodyZh else bodyEn
}

data class NotificationItem(
    val id: String,
    val recipientId: String,
    val type: String,
    val titleEn: String,
    val titleZh: String,
    val bodyEn: String,
    val bodyZh: String,
    val activityId: String?,
    val unread: Boolean,
    val createdAt: Instant
) {
    fun displayTitle(lang: String): String = if (lang == "zh") titleZh else titleEn
    fun displayBody(lang: String): String = if (lang == "zh") bodyZh else bodyEn

    val timeShort: String
        get() = createdAt.atZone(CAMPUS_ZONE).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}

data class AuditEntry(
    val id: String,
    val actorId: String,
    val action: String,
    val targetType: String,
    val targetId: String,
    val detail: String,
    val createdAt: Instant
)

// Sealed outcome types (Part 1 Kotlin Sealed Interface Callback)
sealed interface RegistrationOutcome {
    data class Confirmed(val registration: Registration) : RegistrationOutcome
    data class Waitlisted(val registration: Registration, val queuePosition: Int) : RegistrationOutcome
    data class AlreadyRegistered(val existing: Registration) : RegistrationOutcome
    data class Ineligible(val reasonEn: String, val reasonZh: String) : RegistrationOutcome
    data object DeadlinePassed : RegistrationOutcome
    data object NotPublishedOrCancelled : RegistrationOutcome
}

sealed interface MutationOutcome {
    data class Success(val promotedCount: Int = 0) : MutationOutcome
    data class ValidationFailed(val messageEn: String, val messageZh: String) : MutationOutcome
    data object Forbidden : MutationOutcome
    data object NotFound : MutationOutcome
}
