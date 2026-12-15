# NightLegion plugin 2.20.1-nightlegion.5

Branch `release/2.1-reval-sync`, built on the published Plugin Hub revision `eb2d245`
(`2.20.1-nightlegion.4`). The development branch is not used: it still contains a
`Thread.interrupt` call the Plugin Hub rejected.

## Changes for players

- **Pets are named again.** Since the 18 November 2026 game update clan broadcasts are text
  templates; pets were sent unnamed or as raw tags. The plugin reads the template and the
  collection-log popup (Reval 2.21.3–2.26.2).
- **No false level-ups after world hopping** or leaving the PvP Arena; a hop between world
  types starts the session from the new world's stats (Reval #80, #82).
- **Fractured Archive practice runs** are reported as "The Fractured Archive: Practice Mode"
  and never count as kills or completions (Reval #81, #83). The relay also ignores them for
  Bingo (relay `62d8286`).
- **Raid details:** party members and deaths, party size, ToA invocation level and CoX scale
  ride on raid events; Archive party names no longer go stale (Reval #59, #73, #75).
- **New collection-log slots** are recognised from the clan broadcast too, so they still count
  when the personal chat line is switched off; held loot is sent at logout instead of dropped
  (Reval #77, #95, #96, #99).
- **TFA Capes** checklist in the profile, shown when the server offers Living record capes as a
  point source (active on the relay since 2026-12-15).

## Reliability and performance

- Session files are written, deleted and read on RuneLite's executor, coalesced per session,
  never on the game or Swing thread; a graceful exit waits for queued writes (Reval 2.23.6).
- All notifiers and trackers reset together on the client thread at logout and plugin stop,
  so switching accounts never compares one account's baselines with another's.
- **Version reporting fixed.** Plugin Hub builds do not run this repository's Gradle resource
  tasks, so every published client identified itself as `RuneLite-NightLegion-Plugin/unknown`.
  The plugin now reads the version from the Hub's own `runelite_plugin.json` first.

## Compliance

- No `Thread.interrupt`, thread creation, reflection, process execution or raw file access
  in `src/main` (scan run on this branch). Storage uses RuneLite's `Filepath` API only.
- BSD 2-Clause notice for the Reval code retained in `LICENSE` and `THIRD_PARTY_NOTICES.md`.
  These and the upstream licence texts now ship inside the jar under `com/revalclan/legal/`;
  the published jar had none of them because the Hub ignores the Gradle `META-INF` copy.

## Verification (2026-12-15)

| Check | Result |
| --- | --- |
| Plugin unit and integration tests with the relay fixture running, RuneLite 1.13.10 | 236 run, 0 failures, 0 skipped |
| Release client against a local relay at production `main` (`RelayEndToEndTest`, part of the above) | 2/2 |
| Hub-style jar (no Gradle resources, Hub `runelite_plugin.json`) reports its version and ships licences | yes |
| Development client boots with the plugin (`--developer-mode --safe-mode`), no plugin warnings | yes |
| Published client compatibility with that relay | 1/1 |
| Compliance scan of every production source file at the release commit | no `Thread`/`interrupt`, reflection, process execution, `System.exit`, class loaders, raw file streams, `HttpURLConnection`, `new Gson`, `new OkHttpClient` or unmanaged executors; storage uses RuneLite `Filepath`; 4 Swing timers |
| In-game gameplay on the RuneLite development client | **Not verified.** Submitted on the owner's authorisation before an authenticated play test |

## Not verified in game

Covered by automated tests and the relay end-to-end test only: world-hop level-up suppression,
TFA practice-mode exclusion and completion counting, collection-log broadcast detection, pet
names from templated broadcasts, raid party/death details, account switching, logout/restart
session recovery, the TFA Capes checklist, leaderboard and Bingo/competition panels, and client
performance during long sessions. The relay side of TFA rewards was verified in production with
the published client (paid once, not repeated).

Submitted to the existing NightLegion Plugin Hub listing on 2026-12-15 on the owner's authorisation.
