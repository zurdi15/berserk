<p align="center">
  <img src="docs/assets/logo.svg" width="96" alt="Berserk logo" />
</p>

<!-- Elder Futhark: ᛒ(b) ᛖ(e) ᚱ(r) ᛋ(s) ᛖ(e) ᚱ(r) ᚲ(k) -->
<h1 align="center">ᛒᛖᚱᛋᛖᚱᚲ</h1>

<p align="center">
  Self-hosted workout tracker. Plan it, log it, watch the runes light up.
</p>

<p align="center">
  <a href="https://github.com/zurdi15/berserk/actions/workflows/ci.yml"><img src="https://github.com/zurdi15/berserk/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI" /></a>
  <a href="https://github.com/zurdi15/berserk/tags"><img src="https://img.shields.io/github/v/tag/zurdi15/berserk?sort=semver&amp;label=release&amp;color=orange" alt="Release" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/zurdi15/berserk" alt="License" /></a>
</p>

Berserk is a self-hosted, multi-user workout tracker: plan sessions on a calendar, log sets live with a rune for every muscle group, and watch personal records and long-term progress build up. It ships as a single non-root Docker image (FastAPI + SQLite + a Vue PWA), with an optional Android shell and Wear OS companion for native timers on your phone and wrist.

## Features

- **Planning calendar** — schedule sessions ahead of time and see them alongside what you actually trained.
- **Retroactive workouts** — log a past session straight from the calendar, or edit any past workout's sets, exercises, tags, feeling, note and even its date and time, with personal records dated correctly.
- **Per-muscle-group logging with runes** — every muscle group and routine carries its own glyph from a full Elder Futhark set, tagged live as you log a session.
- **Live PR detection** — top weight, volume and estimated 1RM records are flagged the moment you beat them, mid-set.
- **Progress analytics** — a lifetime stats tab (hours, volume, streaks and more), trend charts per exercise, a full PR history, muscle-group distribution and body-metric tracking.
- **Custom, accessible form pickers** — a filterable select, a time field and a mini-calendar date field replace every native input, all fully keyboard-operable.
- **Admin backup and restore** — export a consistent snapshot of the database as a zip with an integrity manifest, and restore it atomically with a safety fallback.
- **Multi-user read sharing** — grant another account read access to your training so a coach or training partner can follow along.
- **Single sign-on** — optional login through any OpenID Connect provider, next to or instead of passwords.
- **Invite-only signup** — no public registration; new accounts are created from single-use invite links issued by an admin.
- **PWA** — installable, works offline for the shell, no app store required.
- **Push alerts on iPhone** — no iOS app needed: install the PWA to the Home Screen (Share → Add to Home Screen), turn on *Alerts on this device* in Settings, and the rest/cardio end notification arrives through Web Push even with the app closed. The server generates its VAPID keys on first start (`vapid.pem` in the data dir); `BK_PUSH_ENABLED=false` turns it off.
- **Android shell & Galaxy Watch app** — an optional Android APK (system-rendered rest/cardio/workout timers, exact end-of-rest alarm) and a Wear OS companion that shows the running countdown on the watch face and buzzes your wrist at zero — no store, no account, just two APKs signed with the same key.
- **ES/EN** — full Spanish and English UI.
- **kg/lb** — per-user unit preference, converted consistently across logging, history and charts.

## Screenshots

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/mobile-today.png" alt="Today view: routine hero, social activity feed and weekly streak" width="240" /><br /><sub>Today</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-prestart.png" alt="Pre-workout view: routine hero with its blocks and exercise photos" width="240" /><br /><sub>Before the workout</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-workout.png" alt="Live workout player: block stepper, exercise photo and one-tap set logging" width="240" /><br /><sub>Live workout</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/mobile-calendar.png" alt="Calendar with rune-tagged training days, shared-user dots and the yearly heatmap" width="240" /><br /><sub>Calendar</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-progress.png" alt="Lifetime stats: workouts, hours, volume, PR count and longest streak" width="240" /><br /><sub>Progress</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-exercise.png" alt="Exercise detail: photo, records, trend chart with time ranges and full session history" width="240" /><br /><sub>Exercise</sub></td>
  </tr>
</table>

## Quick start

```yaml
services:
  berserk:
    image: ghcr.io/zurdi15/berserk:latest
    ports: ["8000:8000"]
    volumes: ["berserk-data:/data"]
    restart: unless-stopped
volumes:
  berserk-data:
```

```
docker compose up -d
```

Open `http://localhost:8000`. There's no public signup: **the first account you create becomes the admin**, and from then on every new user needs an invite link generated from the admin panel. The commented compose file is [examples/docker-compose.yml](examples/docker-compose.yml).

## Configuration

All settings are environment variables with the `BK_` prefix.

