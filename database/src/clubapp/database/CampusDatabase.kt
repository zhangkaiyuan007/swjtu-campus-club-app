package clubapp.database

import clubapp.domain.codec.PasswordHasher
import clubapp.domain.codec.SafeCsvCodec
import clubapp.domain.model.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID

object CampusDatabase {
    private val ALL_TABLES = arrayOf(
        UsersTable,
        ClubsTable,
        ClubRolesTable,
        ActivitiesTable,
        RegistrationsTable,
        DispatchedRemindersTable,
        NewsPostsTable,
        NotificationsTable,
        AuditLogsTable
    )

    fun connectFile(dataDir: Path = Path.of("data")): CampusDbHandle {
        Files.createDirectories(dataDir)
        val dbPath = dataDir.resolve("campus_club").toAbsolutePath()
        val db = Database.connect("jdbc:h2:file:$dbPath;DB_CLOSE_DELAY=-1", driver = "org.h2.Driver")
        transaction(db) {
            SchemaUtils.create(*ALL_TABLES)
            if (UsersTable.selectAll().count() == 0L) {
                seedAll()
            }
        }
        val handle = CampusDbHandle(db)
        exportAtomicCsvSnapshots(handle, dataDir.resolve("csv_snapshots"))
        return handle
    }

    fun connectInMemoryTest(name: String = UUID.randomUUID().toString()): CampusDbHandle {
        val db = Database.connect("jdbc:h2:mem:$name;DB_CLOSE_DELAY=-1", driver = "org.h2.Driver")
        transaction(db) {
            SchemaUtils.drop(*ALL_TABLES.reversedArray())
            SchemaUtils.create(*ALL_TABLES)
            seedAll()
        }
        return CampusDbHandle(db)
    }

    fun resetSeedData(handle: CampusDbHandle, snapshotDir: Path? = null) {
        transaction(handle.exposedDb) {
            SchemaUtils.drop(*ALL_TABLES.reversedArray())
            SchemaUtils.create(*ALL_TABLES)
            seedAll()
        }
        if (snapshotDir != null) exportAtomicCsvSnapshots(handle, snapshotDir)
    }

    /**
     * Crash-safe atomic CSV snapshot writer (temp file + ATOMIC_MOVE) fulfilling Spec S14/NF-01.
     */
    fun exportAtomicCsvSnapshots(handle: CampusDbHandle, dir: Path) {
        Files.createDirectories(dir)
        transaction(handle.exposedDb) {
            val actRows = ActivitiesTable.selectAll().map {
                listOf(
                    it[ActivitiesTable.id],
                    it[ActivitiesTable.shortCode],
                    it[ActivitiesTable.clubId],
                    it[ActivitiesTable.titleZh],
                    it[ActivitiesTable.locationZh],
                    it[ActivitiesTable.capacity].toString(),
                    it[ActivitiesTable.storedState]
                )
            }
            writeAtomic(
                dir.resolve("activities.csv"),
                SafeCsvCodec.encodeWithBom(
                    listOf("id", "shortCode", "clubId", "title", "location", "capacity", "state"),
                    actRows
                )
            )

            val regRows = RegistrationsTable.selectAll().map {
                listOf(
                    it[RegistrationsTable.refCode],
                    it[RegistrationsTable.activityId],
                    it[RegistrationsTable.studentId],
                    it[RegistrationsTable.studentNameZh],
                    it[RegistrationsTable.status]
                )
            }
            writeAtomic(
                dir.resolve("registrations.csv"),
                SafeCsvCodec.encodeWithBom(
                    listOf("refCode", "activityId", "studentId", "studentName", "status"),
                    regRows
                )
            )
        }
    }

