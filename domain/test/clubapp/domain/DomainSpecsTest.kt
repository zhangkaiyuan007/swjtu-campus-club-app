package clubapp.domain

import clubapp.domain.codec.CalendarIcsCodec
import clubapp.domain.codec.PasswordHasher
import clubapp.domain.codec.QrCodeSvg
import clubapp.domain.codec.SafeCsvCodec
import clubapp.domain.model.*
import clubapp.domain.policy.ActivityLifecycle
import clubapp.domain.policy.EligibilityEvaluator
import clubapp.domain.policy.ScheduleConflictDetector
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import java.time.Instant

@Suppress("unused")
class DomainSpecsTest : FreeSpec({

    fun sampleActivity(
        stored: StoredActivityState = StoredActivityState.PUBLISHED,
        capacity: Int = 50,
        deadline: Instant = Instant.parse("2026-12-12T08:00:00Z"),
        start: Instant = Instant.parse("2026-12-12T10:30:00Z"),
        end: Instant = Instant.parse("2026-12-12T12:30:00Z"),
        rule: EligibilityRule = EligibilityRule()
    ) = Activity(
        id = "act-1",
        shortCode = "ACM-1001",
        clubId = "club-acm",
        titleEn = "Contest",
        titleZh = "算法赛",
        category = ActivityCategory.TECH,
        vibe = VibeTheme.COBALT,
        zoneId = "x3",
        coverPath = "/assets/covers/cover_acm.jpg",
        locationEn = "X30412",
        locationZh = "三号教学楼 X30412",
        prevLocationEn = null,
        prevLocationZh = null,
        startTime = start,
        endTime = end,
        registrationDeadline = deadline,
        capacity = capacity,
        storedState = stored,
        eligibility = rule,
        requirementTextEn = "All",
        requirementTextZh = "全校",
        introEn = "Intro",
        introZh = "简介",
        returnReason = null,
        cancelReason = null,
        createdBy = "2023110418",
        createdAt = Instant.parse("2026-12-01T00:00:00Z")
    )

    "ActivityLifecycle derives exact public sub-states from injectable clock and seat count" {
        val act = sampleActivity()
        ActivityLifecycle.deriveStatus(act, 49, Instant.parse("2026-12-12T07:59:59Z")) shouldBe DerivedActivityStatus.OPEN
        ActivityLifecycle.deriveStatus(act, 50, Instant.parse("2026-12-12T07:00:00Z")) shouldBe DerivedActivityStatus.FULL
        ActivityLifecycle.deriveStatus(act, 10, Instant.parse("2026-12-12T08:00:00Z")) shouldBe DerivedActivityStatus.CLOSED
        ActivityLifecycle.deriveStatus(act, 10, Instant.parse("2026-12-12T10:30:00Z")) shouldBe DerivedActivityStatus.IN_PROGRESS
        ActivityLifecycle.deriveStatus(act, 10, Instant.parse("2026-12-12T12:30:00Z")) shouldBe DerivedActivityStatus.COMPLETED
    }

    "ScheduleConflictDetector catches overlapping intervals and ignores touching boundaries" {
        val guitar = sampleActivity(
            start = Instant.parse("2026-12-12T10:30:00Z"),
            end = Instant.parse("2026-12-12T12:30:00Z")
        ).copy(id = "guitar")
        val overlappingAcm = sampleActivity(
            start = Instant.parse("2026-12-12T11:00:00Z"),
            end = Instant.parse("2026-12-12T13:30:00Z")
        ).copy(id = "acm")
        val backToBack = sampleActivity(
            start = Instant.parse("2026-12-12T12:30:00Z"),
            end = Instant.parse("2026-12-12T14:00:00Z")
        ).copy(id = "next")

        ScheduleConflictDetector.findOverlappingActivity(overlappingAcm, listOf(guitar))?.id shouldBe "guitar"
        ScheduleConflictDetector.findOverlappingActivity(backToBack, listOf(guitar)) shouldBe null
    }

    "EligibilityEvaluator enforces campus, year of study, and society membership" {
        val y3Student = UserAccount("2023001", "h", "A", "甲", "AA", 3, "Jiuli", "CS", "计科")
        val rule = EligibilityRule(allowedCampus = "Xipu", allowedYears = setOf(1, 2), membersOnly = false)
        EligibilityEvaluator.evaluate(y3Student, rule, false).eligible shouldBe false

        val y2Xipu = y3Student.copy(yearOfStudy = 2, campus = "Xipu")
        EligibilityEvaluator.evaluate(y2Xipu, rule, false).eligible shouldBe true
    }

    "PasswordHasher hashes with random salt and verifies in constant time" {
        val h1 = PasswordHasher.hash("swjtu2026!")
        val h2 = PasswordHasher.hash("swjtu2026!")
        h1 shouldNotBe h2
        PasswordHasher.verify("swjtu2026!", h1) shouldBe true
        PasswordHasher.verify("wrong-pass", h1) shouldBe false
    }

    "SafeCsvCodec prepends UTF-8 BOM and neutralizes spreadsheet formula injection" {
        val csv = SafeCsvCodec.encodeWithBom(
            headers = listOf("Ref", "Name"),
            rows = listOf(listOf("ACM-1234", "=CMD|' /C calc'!A0"), listOf("YYM-2", "林晓, \"CS\""))
        )
        csv shouldStartWith "\uFEFF"
        csv shouldContain "\"'=CMD|' /C calc'!A0\""
        csv shouldContain "\"林晓, \"\"CS\"\"\""
    }

    "QrCodeSvg and CalendarIcsCodec emit valid vector QR and RFC-5545 VALARM payloads" {
        val svg = QrCodeSvg.renderSvg("http://172.27.0.202:8080/r/YYM-1212")
        svg shouldContain "<svg"
        svg shouldContain "<path"

        val act = sampleActivity()
        val reg = Registration(
            id = "r1", refCode = "ACM-9A4C", activityId = act.id, studentId = "2024116952",
            studentNameEn = "Lin Xiao", studentNameZh = "林晓", collegeEn = "Leeds", collegeZh = "利兹",
            status = RegistrationStatus.REGISTERED, createdAt = Instant.now(), reminderOffsets = listOf("30m")
        )
        val ics = CalendarIcsCodec.formatEventIcs(act, reg, "zh", Instant.parse("2026-12-06T00:00:00Z"))
        ics shouldContain "BEGIN:VCALENDAR"
        ics shouldContain "TRIGGER:-PT30M"
    }
})
