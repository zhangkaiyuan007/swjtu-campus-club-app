package clubapp.domain.policy

import clubapp.domain.model.*
import java.time.Instant

object ActivityLifecycle {

    /**
     * Pure state derivation: Stored states (5) never drift out of sync with capacity or deadlines.
     */
    fun deriveStatus(
        activity: Activity,
        confirmedCount: Int,
        now: Instant
    ): DerivedActivityStatus {
        return when (activity.storedState) {
            StoredActivityState.DRAFT -> DerivedActivityStatus.DRAFT
            StoredActivityState.PENDING_REVIEW -> DerivedActivityStatus.PENDING_REVIEW
            StoredActivityState.RETURNED -> DerivedActivityStatus.RETURNED
            StoredActivityState.CANCELLED -> DerivedActivityStatus.CANCELLED
            StoredActivityState.PUBLISHED -> {
                val spotsLeft = (activity.capacity - confirmedCount).coerceAtLeast(0)
                when {
                    !now.isBefore(activity.endTime) -> DerivedActivityStatus.COMPLETED
                    !now.isBefore(activity.startTime) -> DerivedActivityStatus.IN_PROGRESS
                    !now.isBefore(activity.registrationDeadline) -> DerivedActivityStatus.CLOSED
                    spotsLeft == 0 -> DerivedActivityStatus.FULL
                    else -> DerivedActivityStatus.OPEN
                }
            }
        }
    }

    fun validateForSubmission(
        title: String,
        location: String,
        intro: String,
        requirements: String,
        capacity: Int,
        deadline: Instant,
        start: Instant,
        end: Instant,
        now: Instant
    ): Pair<String, String>? {
        if (title.isBlank() || title.length > 100) {
            return "Title must be 1–100 characters" to "活动标题需在 1–100 字以内"
        }
        if (location.isBlank() || location.length > 120) {
            return "Venue is required" to "请填写活动地点"
        }
        if (intro.isBlank() || intro.length > 5000) {
            return "Introduction is required" to "请填写活动内容简介"
        }
        if (requirements.isBlank()) {
            return "Participant requirements are required" to "请填写参与要求"
        }
        if (capacity !in 1..5000) {
            return "Attendance limit must be between 1 and 5,000" to "人数上限需在 1–5000 之间"
        }
        if (!deadline.isAfter(now)) {
            return "Registration deadline must be in the future" to "报名截止时间必须晚于当前时间"
        }
        if (deadline.isAfter(start)) {
            return "Registration deadline cannot be after event start" to "报名截止时间不能晚于活动开始时间"
        }
        if (!end.isAfter(start)) {
            return "Event end time must be after start time" to "活动结束时间必须晚于开始时间"
        }
        return null
    }
}

object EligibilityEvaluator {
    data class CheckResult(val eligible: Boolean, val reasonEn: String = "", val reasonZh: String = "")

    fun evaluate(
        user: UserAccount,
        rule: EligibilityRule,
        isMemberOfClub: Boolean
    ): CheckResult {
        if (user.yearOfStudy == 0) return CheckResult(true) // Staff preview/testing
        if (rule.allowedCampus != "Any" && !rule.allowedCampus.equals(user.campus, ignoreCase = true)) {
            return CheckResult(
                false,
                "Restricted to ${rule.allowedCampus} Campus",
                "仅限${if (rule.allowedCampus == "Xipu") "犀浦" else rule.allowedCampus}校区学生"
            )
        }
        if (rule.allowedYears.isNotEmpty() && user.yearOfStudy !in rule.allowedYears) {
            val yrs = rule.allowedYears.sorted().joinToString("/")
            return CheckResult(false, "Year $yrs only", "仅限大${yrs}年级")
        }
        if (rule.membersOnly && !isMemberOfClub) {
            return CheckResult(false, "Society members only", "仅限本社团成员")
        }
        return CheckResult(true)
    }
}

object ScheduleConflictDetector {
    fun findOverlappingActivity(
        target: Activity,
        existingConfirmedActivities: List<Activity>
    ): Activity? {
        return existingConfirmedActivities.firstOrNull { other ->
            other.id != target.id &&
                other.storedState != StoredActivityState.CANCELLED &&
                target.startTime.isBefore(other.endTime) &&
                other.startTime.isBefore(target.endTime)
        }
    }
}