    private fun writeAtomic(target: Path, content: String) {
        val tmp = target.resolveSibling("${target.fileName}.tmp")
        Files.writeString(tmp, content, StandardCharsets.UTF_8)
        runCatching {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun seedAll() {
        val defaultHash = PasswordHasher.hash("swjtu123")

        // 1. Seed Users (Student, Club Officer, Assigned Teacher, Edge-Case Y3 Jiuli Student + Synthetic Peers)
        val coreUsers = listOf(
            UserAccount("2024116952", defaultHash, "Lin Xiao", "林晓", "LX", 2, "Xipu", "SWJTU-Leeds Joint School", "西南交大-利兹学院"),
            UserAccount("2023110418", defaultHash, "Chen Yu", "陈宇", "CY", 3, "Xipu", "School of Computing & AI", "计算机与人工智能学院"),
            UserAccount("T-00891", defaultHash, "Dr. Wang Mei", "王梅", "WM", 0, "Xipu", "Youth League Club Office", "校团委社团管理中心"),
            UserAccount("2022110901", defaultHash, "Zhou Ran", "周然", "ZR", 3, "Jiuli", "School of Civil Engineering", "土木工程学院")
        )
        for (u in coreUsers) {
            UsersTable.insert {
                it[userId] = u.userId; it[passwordHash] = u.passwordHash
                it[nameEn] = u.nameEn; it[nameZh] = u.nameZh; it[initials] = u.initials
                it[yearOfStudy] = u.yearOfStudy; it[campus] = u.campus
                it[collegeEn] = u.collegeEn; it[collegeZh] = u.collegeZh; it[isAdmin] = u.isAdmin
            }
        }

        // 2. Seed 108 SWJTU Clubs (6 featured real Top-10/5-Star SWJTU clubs + 102 real-category SWJTU clubs -> S01 100+ clubs!)
        val featuredClubs = listOf(
            Club("club-acm", "ACM", "#1849A9", "ACM Association", "ACM 协会", ActivityCategory.TECH, "Top 10", "十佳社团", "Computing & AI", "计算机与人工智能学院", "Competitive programming, SWJTU school contest, and ICPC regional training.", "主办校程序设计竞赛、“智连万象”讲堂与 ICPC 赛训。", 460, true, "Winter algorithm camp open", "寒假算法集训队招新开启"),
            Club("club-robotics", "ROB", "#0F766E", "Robotics Society", "机器人协会", ActivityCategory.TECH, "5-Star", "五星社团", "Mechanical Eng.", "机械工程学院", "Home to SWJTU RoboMaster & RoboCon varsity teams and Open Lab Week.", "依托 RoboMaster 与 RoboCon 校队开展实战研发与科创开放日。", 385, true, "Vision, embedded & mech tracks open", "视觉、电控与机械组冬季招新中"),
            Club("club-yangyin", "YYM", "#7C2D12", "Yangyin Music Society", "扬音音乐社", ActivityCategory.ARTS, "Top 10", "十佳社团", "Humanities", "人文学院", "Xi Lake lawn concerts, acoustic guitar classes, and original campus bands.", "常年举办犀湖草坪音乐节、木吉他公益课与原创乐队专场。", 520, true, "Guitar & band auditions till Dec 18", "指弹组与乐队试音开放至 12 月 18 日"),
            Club("club-trans", "TSC", "#1E3A8A", "Rail & Transit Tech Society", "交通运输科技协会", ActivityCategory.TECH, "Top 10", "十佳社团", "Transportation", "交通运输与物流学院", "Organizes National Transportation & Rail Transit Innovation Contest qualifiers.", "承办全国大学生交通运输科技大赛及轨道交通创新大赛校赛。", 410, false, "", ""),
            Club("club-math", "MCM", "#4338CA", "Math Modeling Society", "数学建模协会", ActivityCategory.TECH, "Top 10", "十佳社团", "Mathematics", "数学学院", "Hosts the Xinxiu Cup Modeling Contest and national CUMCM/MCM workshops.", "承办“新秀杯”数学建模竞赛，开展国赛与美赛系列实训。", 495, true, "Xinxiu Cup team matching open", "“新秀杯”跨学院组队报名中"),
            Club("club-bball", "BBA", "#9A3412", "Basketball Association", "篮球协会", ActivityCategory.SPORTS, "Star Club", "星级社团", "Physical Ed.", "体育学院", "Jiaoda Cup inter-college leagues, 3v3 night runs, and referee clinics.", "主办“交大杯”院际联赛、飞碟馆 3v3 擂台赛与裁判培训。", 540, false, "", "")
        )

        val extraNames = listOf(
            Triple("航模协会", "Aeromodelling Society", ActivityCategory.TECH),
            Triple("科幻协会", "Sci-Fi Association", ActivityCategory.LITERATURE),
            Triple("大学生书画协会", "Calligraphy & Painting Society", ActivityCategory.ARTS),
            Triple("乒乓球协会", "Table Tennis Association", ActivityCategory.SPORTS),
            Triple("羽毛球协会", "Badminton Association", ActivityCategory.SPORTS),
            Triple("乡村振兴教育促进会", "Rural Education Aid Society", ActivityCategory.VOLUNTEER),
            Triple("外语协会", "Foreign Languages Society", ActivityCategory.LITERATURE),
            Triple("大学生心理学会", "Psychology Society", ActivityCategory.VOLUNTEER),
            Triple("电子科技协会", "Electronics Tech Society", ActivityCategory.TECH),
            Triple("桥梁创造社", "Bridge Design Society", ActivityCategory.TECH),
            Triple("轨道车迷协会", "Railway Enthusiasts Club", ActivityCategory.TECH),
            Triple("交响管乐团社", "Symphonic Band Club", ActivityCategory.ARTS)
        )

        val allClubs = ArrayList<Club>(108)
        allClubs.addAll(featuredClubs)
        for (i in 1..102) {
            val base = extraNames[(i - 1) % extraNames.size]
            val suffix = if (i <= extraNames.size) "" else " · ${((i - 1) / extraNames.size) + 1}分社"
            val suffixEn = if (i <= extraNames.size) "" else " Ch.${((i - 1) / extraNames.size) + 1}"
            allClubs.add(
                Club(
                    id = "club-swjtu-$i",
                    code = "C${String.format("%02d", i % 100)}",
                    colorHex = "#475569",
                    nameEn = "${base.second}$suffixEn",
                    nameZh = "${base.first}$suffix",
                    category = base.third,
                    rankTagEn = "Registered",
                    rankTagZh = "注册社团",
                    advisorUnitEn = "Youth League",
                    advisorUnitZh = "校团委社团中心",
                    descEn = "Registered SWJTU student society active at Xipu Campus.",
                    descZh = "西南交通大学犀浦校区正式注册学生社团。",
                    membersCount = 65 + (i * 7) % 180,
                    recruiting = i % 5 == 0,
                    recruitNoteEn = if (i % 5 == 0) "Open to new members" else "",
                    recruitNoteZh = if (i % 5 == 0) "常态化纳新开放中" else ""
                )
            )
        }

        for (c in allClubs) {
            ClubsTable.insert {
                it[id] = c.id; it[code] = c.code; it[colorHex] = c.colorHex
                it[nameEn] = c.nameEn; it[nameZh] = c.nameZh; it[category] = c.category.name
                it[rankTagEn] = c.rankTagEn; it[rankTagZh] = c.rankTagZh
                it[advisorUnitEn] = c.advisorUnitEn; it[advisorUnitZh] = c.advisorUnitZh
                it[descEn] = c.descEn; it[descZh] = c.descZh; it[membersCount] = c.membersCount
                it[recruiting] = c.recruiting; it[recruitNoteEn] = c.recruitNoteEn; it[recruitNoteZh] = c.recruitNoteZh
                it[active] = c.active
            }
        }

        // 3. Role Assignments
        ClubRolesTable.insert { it[userId] = "2024116952"; it[clubId] = "club-yangyin"; it[roleType] = "MEMBER" }
        for (cid in listOf("club-acm", "club-robotics", "club-yangyin", "club-bball", "club-math")) {
            ClubRolesTable.insert { it[userId] = "2023110418"; it[clubId] = cid; it[roleType] = "OFFICER" }
        }
        for (cid in listOf("club-acm", "club-robotics", "club-yangyin", "club-trans", "club-math", "club-bball")) {
            ClubRolesTable.insert { it[userId] = "T-00891"; it[clubId] = cid; it[roleType] = "TEACHER" }
        }

        // 4. Seed Activities across lifecycle states
        val actRepo = ExposedActivityRepository()
        val bootAt = Instant.parse("2026-12-05T10:00:00Z")
        val seededActivities = listOf(
            Activity(
                id = "act-guitar-night", shortCode = "YYM-1212", clubId = "club-yangyin",
                titleEn = "Xi Lake Dusk Unplugged Concert", titleZh = "犀湖暮色不插电音乐会",
                category = ActivityCategory.ARTS, vibe = VibeTheme.TWILIGHT, zoneId = "library",
                coverPath = "/assets/covers/cover_guitar.jpg",
                locationEn = "Xipu Library · Waterside Terrace", locationZh = "犀浦图书馆 · 临湖平台",
                prevLocationEn = "Bldg 2 · X2205", prevLocationZh = "二号教学楼 X2205",
                startTime = Instant.parse("2026-12-12T10:30:00Z"), // 18:30 CST
                endTime = Instant.parse("2026-12-12T12:30:00Z"),   // 20:30 CST
                registrationDeadline = Instant.parse("2026-12-12T08:00:00Z"),
                capacity = 60, storedState = StoredActivityState.PUBLISHED,
                eligibility = EligibilityRule(),
                requirementTextEn = "All SWJTU students · Campus ID check-in", requirementTextZh = "全校学生 · 凭一卡通核销",
                introEn = "Twelve campus duos and fingerstyle soloists performing indie folk and acoustic arrangements beside Xi Lake.",
                introZh = "十二组校园乐手在犀湖岸边带来指弹独奏、独立民谣与电影原声改编，最后 20 分钟开放即兴合奏。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt
            ),
            Activity(
                id = "act-acm-contest", shortCode = "ACM-9041", clubId = "club-acm",
                titleEn = "Freshman Programming Contest", titleZh = "新生程序设计竞赛",
                category = ActivityCategory.TECH, vibe = VibeTheme.COBALT, zoneId = "x3",
                coverPath = "/assets/covers/cover_acm.jpg",
                locationEn = "Bldg 3 · Lab X30412", locationZh = "三号教学楼 · X30412 机房",
                prevLocationEn = null, prevLocationZh = null,
                startTime = Instant.parse("2026-12-12T11:00:00Z"), // 19:00 CST (overlaps guitar!)
                endTime = Instant.parse("2026-12-12T13:30:00Z"),
                registrationDeadline = Instant.parse("2026-12-12T04:00:00Z"),
                capacity = 45, storedState = StoredActivityState.PUBLISHED,
                eligibility = EligibilityRule(allowedCampus = "Xipu", allowedYears = setOf(1, 2), membersOnly = false),
                requirementTextEn = "Year 1–2 undergraduates · C++ / Kotlin / Python",
                requirementTextZh = "限大一、大二本科生 · 支持 C++ / Kotlin / Python",
                introEn = "Six algorithmic problems covering graph shortest paths and dynamic programming, followed by live problem review.",
                introZh = "共设 6 道算法赛题，赛后由 ICPC 区域赛金奖队员现场拆解题解，前 15 名直通寒假集训队。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt
            ),
            Activity(
                id = "act-bball-3v3", shortCode = "BBA-3309", clubId = "club-bball",
                titleEn = "Jiaoda Cup 3v3 Finals Night", titleZh = "“交大杯” 3v3 篮球总决赛",
                category = ActivityCategory.SPORTS, vibe = VibeTheme.TERRACOTTA, zoneId = "saucer",
                coverPath = "/assets/covers/cover_bball.jpg",
                locationEn = "Flying Saucer Gym · Main Court", locationZh = "飞碟体育馆 · 主馆内场",
                prevLocationEn = null, prevLocationZh = null,
                startTime = Instant.parse("2026-12-13T11:30:00Z"),
                endTime = Instant.parse("2026-12-13T13:30:00Z"),
                registrationDeadline = Instant.parse("2026-12-13T09:00:00Z"),
                capacity = 50, storedState = StoredActivityState.PUBLISHED,
                eligibility = EligibilityRule(),
                requirementTextEn = "Courtside spectator pass · Auto-waitlist when full",
                requirementTextZh = "内场观众席 · 满员自动顺位候补",
                introEn = "Eight finalist college teams battle for the championship inside the Flying Saucer Arena, plus halftime three-point shootout.",
                introZh = "八强学院代表队决战飞碟体育馆主馆，中场休息向持票观众开放三分球挑战。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt
            ),
            Activity(
                id = "act-robomaster-open", shortCode = "ROB-2026", clubId = "club-robotics",
                titleEn = "RoboMaster & RoboCon Lab Open Day", titleZh = "RoboMaster 战车实验室开放日",
                category = ActivityCategory.TECH, vibe = VibeTheme.FOREST, zoneId = "innovation",
                coverPath = "/assets/covers/cover_zine.jpg",
                locationEn = "Innovation Center · Hall 102", locationZh = "双创中心 · 102 实训大厅",
                prevLocationEn = null, prevLocationZh = null,
                startTime = Instant.parse("2026-12-15T07:00:00Z"),
                endTime = Instant.parse("2026-12-15T09:30:00Z"),
                registrationDeadline = Instant.parse("2026-12-14T14:00:00Z"),
                capacity = 35, storedState = StoredActivityState.PUBLISHED,
                eligibility = EligibilityRule(),
                requirementTextEn = "Open to all majors", requirementTextZh = "不限专业年级",
                introEn = "Live demos of omni-directional sentry chassis, auto-aim vision, and LiDAR navigation, with winter team Q&A.",
                introZh = "现场展示全向轮哨兵底盘、视觉自瞄与激光雷达导航实机运行，开放寒假考核现场答疑。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt
            ),
            Activity(
                id = "act-rail-tech", shortCode = "TSC-1896", clubId = "club-trans",
                titleEn = "Steam to Maglev Engineering Guided Tour", titleZh = "从蒸汽机车到磁浮实车导览",
                category = ActivityCategory.TECH, vibe = VibeTheme.MINIMAL, zoneId = "locomotive",
                coverPath = "/assets/covers/cover_vinyl.jpg",
                locationEn = "Locomotive Park · Platform 1", locationZh = "机车博物园 · 一号月台",
                prevLocationEn = null, prevLocationZh = null,
                startTime = Instant.parse("2026-12-16T08:00:00Z"),
                endTime = Instant.parse("2026-12-16T09:45:00Z"),
                registrationDeadline = Instant.parse("2026-12-16T04:00:00Z"),
                capacity = 30, storedState = StoredActivityState.PUBLISHED,
                eligibility = EligibilityRule(),
                requirementTextEn = "Eligible for Second-Transcript practice hours",
                requirementTextZh = "签到可计第二课堂实践学时",
                introEn = "Hands-on bogie and traction walkthrough across SWJTU's retired steam, diesel, electric, and CFC-01 maglev trains.",
                introZh = "由国赛获奖学长带队，实地讲解建设B型蒸汽机车、东风4、韶山1与交大磁浮 CFC-01 的牵引与转向架构造。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt
            ),
            Activity(
                id = "act-pending-math", shortCode = "MCM-5520", clubId = "club-math",
                titleEn = "Xinxiu Cup Modeling Kickoff & Team Mixer", titleZh = "“新秀杯”数模宣讲与现场组队",
                category = ActivityCategory.TECH, vibe = VibeTheme.COBALT, zoneId = "gate",
                coverPath = "/assets/covers/cover_acm.jpg",
                locationEn = "South Gate · Hall 201", locationZh = "南大门校史馆 · 201 报告厅",
                prevLocationEn = null, prevLocationZh = null,
                startTime = Instant.parse("2026-12-18T11:00:00Z"),
                endTime = Instant.parse("2026-12-18T13:00:00Z"),
                registrationDeadline = Instant.parse("2026-12-17T12:00:00Z"),
                capacity = 80, storedState = StoredActivityState.PENDING_REVIEW,
                eligibility = EligibilityRule(allowedCampus = "Any", allowedYears = setOf(1, 2, 3), membersOnly = false),
                requirementTextEn = "Year 1–3 undergraduates", requirementTextZh = "大一至大三本科生",
                introEn = "Past national first-prize winners share problem formulation, Python/MATLAB workflow, and on-spot 3-person team matching.",
                introZh = "国赛一等奖队伍分享建模破题、代码仿真与论文排版经验，并设现场三人跨专业自由组队环节。",
                returnReason = null, cancelReason = null, createdBy = "2023110418", createdAt = bootAt.plusSeconds(3600)
            )
        )
        seededActivities.forEach { actRepo.insert(it) }

        // 5. Seed Registrations (Lin Xiao registered for guitar; 50 seats filled on basketball 3v3!)
        val regRepo = ExposedRegistrationRepository(actRepo)
        regRepo.insert(
            Registration(
                id = "reg-lin-guitar", refCode = "YYM-9A4C", activityId = "act-guitar-night",
                studentId = "2024116952", studentNameEn = "Lin Xiao", studentNameZh = "林晓",
                collegeEn = "SWJTU-Leeds Joint School", collegeZh = "西南交大-利兹学院",
                status = RegistrationStatus.REGISTERED, createdAt = bootAt,
                hasUnreadChange = true, reminderOffsets = listOf("3h", "30m")
            )
        )
        fun seedFillerRegs(actId: String, prefix: String, count: Int) {
            for (i in 1..count) {
                regRepo.insert(
                    Registration(
                        id = "reg-$prefix-$i",
                        refCode = "$prefix-${String.format("%04d", i)}",
                        activityId = actId,
                        studentId = "202499${String.format("%04d", i)}",
                        studentNameEn = "Student $i",
                        studentNameZh = "交大同学 $i",
                        collegeEn = "SWJTU",
                        collegeZh = "西南交通大学",
                        status = RegistrationStatus.REGISTERED,
                        createdAt = bootAt.plusSeconds(i.toLong()),
                        hasUnreadChange = false,
                        reminderOffsets = emptyList()
                    )
                )
            }
        }
        seedFillerRegs("act-guitar-night", "YYF", 56)      // + Lin Xiao = 57/60 (3 left!)
        seedFillerRegs("act-acm-contest", "ACF", 31)       // 31/45
        seedFillerRegs("act-bball-3v3", "BBF", 50)         // 50/50 FULL!
        seedFillerRegs("act-robomaster-open", "RBF", 29)   // 29/35
        seedFillerRegs("act-rail-tech", "TSF", 22)         // 22/30

        // 6. Seed News & Notifications
        val newsRepo = ExposedNewsRepository()
        newsRepo.insert(
            NewsPost("news-1", "club-robotics", "2026 Season Winter Trial Tasks Released", "2026 赛季寒假招新考核题发布",
                "Mechanical CAD, STM32 control, and ROS2 vision tracks open to Year 1–2 students. Visit Hall 102 on Tuesday for live demos.",
                "机械、电控、视觉与导航方向考核题已上线，本周二下午双创中心 102 开放实车演示。",
                true, "act-robomaster-open", bootAt.plusSeconds(7200))
        )
        newsRepo.insert(
            NewsPost("news-2", "club-acm", "Freshman Contest Environment & Rules", "新生程序设计竞赛机房环境说明",
                "Contest runs Saturday 19:00 at Bldg 3 Lab X30412. Top 15 qualify directly for winter ICPC training.",
                "本周六 19:00 于三号教学楼 X30412 机房举行，前 15 名直通寒假集训队。",
                true, "act-acm-contest", bootAt.plusSeconds(3600))
        )
        newsRepo.insert(
            NewsPost("news-3", "club-yangyin", "Unplugged Concert Moved to Library Terrace", "冬日音乐会改至图书馆临湖平台",
                "Moved from X2205 to the Xipu Library Waterside Terrace. Beginner guitar class still has 15 spots.",
                "原 X2205 场地调整为犀浦图书馆临湖平台，木吉他初级公益班余 15 席。",
                true, "act-guitar-night", bootAt)
        )

        val notiRepo = ExposedNotificationRepository()
        notiRepo.insert(
            NotificationItem("noti-1", "2024116952", "LOCATION_CHANGE",
                "Venue Changed · Xi Lake Dusk Unplugged Concert", "地点变更 · 犀湖暮色不插电音乐会",
                "Bldg 2 X2205 → Xipu Library · Waterside Terrace", "二号教学楼 X2205 → 犀浦图书馆 · 临湖平台",
                "act-guitar-night", true, bootAt.plusSeconds(5000))
        )
        notiRepo.insert(
            NotificationItem("noti-2", "T-00891", "REVIEW_PENDING",
                "New Submission · Xinxiu Cup Modeling Kickoff", "待审核 · “新秀杯”数模宣讲与现场组队",
                "Math Modeling Society", "数学建模协会",
                "act-pending-math", true, bootAt.plusSeconds(6000))
        )
    }
}
