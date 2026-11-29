package com.revalclan.delivery;

/**
 * One persisted, not-yet-acknowledged event. {@code payloadJson} is stored
 * verbatim so every retry is byte-identical: the server keys events on a hash
 * of the payload, so a replay after a lost response is recognised as a
 * duplicate instead of awarding twice.
 */
public final class OutboxEntry {
	public String eventId;
	public String eventType;
	public long accountHash;
	public long createdAt;
	public int attempts;
	public long nextAttemptAt;
	public String payloadJson;

	public OutboxEntry() {
	}

	public OutboxEntry(String eventId, String eventType, long accountHash, long createdAt, String payloadJson) {
		this.eventId = eventId;
		this.eventType = eventType;
		this.accountHash = accountHash;
		this.createdAt = createdAt;
		this.nextAttemptAt = createdAt;
		this.payloadJson = payloadJson;
	}

	boolean isValid() {
		return eventId != null && OutboxStore.SAFE_ID.matcher(eventId).matches()
			&& payloadJson != null && !payloadJson.isEmpty() && accountHash != 0 && accountHash != -1;
	}
}
