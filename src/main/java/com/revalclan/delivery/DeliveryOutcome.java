package com.revalclan.delivery;

import java.io.IOException;

/**
 * How one delivery attempt ended, and what the outbox should do about it.
 * Pure classification so the retry policy is unit-testable without HTTP.
 */
public enum DeliveryOutcome {
	/** 2xx: the server stored (or recognised as duplicate) the event. Remove it. */
	DELIVERED,
	/** Transport failure, timeout, 408, 425, 429 or 5xx: keep it and retry with backoff. */
	RETRY,
	/** 401, or no token configured: pause the whole outbox until the token changes. */
	AUTH_BLOCKED,
	/** Any other 4xx: the server will never accept this payload. Drop it, count it. */
	REJECTED;

	/** Message the auth interceptor throws when no token is configured. */
	static final String MISSING_TOKEN_PREFIX = "Paste your NightLegion Personal Link Token";

	public static DeliveryOutcome classify(int status, Exception error) {
		if (error != null) {
			String message = error.getMessage();
			if (error instanceof IOException && message != null
				&& (message.startsWith(MISSING_TOKEN_PREFIX) || message.startsWith("NightLegion token was removed"))) {
				return AUTH_BLOCKED;
			}
			return RETRY;
		}
		if (status >= 200 && status < 300) return DELIVERED;
		if (status == 401) return AUTH_BLOCKED;
		if (status == 408 || status == 425 || status == 429 || status >= 500) return RETRY;
		if (status >= 400) return REJECTED;
		// 1xx/3xx never reach here through OkHttp; treat anything unexpected as transient.
		return RETRY;
	}

	/** Short, player-facing description. Never includes URLs, tokens or bodies. */
	public static String describe(int status, Exception error) {
		DeliveryOutcome outcome = classify(status, error);
		if (outcome == AUTH_BLOCKED) {
			return error != null ? "Not linked - paste your Personal Link Token in the plugin settings"
				: "Personal Link Token is invalid or no longer linked - run /runelite_link again";
		}
		if (error != null) return "Can't reach NightLegion - retrying automatically";
		if (status == 429) return "NightLegion is busy - retrying shortly";
		if (status == 403) return "This character is linked to a different NightLegion member";
		if (status >= 500) return "NightLegion backend unavailable - retrying automatically";
		if (status >= 400) return "An event was rejected by NightLegion (HTTP " + status + ")";
		return "Connected";
	}
}
