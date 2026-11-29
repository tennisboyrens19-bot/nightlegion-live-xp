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
