package com.revalclan.util;

import com.revalclan.RevalClanConfig;
import com.revalclan.api.notifications.NotificationsResponse.Notification;
import java.util.Locale;
import java.util.Map;

/**
 * Player-facing notification categories. The server sets
 * {@code metadata.category} on new notifications; older rows are classified
 * from their existing metadata and title so nothing goes uncategorised.
 */
public enum NotificationCategory {
	POINTS,
	PROMOTION,
	BINGO,
	EVENT,
	CLAN_DROP,
	ACHIEVEMENT,
	DIGEST,
	ANNOUNCEMENT;

	public static NotificationCategory classify(Notification notification) {
		Map<String, Object> metadata = notification.getMetadata();
		if (metadata != null) {
			Object explicit = metadata.get("category");
			if (explicit instanceof String) {
				try {
					return valueOf(((String) explicit).trim().toUpperCase(Locale.ENGLISH));
				} catch (IllegalArgumentException unknown) {
					// Newer server category this build doesn't know: fall through to inference.
				}
			}
		}
		String text = ((notification.getTitle() == null ? "" : notification.getTitle()) + " "
			+ (notification.getMessage() == null ? "" : notification.getMessage())).toLowerCase(Locale.ENGLISH);
		if (text.contains("promot") || text.contains("rank up") || text.contains("new rank")) return PROMOTION;
		if (text.contains("bingo") || text.contains("tile")) return BINGO;
		if (text.contains("event") || text.contains("competition") || text.contains("of the week")) return EVENT;
		if (metadata != null && (metadata.containsKey("awards") || metadata.containsKey("eventType"))) return POINTS;
		if (text.contains("points")) return POINTS;
		return ANNOUNCEMENT;
	}

	public boolean enabled(RevalClanConfig config) {
		switch (this) {
			case POINTS: return config.notifyPoints();
			case PROMOTION: return config.notifyPromotions();
			case BINGO: return config.notifyBingo();
			case EVENT: return config.notifyEvents();
			case CLAN_DROP: return config.notifyClanDrops();
			case ACHIEVEMENT: return config.notifyAchievements();
			case DIGEST: return config.notifyDigest();
			case ANNOUNCEMENT:
			default: return config.notifyAnnouncements();
		}
	}
}
