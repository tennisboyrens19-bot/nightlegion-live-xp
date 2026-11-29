package com.revalclan.delivery;

import com.revalclan.RevalClanConfig;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.ChatMessageType;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;

/**
 * One chat line when syncing actually breaks, never a stream of them.
 * Auth problems are reported at once; connectivity only after events have
 * been waiting for {@link #OUTAGE_GRACE_MS}, because a Render cold start or a
 * brief drop recovers by itself. Each problem is reported once until a
 * successful sync clears it.
 */
@Singleton
public class SyncProblemNotifier {
	static final long OUTAGE_GRACE_MS = 10 * 60_000;
	private static final int CHECK_EVERY_TICKS = 50; // ~30s

	private final SyncHealth health;
	private final RevalClanConfig config;
	private final ChatMessageManager chat;
	private SyncHealth.State reported;
	private int ticks;

	@Inject
	public SyncProblemNotifier(SyncHealth health, RevalClanConfig config, ChatMessageManager chat) {
		this.health = health;
		this.config = config;
		this.chat = chat;
	}

	/** Client thread. */
	public void onGameTick() {
		if (++ticks < CHECK_EVERY_TICKS) return;
		ticks = 0;
		String message = evaluate(health.snapshot(), System.currentTimeMillis());
		if (message != null && config.notifySyncProblems()) {
			chat.queue(QueuedMessage.builder()
				.type(ChatMessageType.CONSOLE)
				.runeLiteFormattedMessage("<col=ff9040>[NightLegion]</col> " + message)
				.build());
		}
	}

	/** Pure decision for tests: the message to show now, or null. */
	String evaluate(SyncHealth.Snapshot snapshot, long now) {
		if (snapshot.state == SyncHealth.State.CONNECTED) {
			reported = null;
			return null;
		}
		if (snapshot.state == reported) return null;
		switch (snapshot.state) {
			case NOT_LINKED:
				reported = snapshot.state;
				return "Not linked yet - run /runelite_link in the NightLegion Discord and paste the token into the plugin settings.";
			case AUTH_FAILED:
				reported = snapshot.state;
				return "Your Personal Link Token stopped working. Run /runelite_link again; your achievements are saved and will send once relinked.";
			case RETRYING:
				long since = snapshot.lastSuccessAt > 0 ? snapshot.lastSuccessAt : snapshot.lastFailureAt;
				if (snapshot.pending > 0 && since > 0 && now - since >= OUTAGE_GRACE_MS) {
					reported = snapshot.state;
					return "Can't reach NightLegion right now. " + snapshot.pending
						+ " event(s) are saved and will send automatically.";
				}
				return null;
			default:
				return null;
		}
	}

	public void reset() {
		reported = null;
		ticks = 0;
	}
}
