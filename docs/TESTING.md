# Testing NightLegion

Three layers, cheapest first. Run all three before a Plugin Hub update.

## 1. Plugin unit and integration tests

```bash
./gradlew build          # compiles, runs every test, builds the jar
```

Covers the outbox (offline, outage, restart, account switching, 401/403/429,
bounds, corrupt files), HTTP delivery over a real OkHttp stack, session
recovery, notification categories and burst cap, status bar rendering
(headless), and all pre-2.0 suites. `RelayEndToEndTest` is skipped unless §2 is
running.

## 2. Plugin against the real relay (end to end)

Boots the NightLegionBot relay, worker, ranks SQLite and scoring locally (no
Discord, fixture token only) and drives the plugin's outbox against it.

```bash
# terminal 1 — from a NightLegionBot checkout with its venv
python -m pip install -r requirements.txt pytest pytest-subtests
NIGHTLEGION_COMPANION_SECRET=x python tests/relay_fixture.py . endpoint.json stopfile
# (tests/relay_fixture.py is the cross-platform form of tests/native_java_harness.py)

# terminal 2 — from this repository
NIGHTLEGION_RELAY_URL=$(python -c "import json;print(json.load(open('endpoint.json'))['url'])") \
  ./gradlew test --tests com.revalclan.delivery.RelayEndToEndTest

touch stopfile           # stops the fixture
```

Asserts: a dropped request is kept and retried after backoff, the retry is
stored and scored, a replay of the same bytes is flagged `duplicate` with no
awards, and `/public/plugin-health` reports the outcomes without any account
hash or RSN.

## 3. RuneLite development client

```bash
./gradlew runClient      # RuneLite in developer mode with this plugin loaded
```

Uses your normal `~/.runelite` profile and plugin settings, including the
Personal Link Token, so it talks to the production relay. Checklist:

| Area | How to check |
|---|---|
| Fresh install | Remove `~/.runelite/plugin-data/nightlegion`, start, confirm `outbox/` and `sessions/` are recreated and the panel shows *Connecting* → *Connected* after login |
| Upgrade | Start with an existing `sessions/` folder from 2.20.1-nightlegion.2; files load and replay |
| Not linked | Clear the token: strip shows *Not linked*; one chat hint; no requests in the log |
| Bad token | Paste a wrong token: *Link expired*, one chat hint, outbox paused; paste the right token: queued events send |
| Outage | Disconnect the network, get a drop/level/clue, reconnect: strip shows *Reconnecting · N queued*, then *Connected* and 0 queued |
| Restart recovery | With events queued, close RuneLite, restart, log in: they send |
| Account switching | Queue on character A, log in as B: nothing of A's sends; back on A: it does |
| Name change | Session files recorded under an old RSN replay on login without 403 (requires the 2.0 relay) |
| Notifications | Toggle each *Notification categories* switch; muted categories never appear |
| Sidebar | Resize the client; open each tab; quick links open the right website pages |
| Performance | Developer tools → FPS; the outbox does no work on ticks with nothing due |

Logs: `~/.runelite/logs/client.log`, filter `com.revalclan`.

### Recorded smoke run (2026-11-29, Windows 11, Java 11, RuneLite 1.13.8)

- Plugin started, outbox initialised, panel and status strip built: no errors
  from `com.revalclan`.
- Found and fixed a pre-existing defect: 139 persisted session summaries across
  11 characters were re-sent at every launch and refused (403) by the relay.
  With the fix, launch 1 sent 34 and marked the 33 refusals; launch 2 sent 1
  and got 0 refusals.
- Production log from the same morning showed several `Read timed out`
  webhook failures, which the outbox now retries instead of losing.
- Not covered: an in-game login (needs a member's Jagex account).

### Recorded smoke run, phase 2 (2026-11-29 15:30 UTC, same machine)

- Dev client built from `dev/plugin-2.0` (2.20.1-nightlegion.4) started against
  the production relay: `NightLegion plugin started!`, panel with the new
  Activity tab and status strip built, no errors from `com.revalclan`.
- One persisted session summary from an earlier run was re-sent once and got a
  400 from the production relay; it is kept locally (pre-existing upstream
  behaviour for non-403 refusals, one request per launch).
- Not logged in, so no game events, Activity data or batch drain were exercised
  live; those paths are covered against the real relay fixture
  (`RelayEndToEndTest`) and by unit tests.

## 4. Checks that need Him (Jagex login or Discord admin)

Run after the relay is deployed (`dev/plugin-2.0` of NightLegionBot), using
`./gradlew runClient` on this branch.

**In game (Jagex login, a linked clan character)**
1. Log in. Status strip: *Connecting* → *Connected*; no chat warning.
2. Activity tab: *This week*, *Weekly top 10*, *Recent activity*, *Linked
   characters* load; your character shows *(logged in)* and no Unlink button.
3. Trigger a tracked event (level-up, clue, quest step, collection log slot):
   it appears in *Recent activity* after Refresh with *client-reported* and its
   points; it appears on `/activity` within ~20 s.
4. Untick *Show my activity on the website*: the event disappears from
   `/activity` on the next poll; tick it again.
5. Turn the network off, trigger two events, turn it on: strip shows
   *Reconnecting · 2 queued*, then *Connected · 0 queued* (one batch request in
   the log).
6. Log in on a second linked character: the first character shows an Unlink
   button on the second; unlink it, confirm it disappears.
7. Toggle *Weekly digest* off/on in settings (digest arrives on the first tick
   after Monday 00:00 UTC).

**Website (Discord admin, owner)**
1. Set `NIGHTLEGION_ADMIN_API_KEY` (same 32+ char value) on Render and on the
   Vercel preview, redeploy both.
2. `/admin?section=plugin`: Overview shows your client and version; Health
   history fills hourly.
3. Moderation → *all*: Confirm one event → it shows *Verified* on `/activity`.
4. Void a test event with a reason → points drop by the shown amount; the
   relay Audit tab and `/admin?section=activity` both list it.
5. Characters: search your RSN; Users: your Discord name and version.
6. As an editor (non-owner) account: Void, Unlink and points correction are
   absent or refused with 403.