| Variable | Default | Description |
|---|---|---|
| `BK_DATA_DIR` | `/data` | Data directory: the SQLite database (`berserk.db`) and the generated `vapid.pem` |
| `BK_SESSION_TTL_DAYS` | `30` | Session lifetime; it renews itself while the app is in use |
| `BK_COOKIE_SECURE` | `false` | Mark the session cookie as `Secure` (enable behind HTTPS) |
| `BK_INVITE_TTL_HOURS` | `72` | How long the invite links issued by the admin stay valid |
| `BK_PUSH_ENABLED` | `true` | Web Push for rest/cardio end alerts (VAPID keys are generated on first start) |
| `BK_VAPID_SUBJECT` | `mailto:contact@zurdi.dev` | Contact the push services see in the VAPID JWT — set your own |
| `BK_OIDC_ISSUER` | — | OpenID Connect issuer URL. SSO turns on when this, the client id, the client secret and `BK_PUBLIC_URL` are all set |
| `BK_OIDC_CLIENT_ID` | — | Client id registered in the provider (confidential client, PKCE S256, redirect URI `<BK_PUBLIC_URL>/api/v1/auth/oidc/callback`) |
| `BK_OIDC_CLIENT_SECRET` | — | Client secret |
| `BK_PUBLIC_URL` | — | External URL of the app |
| `BK_OIDC_LOGOUT_URL` | — | Where signing out goes, to end the provider session too (Authelia: `https://<authelia>/logout?rd=<BK_PUBLIC_URL>`) |
| `BK_PASSWORD_LOGIN` | `true` | Set to `false` to leave SSO as the only way in (ignored without SSO) |
| `BK_SERVE_STATIC` | `true` | Serve the SPA (disable only in dev) |

### Data

Everything the app stores lives under `/data`: the SQLite database and the push keys. The container runs as a dedicated non-root user, and `/data` must be writable by it. A named volume, like `berserk-data` above, gets the right ownership automatically. If you use a bind mount instead (e.g. `./data:/data`), `chown` the host directory to the container's uid first, or the app won't be able to write its database.

Backups are made from the admin panel: it exports a consistent snapshot of the database as a zip with an integrity manifest, and restores it atomically with a safety fallback.

### Reverse proxy & authentication

Berserk has its own login and is invite-only: no public registration, the first account is the admin, and every other account is created from a single-use invite link. With SSO (OpenID Connect) configured, a user signs in to the existing account whose username matches theirs in the provider; SSO never creates accounts. Set `BK_COOKIE_SECURE=true` when serving over HTTPS.

The container's entrypoint runs uvicorn with `--proxy-headers`, but by default it only trusts `X-Forwarded-*` headers from loopback. If you're putting berserk behind nginx, Traefik, Caddy, etc., set `FORWARDED_ALLOW_IPS` to the proxy's address (or `*` if it's trusted infrastructure) so redirects and client IPs resolve correctly:

```yaml
    environment:
      FORWARDED_ALLOW_IPS: "*"
```

## Android shell and Wear OS app

Every release ships two optional APKs next to the Docker image, built and signed by CI:

- `berserk-vX.Y.Z.apk` — the Android shell ([mobile/](mobile/)): a WebView against your server plus native extras the PWA can't do (system-chronometer notifications for rest, cardio and workout time, an exact end-of-rest alarm, and the Wear OS bridge). SSO sign-in opens in the phone's browser, so passkeys and your password manager work, and comes back to the app. Install it directly or through Obtainium; it tells you when a newer APK exists.
- `berserk-wear-vX.Y.Z.apk` — the Galaxy Watch / Wear OS app ([mobile/wear/](mobile/wear/)): the phone publishes each timer to the Wear OS Data Layer and the watch renders it as an ongoing activity on the watch face, with a full-screen countdown and a wrist vibration at zero. It needs the shell on the phone. The first install goes over ADB Wi-Fi; from then on it updates itself from the GitHub release, straight from the watch — see [mobile/wear/README.md](mobile/wear/README.md).

## Development

Requirements: [uv](https://docs.astral.sh/uv/) and Node 22+.

```bash
./dev.sh          # backend :8000 + frontend :5173, both with hot reload
./dev.sh --seed   # same, seeding realistic synthetic history on first run
```

```
backend/    FastAPI · SQLAlchemy 2 · Alembic · SQLite
frontend/   Vue 3 · Vite 7 · TypeScript · Pinia · Tailwind 4 · PWA
mobile/     Android shell (WebView + native timers) and the Wear OS companion
Dockerfile  multi-stage: frontend build → python runtime, single non-root image
```

Use the app at `http://localhost:5173`; the API and its docs live at `http://localhost:8000/api/docs`. Tests: `cd backend && uv run pytest` · `cd frontend && npm test`.

## Credits

- Muscle-map artwork (front/back muscular system and per-muscle overlays) from the [wger project](https://github.com/wger-project/wger), licensed [CC-BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/).
- Exercise image search powered by [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (public domain).

## License

MIT — see [LICENSE](LICENSE).
