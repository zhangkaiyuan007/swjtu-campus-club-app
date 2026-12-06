package clubapp.server

import clubapp.database.*
import clubapp.domain.port.*
import clubapp.domain.service.*
import java.net.NetworkInterface
import java.nio.file.Path
import java.time.Clock

class AppContext(
    val db: CampusDbHandle,
    val clock: Clock = Clock.system(clubapp.domain.model.CAMPUS_ZONE),
    val publicBaseUrl: String = detectDefaultBaseUrl(8080),
    val devMode: Boolean = System.getenv("DEV_MODE")?.lowercase() != "false",
    val snapshotDir: Path? = Path.of("data/csv_snapshots")
) {
    val txRunner: TransactionRunner = ExposedTransactionRunner(db)
    val locks = ActivityLockRegistry()

    val userRepo: UserRepository = ExposedUserRepository()
    val clubRepo: ClubRepository = ExposedClubRepository()
    private val exposedActRepo = ExposedActivityRepository()
    val activityRepo: ActivityRepository = exposedActRepo
    val regRepo: RegistrationRepository = ExposedRegistrationRepository(exposedActRepo)
    val newsRepo: NewsRepository = ExposedNewsRepository()
    val notiRepo: NotificationRepository = ExposedNotificationRepository()
    val auditRepo: AuditRepository = ExposedAuditRepository()

    val identityProvider: IdentityProvider = SimulatedCasIdentityProvider(userRepo, auditRepo, clock)

    val registrationService = RegistrationService(
        txRunner = txRunner,
        locks = locks,
        activityRepo = activityRepo,
        clubRepo = clubRepo,
        userRepo = userRepo,
        regRepo = regRepo,
        notiRepo = notiRepo,
        auditRepo = auditRepo,
        clock = clock
    )

    val activityService = ActivityService(
        txRunner = txRunner,
        locks = locks,
        activityRepo = activityRepo,
        clubRepo = clubRepo,
        regRepo = regRepo,
        notiRepo = notiRepo,
        auditRepo = auditRepo,
        registrationService = registrationService,
        clock = clock
    )

    val reminderDispatcher = ReminderDispatcher(
        txRunner = txRunner,
        regRepo = regRepo,
        notiRepo = notiRepo,
        clock = clock
    )

    companion object {
        fun detectDefaultBaseUrl(port: Int): String {
            val envUrl = System.getenv("PUBLIC_BASE_URL")?.trim()
            if (!envUrl.isNullOrEmpty()) return envUrl.trimEnd('/')
            val lanIp = runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .firstOrNull { it.name.startsWith("wl") || it.name.startsWith("en") || it.name.startsWith("eth") }
                    ?.inetAddresses?.toList()
                    ?.firstOrNull { addr ->
                        val ip = addr.hostAddress
                        !addr.isLoopbackAddress && ':' !in ip && !ip.startsWith("198.18.")
                    }?.hostAddress
            }.getOrNull() ?: "localhost"
            return "http://$lanIp:$port"
        }
    }
}
