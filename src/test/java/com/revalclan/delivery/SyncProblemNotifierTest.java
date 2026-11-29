package com.revalclan.delivery;

import static org.junit.Assert.*;

import java.io.IOException;
import org.junit.Test;

public class SyncProblemNotifierTest {
	private final SyncHealth health = new SyncHealth();
	private final SyncProblemNotifier notifier = new SyncProblemNotifier(health, null, null);

	@Test
	public void authProblemsAreReportedOnceUntilASuccessfulSync() {
		health.recordFailure(1000, 401, null);
		assertNotNull(notifier.evaluate(health.snapshot(), 1000));
		assertNull("no repeat", notifier.evaluate(health.snapshot(), 50_000));

		health.recordSuccess(60_000);
		assertNull(notifier.evaluate(health.snapshot(), 60_000));
		health.recordFailure(70_000, 401, null);
		assertNotNull("a new break is reported again", notifier.evaluate(health.snapshot(), 70_000));
	}

	@Test
	public void missingTokenSaysHowToLink() {
		health.recordFailure(1000, 0, new IOException("Paste your NightLegion Personal Link Token from /runelite_link"));
		String message = notifier.evaluate(health.snapshot(), 1000);
		assertTrue(message, message.contains("/runelite_link"));
	}

	@Test
	public void briefOutagesAndColdStartsStaySilent() {
		health.recordSuccess(1_000);
		health.setPending(3);
		health.recordFailure(2_000, 503, null);
		assertNull(notifier.evaluate(health.snapshot(), 2_000 + SyncProblemNotifier.OUTAGE_GRACE_MS - 1_001));
		String message = notifier.evaluate(health.snapshot(), 1_000 + SyncProblemNotifier.OUTAGE_GRACE_MS);
		assertNotNull(message);
		assertTrue(message, message.contains("3 event(s) are saved"));
		assertNull(notifier.evaluate(health.snapshot(), 1_000 + SyncProblemNotifier.OUTAGE_GRACE_MS * 3));
	}

	@Test
	public void outageWithNothingQueuedIsNotWorthAMessage() {
		health.recordSuccess(1_000);
		health.recordFailure(2_000, 503, null);
		assertNull(notifier.evaluate(health.snapshot(), SyncProblemNotifier.OUTAGE_GRACE_MS * 5));
	}

	@Test
	public void perEventRejectionDoesNotChangeTheConnectionVerdict() {
		health.recordSuccess(1_000);
		health.recordFailure(2_000, 403, null);
		assertEquals(SyncHealth.State.CONNECTED, health.snapshot().state);
		assertEquals("Connected", health.snapshot().message);
	}
}
