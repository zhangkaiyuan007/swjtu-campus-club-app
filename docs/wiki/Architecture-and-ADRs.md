# Architecture and Architectural Decision Records

## 1. Hexagonal Multi-Module Boundary (ADR-01)

**Context**: Student projects frequently couple HTTP routing directly to SQL queries or CSV file parsing, making business policies slow to test and prone to authorization bypasses.

**Decision**: Partition the codebase into three JetBrains Amper modules (`domain`, `database`, `server`). `domain` defines pure Kotlin models, policies, and repository ports. `database` implements those ports with JetBrains Exposed `1.5.1` and H2 `2.5.252`, hiding the Exposed `Database` instance inside an opaque `CampusDbHandle`. `server` depends on `domain` and `database` without transitive access to Exposed classes.

**Consequence**: Compiler rules forbid Ktor route handlers from issuing ad-hoc SQL queries. Domain policies run in milliseconds without booting Netty or JDBC.

## 2. Five Stored States Plus Pure Derived Sub-States (ADR-02)

**Context**: Persisting time-dependent states such as `RegistrationClosed` or `InProgress` requires background polling jobs that can drift out of sync with capacity changes or deadline extensions.

**Decision**: Store only five canonical states (`DRAFT`, `PENDING_REVIEW`, `RETURNED`, `PUBLISHED`, `CANCELLED`). Compute `OPEN`, `FULL`, `CLOSED`, `IN_PROGRESS`, and `COMPLETED` purely on read via `ActivityLifecycle.deriveStatus(activity, confirmedCount, clock.instant())`.

**Consequence**: Extending a deadline or expanding capacity updates the visible activity status on the very next read with zero cron lag. Deterministic unit tests verify every boundary second using `Clock.fixed(...)`.

## 3. Striped Per-Activity Mutex Plus ACID Transactions (ADR-03)

**Context**: Popular SWJTU societies (such as ACM contests or Yangyin lakeside concerts) experience burst sign-ups right after poster publication. Naive check-then-insert logic allows overbooking beyond room capacity.

**Decision**: Coordinate `RegistrationService.register`, `cancelByStudent`, and `ActivityService.increaseCapacity` through `ActivityLockRegistry` (a per-activity `kotlinx.coroutines.sync.Mutex`) wrapping an H2 ACID transaction.

**Consequence**: Registrations for distinct activities proceed in parallel, while seat checks and FIFO waitlist promotions for the same activity execute strictly in sequence. `ApplicationAndConcurrencyTest` verifies zero overbooking under 200 concurrent coroutines competing for 50 seats.

## 4. Hybrid Relational Store With Crash-Safe CSV Snapshots (ADR-04)

**Context**: Spec S14 notes that plain `txt/csv` storage is acceptable, while multi-role queries and 200-way concurrency benefit from indexed relational storage.

**Decision**: Run H2 in embedded file mode (`data/campus_club.mv.db`) as the transactional source of truth and write UTF-8-BOM CSV snapshots (`data/csv_snapshots/activities.csv`, `registrations.csv`) via temporary files and `StandardCopyOption.ATOMIC_MOVE`.

**Consequence**: Assessors can inspect clean CSV tables directly on disk while the running application maintains full foreign-key integrity and ACID isolation.

## 5. Progressive Enhancement Plus Spatial 3D Campus Discovery (ADR-05)

**Context**: Spec S18 notes that students access the service primarily on mobile phones (often inside WeChat's built-in browser), while desktop browsers can render rich spatial context.

**Decision**: Build every mutation (`login`, `register`, `cancel`, `publish`, `approve`, `capacity`) on standard HTML forms protected by CSRF tokens so 100% of journeys work without JavaScript. Layer an interactive 60fps Three.js 3D Xipu Campus Radar (`campus3d.js`) over the official 2023 SWJTU campus master plan as a progressive enhancement synced with URL `?zone=` filters.
