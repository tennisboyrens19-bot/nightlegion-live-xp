package com.revalclan;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

/**
 * Which game events get tracked and sent to Reval is decided by the backend
 * (see FilterManager), not by the player. The only per-player switches left
 * here are the ones that change what the player themself sees or shares.
 */
@ConfigGroup("nightlegion")
public interface RevalClanConfig extends Config {
	@ConfigSection(name = "NightLegion Connection", description = "Connect your NightLegion Discord account", position = -1)
	String connectionSection = "connectionSection";

	@ConfigItem(keyName = "personalLinkToken", name = "Personal Link Token",
		description = "Paste the private token returned by /runelite_link in NightLegion Discord",
		section = connectionSection, position = 0, secret = true)
	default String personalLinkToken() { return ""; }


	// ── Panel Settings ─────────────────────────────────────────────────
	@ConfigSection(
		name = "Panel Settings",
		description = "Customize the NightLegion side panel appearance",
		position = 0
	)
	String panelSection = "panelSection";

	@ConfigItem(
		keyName = "hideCompletedItems",
		name = "Hide completed items",
		description = "Only show incomplete milestones, combat achievements and collection log tiers on the profile",
		section = panelSection,
		position = 0
	)
	default boolean hideCompletedItems() {
		return false;
	}

	// ── Profile cards ──────────────────────────────────────────────────
	@ConfigSection(
		name = "Profile cards",
		description = "Where the 'View NightLegion Profile' right-click option appears",
		position = 1
	)
	String profileCardsSection = "profileCardsSection";

	@ConfigItem(
		keyName = "profileCardsOnPlayers",
		name = "Players",
		description = "View NightLegion Profile when right-clicking a clan member in the world (off by default to keep the menu short)",
		section = profileCardsSection,
		position = 0
	)
	default boolean profileCardsOnPlayers() {
		return false;
	}

	@ConfigItem(
		keyName = "profileCardsInChat",
		name = "Chat",
		description = "View NightLegion Profile when right-clicking a clan member's name in chat",
		section = profileCardsSection,
		position = 1
	)
	default boolean profileCardsInChat() {
		return true;
	}

	@ConfigItem(
		keyName = "profileCardsInClanList",
		name = "Clan list",
		description = "View NightLegion Profile when right-clicking a member in the clan member list",
		section = profileCardsSection,
		position = 2
	)
	default boolean profileCardsInClanList() {
		return true;
	}

	// ── Events ─────────────────────────────────────────────────────────
	@ConfigSection(
		name = "Events",
		description = "Clan event features",
		position = 2
	)
	String clanEventsSection = "clanEventsSection";

	/**
	 * Keeps the old "teamNameColors" key on purpose: this used to be the single
	 * toggle for both surfaces, so anyone who had already switched colors off
	 * stays switched off for the clan list instead of having them reappear.
	 */
	@ConfigItem(
		keyName = "teamNameColors",
		name = "Team colors: clan list",
		description = "Color clan members' names by their event team in the clan member list",
		section = clanEventsSection,
		position = 0
	)
	default boolean teamColorsInClanList() {
		return true;
	}

	@ConfigItem(
		keyName = "teamColorsInChat",
		name = "Team colors: chat",
		description = "Color clan members' names by their event team in clan chat (off by default - chat is busy enough)",
		section = clanEventsSection,
		position = 1
	)
	default boolean teamColorsInChat() {
		return false;
	}

	// ── Notifications ──────────────────────────────────────────────────
	@ConfigSection(
		name = "Notifications",
		description = "What the plugin shows you and what it shares with the clan",
		position = 3
	)
	String eventsSection = "eventsSection";

	@ConfigItem(
		keyName = "showAnnouncements",
		name = "Show clan notifications",
		description = "Show NightLegion announcements and notifications in chat",
		section = eventsSection,
		position = 0
	)
	default boolean showAnnouncements() {
		return true;
	}

	@ConfigItem(
		keyName = "notifyDeath",
		name = "Send player deaths to Discord",
		description = "Post your deaths (and who killed you) to the clan Discord",
		section = eventsSection,
		position = 1
	)
	default boolean notifyDeath() {
		return true;
	}

	@ConfigItem(
		keyName = "notifyLeagues",
		name = "Leagues Events",
		description = "Track Leagues events (tasks, relics, areas, combat masteries)",
		section = eventsSection,
		position = 2
	)
	default boolean notifyLeagues() {
		return true;
	}

	// ── In-game notification categories (2.0) ─────────────────────────
	@ConfigSection(
		name = "Notification categories",
		description = "Choose which NightLegion messages appear in your chatbox",
		position = 4
	)
	String categoriesSection = "categoriesSection";

	@ConfigItem(keyName = "notifyPoints", name = "Points earned",
		description = "Clan points you earn from drops, pets, milestones and achievements",
		section = categoriesSection, position = 0)
	default boolean notifyPoints() { return true; }

	@ConfigItem(keyName = "notifyPromotions", name = "Promotions",
		description = "When you become eligible for, or receive, a new clan rank",
		section = categoriesSection, position = 1)
	default boolean notifyPromotions() { return true; }

	@ConfigItem(keyName = "notifyBingo", name = "Bingo",
		description = "Bingo tiles completed, submitted for review, approved or rejected",
		section = categoriesSection, position = 2)
	default boolean notifyBingo() { return true; }

	@ConfigItem(keyName = "notifyEvents", name = "Events",
		description = "Upcoming clan events, competitions and results",
		section = categoriesSection, position = 3)
	default boolean notifyEvents() { return true; }

	@ConfigItem(keyName = "notifyClanDrops", name = "Clan drops & pets",
		description = "Valuable drops and pets received by other clan members",
		section = categoriesSection, position = 4)
	default boolean notifyClanDrops() { return true; }

	@ConfigItem(keyName = "notifyAchievements", name = "Milestones",
		description = "Major personal milestones recorded by NightLegion",
		section = categoriesSection, position = 5)
	default boolean notifyAchievements() { return true; }

	@ConfigItem(keyName = "notifyAnnouncements", name = "Announcements",
		description = "General NightLegion announcements",
		section = categoriesSection, position = 6)
	default boolean notifyAnnouncements() { return true; }

	@ConfigItem(keyName = "notifyDigest", name = "Weekly digest",
		description = "Your points and clan position for the week that just ended, once a week",
		section = categoriesSection, position = 7)
	default boolean notifyDigest() { return true; }

	@ConfigItem(keyName = "notifySyncProblems", name = "Sync problems",
		description = "Warn in chat when your token stops working or events cannot be delivered for a while",
		section = categoriesSection, position = 8)
	default boolean notifySyncProblems() { return true; }

	@ConfigItem(keyName = "maxNotificationsPerBatch", name = "Max messages at once",
		description = "Show at most this many NightLegion notifications at once; the rest are summarised in one line",
		section = categoriesSection, position = 9)
	default int maxNotificationsPerBatch() { return 4; }

}
