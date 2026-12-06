package clubapp.server

import clubapp.database.CampusDatabase
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.pebble.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.sessions.*
import io.ktor.util.*
import io.pebbletemplates.pebble.loader.ClasspathLoader
import kotlinx.coroutines.*
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Clock

object AppSessionSerializer : SessionSerializer<AppSession> {
    private fun enc(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8)
    private fun dec(s: String): String = URLDecoder.decode(s, StandardCharsets.UTF_8)

    override fun serialize(session: AppSession): String =
        listOf(session.userId, session.lang, session.csrfToken, session.flash).joinToString("&") { enc(it) }

    override fun deserialize(text: String): AppSession {
        val p = text.split("&")
        return AppSession(
            userId = p.getOrNull(0)?.let(::dec).orEmpty(),
            lang = p.getOrNull(1)?.let(::dec)?.takeIf { it == "en" || it == "zh" } ?: "zh",
            csrfToken = p.getOrNull(2)?.let(::dec)?.takeIf { it.isNotBlank() } ?: AppSession.newCsrfToken(),
            flash = p.getOrNull(3)?.let(::dec).orEmpty()
        )
    }
}

fun Application.module() {
    val port = environment.config.propertyOrNull("ktor.deployment.port")?.getString()?.toIntOrNull() ?: 8080
    val db = CampusDatabase.connectFile()
    val ctx = AppContext(
        db = db,
        publicBaseUrl = AppContext.detectDefaultBaseUrl(port)
    )
    installAppPipeline(ctx, startBackgroundWorker = true)
    log.info("SWJTU Club Pulse live -> http://localhost:$port  (LAN QR Base: ${ctx.publicBaseUrl})")
}

fun Application.testModule(
    clock: Clock = Clock.fixed(java.time.Instant.parse("2026-12-06T11:20:00Z"), clubapp.domain.model.CAMPUS_ZONE),
    devMode: Boolean = true
): AppContext {
    val db = CampusDatabase.connectInMemoryTest()
    val ctx = AppContext(
        db = db,
        clock = clock,
        publicBaseUrl = "http://localhost:8080",
        devMode = devMode,
        snapshotDir = null
    )
    installAppPipeline(ctx, startBackgroundWorker = false)
    return ctx
}

private fun Application.installAppPipeline(ctx: AppContext, startBackgroundWorker: Boolean) {
    val secretSignKey = hex(
        (System.getenv("SESSION_SECRET") ?: "6819b57a326945c1968f45236589a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2")
            .take(64).padEnd(64, '0')
    )

    install(Pebble) {
        loader(ClasspathLoader().apply {
            prefix = "templates"
        })
    }

    install(Sessions) {
        cookie<AppSession>("swjtu_club_session") {
            serializer = AppSessionSerializer
            cookie.path = "/"
            cookie.httpOnly = true
            cookie.extensions["SameSite"] = "Lax"
            transform(SessionTransportTransformerMessageAuthentication(secretSignKey))
        }
    }

    install(StatusPages) {
        status(HttpStatusCode.NotFound) { call, status ->
            call.respondPage(ctx, "error.peb", "", mapOf("code" to 404, "msg" to "404 Not Found"), status)
        }
        status(HttpStatusCode.Forbidden) { call, status ->
            call.respondPage(ctx, "error.peb", "", mapOf("code" to 403, "msg" to "403 Forbidden"), status)
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled server error", cause)
            call.respondPage(
                ctx,
                "error.peb",
                "",
                mapOf("code" to 500, "msg" to "500 Internal Error"),
                HttpStatusCode.InternalServerError
            )
        }
    }

    configureRoutes(ctx)

    if (startBackgroundWorker) {
        val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val job = workerScope.launch {
            while (isActive) {
                runCatching { ctx.reminderDispatcher.dispatchDueReminders() }
                delay(30_000L)
            }
        }
        monitor.subscribe(ApplicationStopped) {
            job.cancel()
            workerScope.cancel()
        }
    }
}

fun main(args: Array<String>) {
    io.ktor.server.netty.EngineMain.main(args)
}
