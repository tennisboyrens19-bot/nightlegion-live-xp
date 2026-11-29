# What the NightLegion plugin collects, and why

The plugin only talks to the NightLegion relay (`nightlegion-livexp.onrender.com`).
The Plugin Hub shows the standard notice: *this plugin submits your IP address,
and may submit various account data, to a 3rd-party server*.

## Never collected

- Passwords, Jagex/RuneScape session tokens, bank PINs or any game credentials.
- Anything from other players beyond what is public in clan chat and the clan
  member list.
- Keystrokes, mouse input or screen content (except the optional death screenshot below).

No administrative keys are shipped in the plugin. Staff actions are authorised
server-side from the member's Discord roles.

## Identity

| Data | Purpose |
|---|---|
| Personal Link Token (from `/runelite_link`) | Proves which NightLegion Discord member is using the plugin. Sent only to the relay origin, never across redirects. |
| Account hash, display name | Binds the character to that member. The relay refuses a character already bound to someone else, and never trusts the name alone. |
| Plugin version (User-Agent) | Compatibility and adoption statistics for admins. |

## Gameplay events (sent while a proven clan member)

Drops above the clan's value filter, pets, collection log slots, combat
achievements, levels and XP milestones, quests, clues, diaries, boss kill
counts, raid completions and personal bests, deaths (and an optional
screenshot of the death), session summaries (play time, kills, loot value), and
periodic full syncs of skills, quests, diaries and combat achievements.

Purpose: clan points, ranks and promotions, bingo and competitions, and the
member's own profile. Each event also carries world, location and current
inventory/equipment, used to verify drops and bingo tiles.

## Stored on the member's computer

`~/.runelite/plugin-data/nightlegion/`:
- `outbox/` — events not yet acknowledged by the relay, deleted on
  acknowledgement, or after 7 days.
- `sessions/` — unacknowledged session summaries, removed after 14 days.

## What the website shows

The website only receives aggregates and public clan projections from the relay
(leaderboard, ranks, events, plugin adoption counts). The admin plugin-health
card shows counts only: no Discord IDs, account hashes or names.

## Turning things off

- *Send player deaths to Discord* (settings) disables death posts.
- Notification categories control what appears in chat; they do not change
  what is tracked.
- Disabling the plugin stops all collection. Delete the folder above to
  remove local copies.
