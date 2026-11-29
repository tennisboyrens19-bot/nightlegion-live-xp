# NightLegion 2.0 — audit, architecture and roadmap

Status as of 2026-11-29. Branch `dev/plugin-2.0` in each repository.

## 1. System map (verified)

| Component | Repository / branch | Production | Role |
|---|---|---|---|
| RuneLite plugin | `nightlegion-live-xp` `main` @ `a0b0d06` | Plugin Hub PR #17762 (`plugins/nightlegion`) | Collects game events, side panel |
| Relay + Discord worker | `NightLegionBot` `main` @ `04b741b` | Render, `nightlegion-livexp.onrender.com` | Auth (`/runelite_link` token), scoring, ranks, bingo, SQLite |
| Website | `NightLegion-Web` `main` @ `1321d45` (+ `dev/platform-overhaul` @ `5745837`, unmerged) | Vercel `nightlegion-web.vercel.app` | Public pages, admin, Supabase |

Data flow: plugin → `POST /reval-webhook` and `/plugin/*` on the relay (token +
account-hash + RSN headers) → bounded request/reply exchange → Discord worker →
ranks DB. The website only reads aggregate `/public/*` projections from the
relay; it never sees link tokens.

## 2. Audit findings

What already worked well and was kept unchanged:

- **Identity.** The link token resolves to a Discord member on every call; an
  account hash is bound to one member on first use and any mismatch is a 403.
  Display names are never trusted alone (§8 of the brief is already met).
- **Server idempotency.** Every event is keyed on a SHA-256 of its canonical
  payload; awards carry durable source keys, so partial failures retry safely.
- **Session recovery.** Session summaries are persisted with atomic writes and
  replayed after crashes.
- **Coverage.** Loot, pets, collection log, combat achievements, levels, XP,
  quests, clues, diaries, boss KC, raids/PB, deaths and leagues are all
  detected (20 notifiers). The panel already has profile, rank progress,
  achievements, events/bingo, leaderboard, competitions, diaries and admin.
- **Compliance.** No input automation, no overlays beyond informational ones,
  file access only through RuneLite's `Filepath` API, Plugin Hub IP warning set.

Defects and gaps found:

| # | Finding | Impact | Status |
|---|---|---|---|
| A1 | Activity events were fire-and-forget: one attempt, no ID, no persistence | Any network blip or Render cold start silently lost drops, pets, clog slots, CAs… and their points / bingo credit | **Fixed** — durable outbox |
| A2 | No client idempotency ID; server dedupe only on exact payload | An altered retry could earn again | **Fixed** — `eventId` guard |
| A3 | No connection status, last-sync time or queue visibility in the panel | Members could not tell whether tracking worked | **Fixed** — status strip |
| A4 | Notifications all-or-nothing; a burst flooded chat | Spam | **Fixed** — categories + burst cap |
| A5 | No warning when the token stops working | Silent loss until noticed | **Fixed** — one-shot sync warnings |
| A6 | No plugin adoption / version / delivery visibility for admins | No way to see who runs which build or rejection rates | **Fixed** — `/public/plugin-health` + admin card |
| A7 | No website links into the member's own pages from the panel | Friction | **Fixed** — quick links |
| A8 | Notifications had no category | Client had to guess | **Fixed** — server sets `metadata.category` |
| A9 | Refused session summaries re-sent at every launch and login (139 files / 11 characters on the dev machine, 33 × 403 per launch) | Wasted requests against a cold backend for up to 14 days | **Fixed** — marked on 403, retried only on their own character's login |
| A10 | Session summaries recorded before an RSN change were refused | Lost session history after renames | **Fixed** — relay accepts own-account renamed replays |

## 3. What 2.0 adds

### Plugin
- `delivery/DeliveryOutbox` — persist-first delivery for `LOOT, PET, COLLECTION,
  COMBAT_ACHIEVEMENT, LEVEL, QUEST, CLUE, DIARY, KILL_COUNT, DEATH`.
  Exponential backoff (5 s → 10 min, ±20 % jitter), `Retry-After`, 401 circuit
  breaker until the token changes, permanent-4xx drop, 500 entries / 7 days /
  60 attempts bound, account-scoped (only sent while that character is logged
  in and clan-verified), byte-identical replays. One private executor thread;
  the client thread only serialises the payload.
- `delivery/SyncHealth` + `ui/components/ConnectionStatusBar` — state, last
  successful sync, queued count, links (profile, events, ranks, hiscores).
- `util/NotificationCategory` + config section *Notification categories*.
- `delivery/SyncProblemNotifier` — auth problems at once; outages only after
  events have waited 10 min; each once until a successful sync.

### Relay (`NightLegionBot`)
- `reval_client_event_ids` table: one `eventId` earns once per member.
- `plugin_telemetry`: per-character version + last-seen (throttled to one write
  a minute), daily accepted/duplicate/rejected counts.
- `GET /public/plugin-health`: aggregates only.

### Website (`NightLegion-Web`, stacked on `dev/platform-overhaul`)
- Admin → System health → *RuneLite plugin* card.

## 4. Verification performed

| Check | Result |
|---|---|
| Plugin unit + integration tests (`./gradlew build`) | 178 run, 0 failed, 1 skipped without a relay (147 before 2.0) |
| Relay tests (`pytest tests`) | 241 passed, 649 subtests (228 before) |
| Plugin ↔ real relay end-to-end (`RelayEndToEndTest`) | passed: drop → retry → stored → lost-response replay = duplicate, 0 awards → health feed with no identities |
| Upstream-parity gate (`tools/reval_source.py`) + its mutation suite | passes; 36/36 mutation tests, including tamper tests for 2.0 files. 2.0 files are pinned by reviewed hash in `tools/nightlegion_2_0.py` (re-pin with `--pin` after a reviewed change) |
| Website `lint`, `typecheck`, `npm test`, `next build` | clean; 396 passed, 0 failed, 9 skipped (DB integration) |
| RuneLite dev client (production relay) | started clean twice; found and fixed the session 403 replay storm (A9), see `docs/TESTING.md` §3 |

Not verified here: an in-game login session (needs a member's Jagex account),
the Render deploy, the Vercel deploy, and the admin card's visual rendering.

## 5. Roadmap (remaining, in priority order)

These are scoped, not done. Each needs either a production deploy, a member
account in game, or a product decision.

1. **Deploy** relay `dev/plugin-2.0` to Render, then website, then submit the
   plugin (order matters: the plugin's `eventId` is harmless to the old relay,
   but the admin card wants the new relay feed).
2. **Server-side verification labels.** Tag stored events as *client-reported*
   vs *verified* (e.g. hiscores-confirmed levels/KC via WOM or the OSRS
   hiscores, collection-log totals via TempleOSRS) and show the label on the
   website activity feed and bingo review.
3. **Live activity feed** on the website from `reval_client_events` (public
   projection: RSN, type, item, time — opt-out per member).
4. **Bingo evidence**: attach the outbox `eventId` to bingo submissions so
   admins can trace a tile to the exact client event; show pending/rejected
   reasons in the panel's tile view.
5. **Batch endpoint** (`POST /reval-webhook/batch`, ≤ 20 events) to drain long
   backlogs in one request; the outbox already orders and bounds them.
6. **Multiple linked characters view** in the panel (server already binds many
   hashes per member).
7. **Admin moderation actions** for rejected events and manual corrections,
   audited through the existing `nl_audit_log`.
8. **Weekly digest** (points this week/month, rank ETA) — the data exists in the
   ledger; needs an endpoint and a panel card.
