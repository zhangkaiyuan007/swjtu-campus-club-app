package clubapp.server

import clubapp.domain.codec.PasswordHasher
import clubapp.domain.model.*
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.plugins.cookies.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.time.Instant

@Suppress("unused")
class ApplicationAndConcurrencyTest : FreeSpec({

    fun extractCsrf(html: String): String {
        val doc = Jsoup.parse(html)
        val input = doc.selectFirst("input[name=_csrf]")
        input shouldNotBe null
        return input!!.attr("value")
    }

    "Safe 2-step QR flow: unauthenticated GET /r/{code} redirects through SSO and never mutates on GET" {
        testApplication {
            lateinit var ctx: AppContext
            application { ctx = testModule() }

            val client = createClient {
                followRedirects = false
                install(HttpCookies)
            }

            // 1. Unauthenticated scan of ACM-9041 redirects to /login with encoded returnTo
            val scanResp = client.get("/r/ACM-9041")
            scanResp.status shouldBe HttpStatusCode.Found
            scanResp.headers[HttpHeaders.Location] shouldBe "/login?returnTo=%2Fr%2FACM-9041"

            // 2. Open-redirect attempts are sanitized to root "/"
            sanitizeReturnPath("https://evil.example/phish") shouldBe "/"
            sanitizeReturnPath("//evil.example") shouldBe "/"

            // 3. Sign in as Year-2 SWJTU-Leeds student Lin Xiao (2024116952)
            val loginPost = client.submitForm(
                url = "/login",
                formParameters = parameters {
                    append("userId", "2024116952")
                    append("password", "swjtu123")
                    append("returnTo", "/r/ACM-9041")
                }
            )
            loginPost.status shouldBe HttpStatusCode.Found
            loginPost.headers[HttpHeaders.Location] shouldBe "/r/ACM-9041"

            // 4. Follow landing GET /r/ACM-9041 -> renders confirmation view WITHOUT registering yet
            val landing = client.get("/r/ACM-9041")
            landing.status shouldBe HttpStatusCode.OK
            val landingHtml = landing.bodyAsText()
            landingHtml shouldContain "ACM-9041"

            val activeBeforePost = ctx.txRunner.inTransaction {
                ctx.regRepo.findActiveForStudent("act-acm-contest", "2024116952")
            }
            activeBeforePost shouldBe null

            // 5. Missing CSRF token on POST is rejected with 403 Forbidden
            val csrfMissing = client.submitForm(
                url = "/r/ACM-9041/confirm",
                formParameters = parameters {}
            )
            csrfMissing.status shouldBe HttpStatusCode.Forbidden

            // 6. Valid CSRF confirmation issues pass and enables RFC-5545 .ics export
            val csrf = extractCsrf(landingHtml)
            val confirmResp = client.submitForm(
                url = "/r/ACM-9041/confirm",
                formParameters = parameters { append("_csrf", csrf) }
            )
            confirmResp.status shouldBe HttpStatusCode.Found
            confirmResp.headers[HttpHeaders.Location] shouldBe "/passes"

            val activeAfterPost = ctx.txRunner.inTransaction {
                ctx.regRepo.findActiveForStudent("act-acm-contest", "2024116952")
            }
            activeAfterPost shouldNotBe null
            activeAfterPost!!.status shouldBe RegistrationStatus.REGISTERED

            val icsResp = client.get("/passes/${activeAfterPost.id}/calendar.ics")
            icsResp.status shouldBe HttpStatusCode.OK
            val icsText = icsResp.bodyAsText()
            icsText shouldContain "BEGIN:VCALENDAR"
            icsText shouldContain "BEGIN:VALARM"
        }
    }

    "Concurrency stress test (NF-02) & FIFO waitlist auto-promotion (REG-03 / MGMT-02): 200 coroutines vs 50 seats" {
        testApplication {
            lateinit var ctx: AppContext
            application { ctx = testModule() }
            startApplication()

            val stressActId = "act-stress-50"
            val hash = PasswordHasher.hash("swjtu123")

            ctx.txRunner.inTransaction {
                ctx.activityRepo.insert(
                    Activity(
                        id = stressActId,
                        shortCode = "STR-0050",
                        clubId = "club-acm",
                        titleEn = "Concurrency Stress Contest",
                        titleZh = "高并发抢票压测专场",
                        category = ActivityCategory.TECH,
                        vibe = VibeTheme.COBALT,
                        zoneId = "x3",
                        coverPath = "/assets/covers/cover_acm.jpg",
                        locationEn = "Bldg 3 X30412",
                        locationZh = "三号教学楼 X30412",
                        prevLocationEn = null,
                        prevLocationZh = null,
                        startTime = Instant.parse("2026-12-20T11:00:00Z"),
                        endTime = Instant.parse("2026-12-20T13:00:00Z"),
                        registrationDeadline = Instant.parse("2026-12-20T08:00:00Z"),
                        capacity = 50,
                        storedState = StoredActivityState.PUBLISHED,
                        eligibility = EligibilityRule(),
                        requirementTextEn = "Open",
                        requirementTextZh = "全校开放",
                        introEn = "Stress test",
                        introZh = "并发压测",
                        returnReason = null,
                        cancelReason = null,
                        createdBy = "2023110418",
                        createdAt = Instant.parse("2026-12-06T00:00:00Z")
                    )
                )
                for (i in 1..200) {
                    val uid = "202588${String.format("%04d", i)}"
                    ctx.userRepo.insert(
                        UserAccount(
                            userId = uid,
                            passwordHash = hash,
                            nameEn = "Peer $i",
                            nameZh = "并发同学 $i",
                            initials = "P",
                            yearOfStudy = 1,
                            campus = "Xipu",
                            collegeEn = "SWJTU-Leeds",
                            collegeZh = "利兹学院"
                        )
                    )
                }
            }

            // Fire 200 parallel coroutines across Dispatchers.Default competing for 50 seats
            val outcomes = withContext(Dispatchers.Default) {
                (1..200).map { i ->
                    val uid = "202588${String.format("%04d", i)}"
                    async { ctx.registrationService.register(stressActId, uid) }
                }.awaitAll()
            }

            outcomes.count { it is RegistrationOutcome.Confirmed } shouldBe 50
            outcomes.count { it is RegistrationOutcome.Waitlisted } shouldBe 150

            val (confirmedCount, waitlistBefore) = ctx.txRunner.inTransaction {
                ctx.regRepo.countConfirmed(stressActId) to ctx.regRepo.findWaitlistOrdered(stressActId)
            }
            confirmedCount shouldBe 50
            waitlistBefore shouldHaveSize 150

            val firstTwoWaitlisted = waitlistBefore.take(2).map { it.studentId }

            // Officer (2023110418) expands capacity by +2 -> exact first 2 FIFO waitlisted students auto-promote
            val officerAuth = ctx.txRunner.inTransaction { ctx.userRepo.resolveRoleContext("2023110418")!! }
            val promoRes = ctx.activityService.increaseCapacity(officerAuth, stressActId, delta = 2)
            promoRes shouldBe MutationOutcome.Success(promotedCount = 2)

            ctx.txRunner.inTransaction {
                ctx.regRepo.countConfirmed(stressActId) shouldBe 52
                ctx.regRepo.findWaitlistOrdered(stressActId) shouldHaveSize 148
                for (promotedStudent in firstTwoWaitlisted) {
                    val reg = ctx.regRepo.findActiveForStudent(stressActId, promotedStudent)
                    reg shouldNotBe null
                    reg!!.status shouldBe RegistrationStatus.REGISTERED
                    val notis = ctx.notiRepo.findByRecipient(promotedStudent)
                    notis.any { it.type == "WAITLIST_PROMOTED" } shouldBe true
                }
            }
        }
    }

    "RBAC boundaries, Teacher Review approval workflow, 108 SWJTU societies, and zero-CDN / zero-emoji UI hygiene" {
        testApplication {
            application { testModule() }

            val studentClient = createClient {
                followRedirects = false
                install(HttpCookies)
            }
            studentClient.submitForm(
                url = "/login",
                formParameters = parameters {
                    append("userId", "2024116952")
                    append("password", "swjtu123")
                    append("returnTo", "/")
                }
            )

            // Student cannot access /manage or /review
            studentClient.get("/manage").status shouldBe HttpStatusCode.Forbidden
            studentClient.get("/review").status shouldBe HttpStatusCode.Forbidden

            val homeResp = studentClient.get("/")
            homeResp.status shouldBe HttpStatusCode.OK
            val homeHtml = homeResp.bodyAsText()
            val studentCsrf = extractCsrf(homeHtml)

            // Student POST to teacher approval endpoint is rejected with 403
            val unauthApprove = studentClient.submitForm(
                url = "/review/act-pending-math/approve",
                formParameters = parameters { append("_csrf", studentCsrf) }
            )
            unauthApprove.status shouldBe HttpStatusCode.Forbidden

            // Directory displays all 108 seeded SWJTU clubs (Spec S01 100+ scale)
            val clubsHtml = studentClient.get("/clubs").bodyAsText()
            val clubsDoc = Jsoup.parse(clubsHtml)
            clubsDoc.select(".club-card").size shouldBeGreaterThanOrEqual 108

            // Zero external CDN links and zero unicode emojis in rendered pages (Spec S15 & Design System)
            for (html in listOf(homeHtml, clubsHtml, studentClient.get("/passes").bodyAsText())) {
                val doc = Jsoup.parse(html)
                doc.select("script[src], link[href], img[src]").forEach { el ->
                    val ref = el.attr("src").ifEmpty { el.attr("href") }
                    ref shouldNotContain "http://"
                    ref shouldNotContain "https://"
                }
                val hasEmoji = html.codePoints().anyMatch { cp ->
                    cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
                }
                hasEmoji shouldBe false
            }

            // Assigned Teacher (T-00891) approves pending Math Modeling activity (MCM-5520)
            val teacherClient = createClient {
                followRedirects = false
                install(HttpCookies)
            }
            teacherClient.submitForm(
                url = "/login",
                formParameters = parameters {
                    append("userId", "T-00891")
                    append("password", "swjtu123")
                    append("returnTo", "/review")
                }
            )
            val reviewHtml = teacherClient.get("/review").bodyAsText()
            reviewHtml shouldContain "新秀杯"
            val teacherCsrf = extractCsrf(reviewHtml)

            val approveResp = teacherClient.submitForm(
                url = "/review/act-pending-math/approve",
                formParameters = parameters { append("_csrf", teacherCsrf) }
            )
            approveResp.status shouldBe HttpStatusCode.Found

            // Now student sees approved activity in discover stream and vector QR SVG resolves
            studentClient.get("/").bodyAsText() shouldContain "新秀杯"
            val qrResp = studentClient.get("/qr/MCM-5520.svg")
            qrResp.status shouldBe HttpStatusCode.OK
            qrResp.bodyAsText() shouldContain "<svg"
        }
    }

    "Organizer Studio (/manage), Poster (/poster), Notifications, Locale toggle, and UTF-8 BOM CSV export render cleanly" {
        testApplication {
            application { testModule() }

            val officerClient = createClient {
                followRedirects = false
                install(HttpCookies)
            }
            officerClient.submitForm(
                url = "/login",
                formParameters = parameters {
                    append("userId", "2023110418")
                    append("password", "swjtu123")
                    append("returnTo", "/manage")
                }
            )

            val manageResp = officerClient.get("/manage?roster=act-guitar-night")
            manageResp.status shouldBe HttpStatusCode.OK
            val manageHtml = manageResp.bodyAsText()
            manageHtml shouldContain "犀湖暮色不插电音乐会"
            manageHtml shouldContain "YYM-9A4C"

            val posterResp = officerClient.get("/activities/act-guitar-night/poster")
            posterResp.status shouldBe HttpStatusCode.OK
            posterResp.bodyAsText() shouldContain "/qr/YYM-1212.svg"

            val notiResp = officerClient.get("/notifications")
            notiResp.status shouldBe HttpStatusCode.OK

            val csvResp = officerClient.get("/manage/activities/act-guitar-night/roster.csv")
            csvResp.status shouldBe HttpStatusCode.OK
            val csvText = csvResp.bodyAsText()
            csvText shouldContain "\"RefCode\",\"StudentID\",\"Name\""
            csvText shouldContain "2024116952"

            // Switch language zh -> en and verify English copy renders
            officerClient.submitForm(
                url = "/locale",
                formParameters = parameters { append("returnTo", "/") }
            ).status shouldBe HttpStatusCode.Found
            officerClient.get("/").bodyAsText() shouldContain "Societies"

            // 404 custom error page and standalone Mobile PWA manifest render cleanly
            officerClient.get("/activities/non-existent-id").status shouldBe HttpStatusCode.NotFound
            val manifestResp = officerClient.get("/manifest.webmanifest")
            manifestResp.status shouldBe HttpStatusCode.OK
            manifestResp.bodyAsText() shouldContain "\"standalone\""
            officerClient.get("/sw.js").status shouldBe HttpStatusCode.OK
        }
    }
})
