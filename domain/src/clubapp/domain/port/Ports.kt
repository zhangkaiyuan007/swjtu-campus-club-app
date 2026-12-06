package clubapp.domain.port

import clubapp.domain.model.*
import java.time.Instant

interface TransactionRunner {
    suspend fun <T> inTransaction(block: () -> T): T
}

interface IdentityProvider {
    fun authenticate(userId: String, rawPassword: String): UserAccount?
}

interface UserRepository {
    fun findById(userId: String): UserAccount?
    fun findAll(): List<UserAccount>
    fun resolveRoleContext(userId: String): UserRoleContext?
    fun insert(user: UserAccount)
}

interface ClubRepository {
    fun findById(clubId: String): Club?
    fun findAllActive(): List<Club>
    fun search(query: String?, category: ActivityCategory?, recruitingOnly: Boolean): List<Club>
}

interface ActivityRepository {
    fun findById(id: String): Activity?
    fun findByShortCode(shortCode: String): Activity?
    fun findAllPublishedAndCancelled(): List<Activity>
    fun findByClubIds(clubIds: Set<String>): List<Activity>
    fun findPendingByClubIds(clubIds: Set<String>): List<Activity>
    fun insert(activity: Activity)
    fun update(activity: Activity)
}

interface RegistrationRepository {
    fun findActiveForStudent(activityId: String, studentId: String): Registration?
    fun findById(regId: String): Registration?
    fun findByStudent(studentId: String): List<Registration>
    fun findByActivity(activityId: String): List<Registration>
    fun countConfirmed(activityId: String): Int
    fun findWaitlistOrdered(activityId: String): List<Registration>
    fun insert(registration: Registration)
    fun update(registration: Registration)
    fun markUnreadChangeForActivity(activityId: String)
    fun cancelAllForActivity(activityId: String)
    fun findDueUndispatchedReminders(now: Instant): List<DueReminderRecord>
    fun markReminderDispatched(regId: String, offsetKey: String, sentAt: Instant)
}

data class DueReminderRecord(
    val regId: String,
    val studentId: String,
    val activity: Activity,
    val offsetKey: String
)

interface NewsRepository {
    fun findRecent(clubId: String? = null, limit: Int = 30): List<NewsPost>
    fun insert(post: NewsPost)
}

interface NotificationRepository {
    fun findByRecipient(userId: String, limit: Int = 30): List<NotificationItem>
    fun countUnread(userId: String): Int
    fun insert(item: NotificationItem)
    fun markAllRead(userId: String)
}

interface AuditRepository {
    fun append(entry: AuditEntry)
    fun findRecent(limit: Int = 50): List<AuditEntry>
}
