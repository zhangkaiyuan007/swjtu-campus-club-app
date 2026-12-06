# SWJTU Campus Club Activity Release and Registration App

`swjtu.club` is a bilingual (`中文 / EN`), mobile-first web application and installable Progressive Web App built for the SWJTU-Leeds Joint School `COMP2850` Mini Project. It manages the complete student society activity lifecycle at Southwest Jiaotong University's Xipu Campus: draft authoring, assigned-teacher review, ISO-18004 QR code issuance, two-step atomic registration, FIFO waitlist auto-promotion, RFC-5545 calendar sync, and interactive 3D campus venue discovery.

## Desktop and Mobile Side-by-Side Showcase

<table>
  <tr>
    <th width="71%">Desktop Web &amp; 3D Xipu Campus Radar</th>
    <th width="29%">Mobile Standalone App (PWA)</th>
  </tr>
  <tr>
    <td align="center" valign="middle">
      <a href="docs/swjtu-club-demo.mp4">
        <img src="docs/media/demo-desktop.gif" alt="Desktop functional walkthrough" width="100%" />
      </a>
    </td>
    <td align="center" valign="middle">
      <a href="docs/swjtu-club-mobile.mp4">
        <img src="docs/media/demo-mobile.gif" alt="Mobile standalone app walkthrough" width="100%" />
      </a>
    </td>
  </tr>
  <tr>
    <td align="center">
      <a href="docs/swjtu-club-demo.mp4">Open 1080p Desktop Video (MP4)</a> · <a href="docs/swjtu-club-dual-demo.mp4">Open Combined Dual-Screen Video (MP4)</a>
    </td>
    <td align="center">
      <a href="docs/swjtu-club-mobile.mp4">Open HD Mobile Video (MP4)</a>
    </td>
  </tr>
</table>

<table>
  <tr>
    <th width="71%">Organizer Live Ops &amp; FIFO Waitlist Auto-Promotion</th>
    <th width="29%">QR Confirmation &amp; Perforated Pass Wallet</th>
  </tr>
  <tr>
    <td align="center" valign="top">
      <img src="docs/media/screen-desktop-manage.png" alt="Organizer studio capacity expansion promoting waitlisted student" width="100%" />
    </td>
    <td align="center" valign="top">
      <img src="docs/media/screen-mobile-detail.png" alt="Mobile QR confirmation sheet with schedule conflict detection" width="48%" />
      <img src="docs/media/screen-mobile-pass.png" alt="Mobile perforated QR pass wallet and calendar sync" width="48%" />
    </td>
  </tr>
</table>

## Quick Start

The build uses JetBrains Amper (`0.12.2`) via the checked-in `./kotlin` wrapper and requires **JDK 21**.

```bash
export JAVA_HOME="$HOME/.local/opt/jdk-21"

# Run unit, RBAC, progressive-enhancement, and 200-coroutine concurrency tests
./kotlin test

# Start the Ktor server on http://localhost:8080
./run
```

## Demo Accounts (Simulated SWJTU Unified Identity SSO)

All pre-seeded directory accounts share the demo password `swjtu123`. When `DEV_MODE` is enabled (the default), the top navigation bar also exposes one-click persona pills and a dataset reset action.

| University ID | Name | Role Context | Key Verification Path |
| :--- | :--- | :--- | :--- |
| `2024116952` | Lin Xiao (`林晓`) | Year 2 Student, SWJTU-Leeds | Browse `/`, filter 3D map, scan `/r/ACM-9041`, export `.ics` in `/passes` |
| `2023110418` | Chen Yu (`陈宇`) | Officer of 5 SWJTU Societies | Create drafts, expand capacity (`+2`), update venues, export CSV in `/manage` |
| `T-00891` | Dr. Wang Mei (`王梅`) | Assigned Club Advisor | Approve or return `MCM-5520` in `/review` |
| `2022110901` | Zhou Ran (`周然`) | Year 3 Student, Jiuli Campus | Verify campus/year eligibility guard on `ACM-9041` |

## Hexagonal Module Structure

Amper enforces strict compile-time module boundaries across three JVM modules:

1. `domain/` (`jvm/lib`): Pure Kotlin entities, `ActivityLifecycle` state derivation, `EligibilityEvaluator`, `ScheduleConflictDetector`, repository port interfaces, per-activity striped `Mutex` services, NIST PBKDF2 password hashing, pure-Kotlin ISO-18004 QR SVG encoder, RFC-5545 `.ics` builder, and formula-safe UTF-8-BOM CSV codec. Zero web or database framework dependencies.
2. `database/` (`jvm/lib`): JetBrains Exposed (`1.5.1`) + H2 (`2.5.252`) ACID repository implementations, 108-society SWJTU seed loader, and crash-safe `ATOMIC_MOVE` CSV snapshot exporter (`data/csv_snapshots/*.csv`). Exposed types are encapsulated behind `CampusDbHandle` so `server` cannot bypass repository ports.
3. `server/` (`jvm/app`): Ktor 3 Netty HTTP pipeline, HMAC-signed `HttpOnly` session cookies, per-session CSRF verification, bilingual Pebble templates (`server/resources/templates/`), self-hosted fonts (`Inter` + `Noto Sans SC`), and the Three.js WebGL 3D Xipu Campus Radar (`campus3d.js`).

## Mobile Standalone App (PWA) and Deployment

To match Spec S18 while using COMP2850's Ktor stack, the app ships as an installable Progressive Web App (`manifest.webmanifest`, `sw.js`, iOS standalone tags, and a responsive bottom tab bar on mobile viewports):

- **iOS Safari**: Open the URL, tap **Share**, and tap **Add to Home Screen**. Launching from the home-screen icon opens in full-screen standalone mode without Safari's address bar.
- **Android Chrome / Edge**: Tap **Install App** from the browser menu to pin `swjtu.club` to the app drawer.
- **WeChat Scan**: Scanning any poster QR code (`/qr/{shortCode}.svg`) opens the two-step registration sheet immediately inside WeChat without requiring an APK download.
- **Cloud / HTTPS Deployment**: A multi-stage `Dockerfile` and `render.yaml` are included at the repository root. When served behind HTTPS (Render, Railway, Zeabur, or `cloudflared tunnel --url http://localhost:8080`), QR codes automatically detect `X-Forwarded-Proto` and `X-Forwarded-Host` so every generated poster points to the public HTTPS URL.

## Environment Configuration

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `PORT` | `8080` | HTTP listen port |
| `PUBLIC_BASE_URL` | Auto-detected Wi-Fi LAN URL | Base URL encoded into `/qr/{shortCode}.svg` for phone scanning |
| `DEV_MODE` | `true` | Enables header persona switcher and `/dev/reset` (`404` when `false`) |
| `SESSION_SECRET` | Built-in dev hex key | 64-hex-char HMAC key signing `swjtu_club_session` cookies |

## Project Deliverables

- Dual-screen combined 1080p walkthrough video: `docs/swjtu-club-dual-demo.mp4`
- Desktop 1080p walkthrough video: `docs/swjtu-club-demo.mp4`
- Mobile HD walkthrough video: `docs/swjtu-club-mobile.mp4`
- Consolidated 36-item backlog workbook: `docs/Project-Backlog-Campus-Club-App-v2.xlsx`
- Architecture and ADR documentation: `docs/wiki/Architecture-and-ADRs.md`
- Four-member vertical slice plan: `docs/wiki/Team-4-Member-Slices.md`
- Local asset attribution ledger (Spec S15): `CREDITS.md`
