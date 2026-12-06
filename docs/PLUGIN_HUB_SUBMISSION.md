# Plugin Hub update — NightLegion 2.20.1-nightlegion.4

Prepared, not filed. This candidate is **not ready for submission**: the latest
queue recovery regression has not been executed because Gradle could not read
the cached Lombok jar in the current sandbox. Re-run tests successfully before
finalizing a release SHA or updating the existing Hub entry. File only after the
production relay, the new website and the in-game checklist (`docs/TESTING.md` §4) have passed. Filing pushes code to GitHub and opens a public PR on
`runelite/plugin-hub`, so it waits for an explicit go-ahead.

## Order

1. Deploy NightLegionBot `dev/plugin-2.0` to Render (relay first; the client is
   compatible with the current relay, the reverse also holds).
2. Merge this branch (`dev/plugin-2.0`) into `main` of
   `tennisboyrens19-bot/nightlegion-live-xp` and push. Wait for CI
   (`dev-build`, `exact-release-tests`) to pass.
3. Note the merge commit SHA: `git rev-parse origin/main`.
4. In the `tennisboyrens19-bot/plugin-hub` fork, sync `master` with upstream,
   then:

```bash
git checkout -b update-nightlegion-2.0 upstream/master
# plugins/nightlegion — only the commit line changes
repository=https://github.com/tennisboyrens19-bot/nightlegion-live-xp.git
commit=<SHA from step 3>
warning=This plugin submits your IP address, and may submit various account data, to a 3rd-party server not controlled or verified by Runelite developers.
git commit -am "Update NightLegion to 2.0" && git push origin update-nightlegion-2.0
gh pr create -R runelite/plugin-hub --head tennisboyrens19-bot:update-nightlegion-2.0 \
  --title "Update NightLegion" --body-file pr-body.md
```

## PR body (`pr-body.md`)

> Updates NightLegion to `<SHA>`. Activity events (drops, pets, collection log,
> combat achievements, levels, quests, clues, diaries, boss KC, deaths) are now
> written to the plugin's own data directory through RuneLite's `Filepath` API
> before sending and removed once the NightLegion server acknowledges them, so
> network errors or a cold backend no longer lose them. Retries use exponential
> backoff on a single background thread; nothing runs network or disk work on
> the client thread. Adds a connection status strip and website links to the
> side panel, per-category chat notification toggles with a burst cap, and
> stops re-sending session summaries the server has refused. Backlogs are
> sent in batches of up to ten to the same server. A new Activity tab shows the
> member's own week, recent activity, linked characters and a switch to hide
> their activity from the clan website. No new data
> categories, destinations, overlays or input handling; the existing privacy
> warning is unchanged. Source CI passed before this manifest update.

## Reviewer checklist (self-checked)

| Rule | Status |
|---|---|
| No new network destination | Same relay origin; website links open in the browser via `LinkBrowser` |
| No reflection / no `java.io.File` in main sources | Outbox uses `Filepath` only, like `SessionStore` |
| No client-thread blocking | Payload serialisation only; disk + HTTP on the outbox executor and OkHttp |
| No automation, input or menu manipulation added | None |
| Config is plain booleans/ints with sane defaults | Yes, all categories on, cap 4 |
| No new dependencies (plugin-hub README, *Third party dependencies*) | No new dependency in the current candidate diff; confirm against the final release diff |
| Resources read via `getResourceAsStream` only | No new resources |
| Thread cleaned up on shutdown | `DeliveryOutbox.stop()` in `shutDown()`; daemon thread; recheck with final tests |
| Bounded local storage | Outbox: ≤ 500 events, ≤ 32 MB, 7-day expiry, events over 1.5 MB never stored |
| Privacy warning still accurate | Yes |

## Changelog (2.20.1-nightlegion.3 → 2.20.1-nightlegion.4)

- Reliable delivery: persist-first local outbox, exponential backoff with
  jitter, Retry-After, 401 pause until the token changes, batch backlog upload
  (up to 10 per request) with automatic fallback to single sends on older
  servers, bounded storage (500 events, 32 MB, 7 days).
- Side panel: connection and link status strip, quick links, new Activity tab
  (this week's points and position, weekly top 10, recent activity with points
  and labels, linked characters with unlink, "Show my activity on the website").
- Labels: client-reported, WOM-corroborated, staff-confirmed, held for review,
  removed by staff.
- Notifications: per-category chat toggles (points, promotions, events, bingo,
  weekly digest, sync problems) and a burst cap.
- Session summaries the server refused are no longer re-sent.
- No new data categories, destinations, dependencies, overlays or input handling.
