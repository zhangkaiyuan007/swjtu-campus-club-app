# Four-Member Vertical Slice Delivery Plan

To satisfy Spec S16 (each group member develops, tests, and demonstrates an independent end-to-end feature), delivery is organized into a shared foundation (`I0`) followed by four parallel vertical slices (`I1-A` through `I1-D`) and joint operations (`I2`, `I3`).

| Slice | Owner | Primary Backlog IDs | Routes Owned | Automated Verification |
| :--- | :--- | :--- | :--- | :--- |
| **Slice A: Publishing & Teacher Review** | Member A | `AUTH-01`, `ACT-01`, `ACT-02`, `REV-01`, `REV-02` | `/login`, `/manage/activities`, `/review`, `/review/{id}/approve`, `/review/{id}/return` | Lifecycle state tests, RBAC `403` guard tests, teacher approval publishing flow |
| **Slice B: QR Engine, Registration & Waitlist** | Member B | `AUTH-02`, `REG-01`, `REG-02`, `REG-03`, `REG-04`, `NF-02` | `/qr/{shortCode}.svg`, `/r/{shortCode}`, `/r/{shortCode}/confirm`, `/activities/{id}/poster` | ISO-18004 QR SVG unit test, 2-step GET/POST safety test, 200-coroutine stress test, FIFO auto-promotion test |
| **Slice C: Discovery, 108 Societies & 3D Campus Map** | Member C | `CLUB-01`, `CLUB-02`, `CLUB-03`, `DISC-01`, `DISC-02`, `DISC-03` | `/`, `/activities/{id}`, `/clubs`, `/clubs/news`, `campus3d.js` | 108-club directory scale test, bilingual search/filter checks, zero-CDN/zero-emoji Jsoup assertions |
| **Slice D: Pass Wallet, Live Ops, Reminders & Calendar** | Member D | `MY-01`, `MY-02`, `MY-03`, `MGMT-01..04`, `NOTI-01` | `/passes`, `/passes/{regId}/calendar.ics`, `/manage/activities/{id}/*`, `/notifications` | RFC-5545 `.ics` `VALARM` test, formula-safe UTF-8-BOM CSV test, idempotent reminder dispatcher test |

## Definition of Done Charter

Every backlog item merged to `main` satisfies nine engineering standards consolidated from our v1.0 quality checklist:

1. Time logic reads an injected `java.time.Clock` (`Asia/Shanghai`) rather than `Instant.now()`.
2. Port, base URL, and `DEV_MODE` read environment variables with sensible local defaults.
3. Static images, fonts, and scripts reside locally under `server/resources/static/` and are recorded in `CREDITS.md`.
4. Domain code imports zero Ktor or Exposed packages.
5. Every state mutation validates both session role permissions and `_csrf` tokens.
6. Forms label every control and preserve WCAG 2.2 AA contrast without relying on color alone.
7. Core user flows succeed in Jsoup tests without client-side JavaScript execution.
8. `./kotlin test` passes cleanly on JDK 21 in GitHub Actions.
9. Relevant Wiki pages and backlog status cells stay synchronized with the implementation.
