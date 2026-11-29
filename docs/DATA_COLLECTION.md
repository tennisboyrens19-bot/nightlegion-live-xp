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

Public pages receive only public clan projections from the relay:

- leaderboard, ranks, events, weekly points standings (RSN and points);
- the **clan activity feed** (`/activity` and member profiles): RSN, a one-line
  description (for example "received Twisted bow", "reached 99 Attack"), the
  time and a *Staff-confirmed*, *WOM-corroborated* or *Client-reported* label. Deaths, sessions, syncs,
  locations, inventories and screenshots are never in the feed. Members can
  hide their own activity with *Show my activity on the website* in the
  plugin's Activity tab (points are unaffected). That also removes you from the
  public weekly standings and from bingo contributor names (your team keeps the
  progress); it applies within 30 seconds.

Staff pages (Discord-verified admins only) read a key-protected relay API from
the website server: plugin users and versions, linked characters, flagged and
rejected events, bingo evidence and the audit log. The admin key exists only in
the relay and website server environments, never in the plugin or a browser.

## Verification labels

Every stored event starts *client-reported*. Levels and boss kill counts are
compared, read-only, with the member's latest Wise Old Man snapshot and become
*WOM-corroborated* when the hiscores have reached the claimed level or kill
count. That supports the claim; it does not prove that the specific event
happened. *Staff-confirmed* means a staff member reviewed it.

High-risk events are **held for review**: new pets, drops worth 100M gp or more
(any drop or pet event worth 100+ clan points), and implausible or abusive
submissions (impossible levels or kill counts, more than 150 events an hour).
A held event is stored but awards no points and no bingo progress until staff
approve it; you get a notification when it is held and when it is approved.
Unusual but plausible events are *flagged* for a second look and still score.
Staff can void an event (its points, rank progress, weekly standing and bingo
progress are reversed) and restore it again; every decision is audited.

## Turning things off

- *Send player deaths to Discord* (settings) disables death posts.
- Notification categories (including the weekly digest) control what appears
  in chat; they do not change what is tracked.
- *Show my activity on the website* (Activity tab) removes your events from the
  public feed.
- Linked characters you no longer use can be unlinked from the Activity tab.
- Disabling the plugin stops all collection. Delete the folder above to
  remove local copies.
