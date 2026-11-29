# NightLegion 2.0 — audit, architecture and roadmap

Status as of 2026-11-29 (phase 2 complete). Branch `dev/plugin-2.0` in each repository.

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

## 4. Phase 2

### Relay (`runelite_companion/plugin_platform.py`)
| Feature | Endpoint / table |
|---|---|
| Batch upload, ≤ 10 events, each identified, scored and deduplicated as if sent alone | `POST /reval-webhook/batch` |
| Verification statuses: `client_reported`, `corroborated` (Wise Old Man, read-only; not proof of the event), `confirmed` (staff), `flagged`, `pending_review` (held, phase 3), `voided` (staff) | `reval_event_verification` |
| Rejected events kept 30 days / 5 000 rows for review (identity mismatch, invalid events) | `reval_rejected_events` |
| Public clan activity feed with cursor, 5 s cache, per-member opt-out; deaths never shown | `GET /public/activity`, `member_privacy` |
| Weekly points standings (ISO week, UTC) | `GET /public/weekly-leaderboard` |
| Member endpoints for the panel | `GET /plugin/activity`, `/plugin/weekly`, `/plugin/characters`, `POST /plugin/characters/unlink`, `GET/POST /plugin/privacy` |
| Rank progress notification when plugin activity crosses a threshold | `category: promotion` |
| Weekly digest, once per member per ISO week, idempotent across restarts | `weekly_digest_*`, `category: digest` |
| Staff API (server-to-server, `NIGHTLEGION_ADMIN_API_KEY` ≥ 32 chars, constant-time compare, 404 when unset) | `/admin-api/plugin/{overview,clients,events,events/moderate,rejected/review,points/adjust,characters,characters/unlink,audit,health-history,bingo-evidence,digest/run}` |
| Void reverses the event's ledger awards (keyed `moderation-void:<ledger id>`, so never twice) and its bingo contributions | `plugin_admin_audit` |
| Worker upkeep every 10 min: WOM corroboration (≤ 15 lookups), hourly health sample incl. relay probe, digest | `PluginPlatformWorker` |

### Plugin
- Outbox drains backlogs through the batch endpoint; per-event results decide
  keep / drop / retry; 401 pauses everything; an older relay (404/405) falls
  back to single sends immediately and is re-probed every 6 h.
- **Activity tab**: this week's points and clan position, last week, total,
  points to the next rank, weekly top 10, own recent activity with the
  verification label and points, linked characters (unlink any but the one
  logged in), *Show my activity on the website*.
- Weekly digest notification category with its own toggle.
- Sidebar coverage of the brief: profile and rank, points and rank progress
  (Profile, Ranks), events and bingo (Events), recent activity, weekly
  leaderboard and characters (Activity), announcements and notifications (chat,
  per category), connection and link status (status strip), quick links.

### Website
- `/activity` live feed (15 s polling with backoff, pause, visible-tab only) and
  weekly standings; weekly standings on `/leaderboard`; recent activity on
  member profiles; *Activity* in the main navigation.
- Admin → *RuneLite plugin*: overview (adoption, versions, delivery, relay
  probe, 7-day hourly history), users, moderation (staff: confirm / flag /
  unflag / review; owners: void, points correction), characters (owner
  unlink), bingo evidence by plugin event, relay audit log. Every action is
  also written to `nl_audit_log`.

## 5. Verification performed

| Check | Result |
|---|---|
| Plugin `./gradlew build` | 188 run, 0 failed, 2 skipped without a relay |
| Plugin ↔ real relay fixture (`RelayEndToEndTest`, 2 tests) | both pass: drop → retry → stored → replay duplicate → health feed; 3-event backlog → one batch → whole-batch replay all duplicates |
| Published plugin `a0b0d06` ↔ new relay (`OriginalClientBackendIntegrationTest`) | passes: backward compatible |
| Upstream-parity gate + mutation suite | pass, 36/36 |
| Relay `pytest tests` | 264 passed, 649 subtests (241 after phase 1, 228 before 2.0) |
| Website lint, typecheck, `npm test`, `next build` | clean; 407 passed, 0 failed, 9 skipped (DB integration) |

Hardening covered by tests: relay outage and cold start (503 / timeout → retry
with backoff), dropped connections, RuneLite restart (outbox reload), character
switching (account-scoped queue, per-event identity in batches), renames,
expired / revoked tokens (401 pause, batch 401), duplicates (byte-identical,
altered-with-same-id, concurrent identical uploads, batch replays), corrupt and
torn queue files, database failure after awards (retry completes without
re-awarding), unavailable rank DB (retryable 503), manipulated payloads (bad
types, CHAT, seasonal worlds, oversized fields), old plugin ↔ new relay and new
plugin ↔ old relay.

Not verified here: an in-game login session, the Discord admin pages in a
browser, the Render and Vercel deployments. See `docs/TESTING.md` §4 for the
checklist that needs a Jagex login or Discord admin.

## 5a. Phase 3 (release hardening)

| Area | Change |
|---|---|
| Anti-farming | High-risk LOOT/PET claims (≥ 100 points: new pets, ≥ 100M drops) and implausible or burst submissions are held (`pending_review`): no points, bingo or rank alert until a staff owner approves. Large sync awards are flagged. |
| Reversible corrections | Void ↔ restore, approve, points correction ↔ revert, unlink ↔ restore (optional re-link block). All keyed and idempotent, audited in the relay and mirrored to the website audit log. Every award an event causes is attributed to it, so voids reverse first-pet and milestone awards too. |
| Labels | `verified` → `corroborated` (Wise Old Man), `staff_confirmed`, `held for review` in the Activity tab. |
| Privacy | Opt-out also hides weekly standings and bingo contributor names. |
| Monitoring | Relay latency/errors, worker, database, Discord, Wise Old Man, website, rejection/duplicate/failure rates, last sync, held backlog, version distribution; incidents and de-duplicated Discord alerts; website Monitoring tab with recovery steps. |
| Outbox | Disk budget (32 MB) and a 1.5 MB per-event cap (larger payloads get one direct attempt). |

Verification (2026-11-29): relay 276 passed + 649 subtests; plugin build 189
tests, 0 failed, 2 skipped; `RelayEndToEndTest` 2/2 and published `a0b0d06`
`OriginalClientBackendIntegrationTest` against the phase 3 relay; website lint,
typecheck, 410 tests pass, production build, and a browser pass of all 16 public
routes at 1440 px and 390 px (no console errors, no horizontal overflow).

## 6. Known limitations

- WOM corroboration only covers levels and boss kill counts and depends on the
  member's WOM profile being updated; other events stay *client-reported*
  unless staff confirm them. There is no independent source for drops or pets.
- The website feed polls every 15 s (Vercel functions cannot hold a
  long-lived stream cheaply); the relay and CDN cache 5 s.
- Weekly standings are net of holds, voids and restores, excluding maintenance,
  in UTC ISO weeks.
- Events scored before phase 3 have no award attribution; voiding them
  reverses awards keyed to the event only (not first-pet/milestone achievements).
- Held events need an owner; if no owner reviews them, those points stay pending
  (the Monitoring tab warns after 24 hours).
- Relay health history is sampled by the Discord worker; if the worker itself is
  down there are no samples for that hour (shown as a gap).
