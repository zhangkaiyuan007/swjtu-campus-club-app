package clubapp.database

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

object UsersTable : Table("users") {
    val userId = varchar("user_id", 40)
    val passwordHash = varchar("password_hash", 256)
    val nameEn = varchar("name_en", 100)
    val nameZh = varchar("name_zh", 100)
    val initials = varchar("initials", 8)
    val yearOfStudy = integer("year_of_study")
    val campus = varchar("campus", 32)
    val collegeEn = varchar("college_en", 120)
    val collegeZh = varchar("college_zh", 120)
    val isAdmin = bool("is_admin").default(false)

    override val primaryKey = PrimaryKey(userId)
}

object ClubsTable : Table("clubs") {
    val id = varchar("id", 48)
    val code = varchar("code", 12)
    val colorHex = varchar("color_hex", 16)
    val nameEn = varchar("name_en", 140)
    val nameZh = varchar("name_zh", 140)
    val category = varchar("category", 24)
    val rankTagEn = varchar("rank_tag_en", 48)
    val rankTagZh = varchar("rank_tag_zh", 48)
    val advisorUnitEn = varchar("advisor_unit_en", 120)
    val advisorUnitZh = varchar("advisor_unit_zh", 120)
    val descEn = varchar("desc_en", 600)
    val descZh = varchar("desc_zh", 600)
    val membersCount = integer("members_count")
    val recruiting = bool("recruiting").default(false)
    val recruitNoteEn = varchar("recruit_note_en", 240).default("")
    val recruitNoteZh = varchar("recruit_note_zh", 240).default("")
    val active = bool("active").default(true)

    override val primaryKey = PrimaryKey(id)
}

object ClubRolesTable : Table("club_roles") {
    val userId = varchar("user_id", 40).references(UsersTable.userId, onDelete = ReferenceOption.CASCADE)
    val clubId = varchar("club_id", 48).references(ClubsTable.id, onDelete = ReferenceOption.CASCADE)
    val roleType = varchar("role_type", 24) // "OFFICER", "TEACHER", "MEMBER"

    override val primaryKey = PrimaryKey(userId, clubId, roleType)
}

object ActivitiesTable : Table("activities") {
    val id = varchar("id", 48)
    val shortCode = varchar("short_code", 24).uniqueIndex()
    val clubId = varchar("club_id", 48).references(ClubsTable.id, onDelete = ReferenceOption.RESTRICT)
    val titleEn = varchar("title_en", 160)
    val titleZh = varchar("title_zh", 160)
    val category = varchar("category", 24)
    val vibe = varchar("vibe", 24)
    val zoneId = varchar("zone_id", 24)
    val coverPath = varchar("cover_path", 180)
    val locationEn = varchar("location_en", 160)
    val locationZh = varchar("location_zh", 160)
    val prevLocationEn = varchar("prev_location_en", 160).nullable()
    val prevLocationZh = varchar("prev_location_zh", 160).nullable()
    val startEpochMs = long("start_epoch_ms")
    val endEpochMs = long("end_epoch_ms")
    val deadlineEpochMs = long("deadline_epoch_ms")
    val capacity = integer("capacity")
    val storedState = varchar("stored_state", 24).index()
    val allowedCampus = varchar("allowed_campus", 24).default("Any")
    val allowedYearsCsv = varchar("allowed_years_csv", 32).default("1,2,3,4")
    val membersOnly = bool("members_only").default(false)
    val requirementTextEn = varchar("req_text_en", 500)
    val requirementTextZh = varchar("req_text_zh", 500)
    val introEn = varchar("intro_en", 5000)
    val introZh = varchar("intro_zh", 5000)
    val returnReason = varchar("return_reason", 600).nullable()
    val cancelReason = varchar("cancel_reason", 600).nullable()
    val createdBy = varchar("created_by", 40)
    val createdAtMs = long("created_at_ms")

    override val primaryKey = PrimaryKey(id)
}

object RegistrationsTable : Table("registrations") {
    val id = varchar("id", 48)
    val refCode = varchar("ref_code", 24).uniqueIndex()
    val activityId = varchar("activity_id", 48).references(ActivitiesTable.id, onDelete = ReferenceOption.CASCADE).index()
    val studentId = varchar("student_id", 40).index()
    val studentNameEn = varchar("student_name_en", 100)
    val studentNameZh = varchar("student_name_zh", 100)
    val collegeEn = varchar("college_en", 120)
    val collegeZh = varchar("college_zh", 120)
    val status = varchar("status", 32).index()
    val createdAtMs = long("created_at_ms")
    val hasUnreadChange = bool("has_unread_change").default(false)
    val reminderOffsetsCsv = varchar("reminder_offsets_csv", 32).default("1h")

    override val primaryKey = PrimaryKey(id)
}

object DispatchedRemindersTable : Table("dispatched_reminders") {
    val regId = varchar("reg_id", 48).references(RegistrationsTable.id, onDelete = ReferenceOption.CASCADE)
    val offsetKey = varchar("offset_key", 12)
    val sentAtMs = long("sent_at_ms")

    override val primaryKey = PrimaryKey(regId, offsetKey)
}

object NewsPostsTable : Table("news_posts") {
    val id = varchar("id", 48)
    val clubId = varchar("club_id", 48).references(ClubsTable.id, onDelete = ReferenceOption.CASCADE).index()
    val titleEn = varchar("title_en", 160)
    val titleZh = varchar("title_zh", 160)
    val bodyEn = varchar("body_en", 5000)
    val bodyZh = varchar("body_zh", 5000)
    val isRecruitment = bool("is_recruitment").default(false)
    val linkedActivityId = varchar("linked_activity_id", 48).nullable()
    val publishedAtMs = long("published_at_ms")
    val deleted = bool("deleted").default(false)

    override val primaryKey = PrimaryKey(id)
}

object NotificationsTable : Table("notifications") {
    val id = varchar("id", 48)
    val recipientId = varchar("recipient_id", 40).index()
    val type = varchar("type", 32)
    val titleEn = varchar("title_en", 200)
    val titleZh = varchar("title_zh", 200)
    val bodyEn = varchar("body_en", 600)
    val bodyZh = varchar("body_zh", 600)
    val activityId = varchar("activity_id", 48).nullable()
    val unread = bool("unread").default(true)
    val createdAtMs = long("created_at_ms")

    override val primaryKey = PrimaryKey(id)
}

object AuditLogsTable : Table("audit_logs") {
    val id = varchar("id", 48)
    val actorId = varchar("actor_id", 40)
    val action = varchar("action", 48)
    val targetType = varchar("target_type", 32)
    val targetId = varchar("target_id", 48)
    val detail = varchar("detail", 600)
    val createdAtMs = long("created_at_ms")

    override val primaryKey = PrimaryKey(id)
}
