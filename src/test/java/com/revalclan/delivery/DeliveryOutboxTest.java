package com.revalclan.delivery;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.runelite.client.util.Filepath;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Offline, restart, outage, auth and attribution behaviour of the durable outbox. */
public class DeliveryOutboxTest {
	@Rule public TemporaryFolder temporary = new TemporaryFolder();

	private static final long ACCOUNT_A = 1111L;
	private static final long ACCOUNT_B = 2222L;

	private final Gson gson = new Gson();
	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private FakeTransport transport;
	private SyncHealth health;
	private Filepath pluginDir;

	/** Records every payload and answers with a scripted status (or error). */
	static final class FakeTransport implements DeliveryOutbox.Transport {
		final List<String> sent = new ArrayList<>();
		final List<byte[]> screenshots = new ArrayList<>();
		int status = 200;
		Exception error;
		String retryAfter;

		@Override
		public void send(String payloadJson, byte[] screenshot, DeliveryOutbox.Callback done) {
			sent.add(payloadJson);
			screenshots.add(screenshot);
			done.done(error == null ? status : 0, error, retryAfter);
		}
	}

	/** Runs every task inline so the tests are deterministic. */
	static final class InlineExecutor extends AbstractExecutorService {
		private boolean shutdown;
		@Override public void execute(Runnable command) { command.run(); }
		@Override public void shutdown() { shutdown = true; }
		@Override public List<Runnable> shutdownNow() { shutdown = true; return Collections.emptyList(); }
		@Override public boolean isShutdown() { return shutdown; }
		@Override public boolean isTerminated() { return shutdown; }
		@Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
	}

	@Before
	public void setUp() throws Exception {
		transport = new FakeTransport();
		health = new SyncHealth();
		Path root = temporary.getRoot().toPath();
		Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
		constructor.setAccessible(true);
		pluginDir = constructor.newInstance(root, root);
	}

	private DeliveryOutbox newOutbox() {
		DeliveryOutbox outbox = new DeliveryOutbox(gson, health);
		outbox.setClock(now::get);
		outbox.setExecutor(new InlineExecutor());
		outbox.useTransport(transport);
		outbox.start(pluginDir);
		return outbox;
	}

	private static Map<String, Object> loot(String item) {
		Map<String, Object> data = new HashMap<>();
		data.put("eventType", "LOOT");
		data.put("item", item);
		return data;
	}

	private File[] outboxFiles() {
		File[] files = new File(temporary.getRoot(), "outbox").listFiles((d, n) -> n.endsWith(".json"));
		return files == null ? new File[0] : files;
	}

	@Test
	public void deliveredEventIsSentOnceStampedAndRemovedFromDisk() {
		DeliveryOutbox outbox = newOutbox();
		String id = outbox.submit("LOOT", ACCOUNT_A, loot("Twisted bow"), null);

		assertNotNull(id);
		assertEquals(1, transport.sent.size());
		JsonObject body = gson.fromJson(transport.sent.get(0), JsonObject.class);
		assertEquals(id, body.get("eventId").getAsString());
		assertEquals(0, outbox.size());
		assertEquals(0, outboxFiles().length);
		assertEquals(SyncHealth.State.CONNECTED, health.snapshot().state);
		assertEquals(now.get(), health.snapshot().lastSuccessAt);
	}

	@Test
	public void outageKeepsEventAndRetriesByteIdenticalPayloadWithBackoff() {
		transport.status = 503;
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("PET", ACCOUNT_A, loot("Olmlet"), null);

		assertEquals(1, outbox.size());
		assertEquals(1, outboxFiles().length);
		assertEquals(SyncHealth.State.RETRYING, health.snapshot().state);
		assertEquals(1, health.snapshot().pending);

		// Not due yet: no traffic.
		outbox.onTick(ACCOUNT_A, true);
		assertEquals(1, transport.sent.size());

		transport.status = 200;
		now.addAndGet(DeliveryOutbox.BASE_BACKOFF_MS * 2);
		outbox.onTick(ACCOUNT_A, true);

		assertEquals(2, transport.sent.size());
		assertEquals("Retry must be byte-identical so the server can deduplicate it",
			transport.sent.get(0), transport.sent.get(1));
		assertEquals(0, outbox.size());
		assertEquals(0, outboxFiles().length);
		assertEquals(0, health.snapshot().pending);
	}

	@Test
	public void screenshotGoesOnFirstAttemptOnlyRetriesAreTextOnly() {
		transport.status = 500;
		DeliveryOutbox outbox = newOutbox();
		byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1};
		outbox.submit("DEATH", ACCOUNT_A, loot("death"), jpeg);
		transport.status = 200;
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);
		outbox.onTick(ACCOUNT_A, true);

		assertSame(jpeg, transport.screenshots.get(0));
		assertNull(transport.screenshots.get(1));
	}

	@Test
	public void undeliveredEventsSurviveARuneLiteRestart() {
		transport.error = new IOException("timeout");
		DeliveryOutbox first = newOutbox();
		String id = first.submit("COLLECTION", ACCOUNT_A, loot("Dragon warhammer"), null);
		first.stop();

		transport.error = null;
		DeliveryOutbox second = newOutbox();
		assertEquals(1, second.size());
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);
		second.onTick(ACCOUNT_A, true);

		assertEquals(2, transport.sent.size());
		assertEquals(id, gson.fromJson(transport.sent.get(1), JsonObject.class).get("eventId").getAsString());
		assertEquals(0, second.size());
	}

	@Test
	public void eventsAreOnlySentWhileTheirOwnAccountIsLoggedInAndVerified() {
		transport.status = 503;
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("LEVEL", ACCOUNT_A, loot("99 slayer"), null);
		transport.status = 200;
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);

		outbox.onTick(ACCOUNT_B, true);
		assertEquals("Another character must never deliver A's event", 1, transport.sent.size());

		outbox.onTick(ACCOUNT_A, false);
		assertEquals("Unverified clan membership must not send", 1, transport.sent.size());

		outbox.onTick(ACCOUNT_A, true);
		assertEquals(2, transport.sent.size());
		assertEquals(0, outbox.size());
	}

	@Test
	public void unauthorisedPausesEverythingUntilTheTokenChanges() {
		transport.status = 401;
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("QUEST", ACCOUNT_A, loot("Dragon Slayer II"), null);
		outbox.submit("QUEST", ACCOUNT_A, loot("Song of the Elves"), null);

		assertTrue(outbox.isAuthBlocked());
		assertEquals(1, transport.sent.size());
		assertEquals(2, outbox.size());
		assertEquals(SyncHealth.State.AUTH_FAILED, health.snapshot().state);

		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 10);
		outbox.onTick(ACCOUNT_A, true);
		assertEquals("No hammering with a bad token", 1, transport.sent.size());

		transport.status = 200;
		outbox.onCredentialsChanged();
		outbox.onTick(ACCOUNT_A, true);
		now.addAndGet(DeliveryOutbox.SEND_SPACING_MS);
		outbox.onTick(ACCOUNT_A, true);

		assertEquals(3, transport.sent.size());
		assertEquals(0, outbox.size());
	}

	@Test
	public void missingTokenIsReportedAsNotLinked() {
		transport.error = new IOException("Paste your NightLegion Personal Link Token from /runelite_link into the plugin settings.");
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("LOOT", ACCOUNT_A, loot("x"), null);

		assertTrue(outbox.isAuthBlocked());
		assertEquals(SyncHealth.State.NOT_LINKED, health.snapshot().state);
		assertEquals(1, outbox.size());
	}

	@Test
	public void permanentRejectionDropsTheEventAndCountsIt() {
		transport.status = 400;
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("CLUE", ACCOUNT_A, loot("bad"), null);

		assertEquals(0, outbox.size());
		assertEquals(0, outboxFiles().length);
		assertEquals(1, health.snapshot().rejected);
	}

	@Test
	public void retryAfterIsHonoured() {
		transport.status = 429;
		transport.retryAfter = "120";
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("LOOT", ACCOUNT_A, loot("x"), null);

		transport.status = 200;
		now.addAndGet(60_000);
		outbox.onTick(ACCOUNT_A, true);
		assertEquals(1, transport.sent.size());

		now.addAndGet(61_000);
		outbox.onTick(ACCOUNT_A, true);
		assertEquals(2, transport.sent.size());
	}

	@Test
	public void backoffGrowsExponentiallyAndIsCapped() {
		for (int attempt = 1; attempt <= 30; attempt++) {
			long delay = DeliveryOutbox.delayFor(attempt, null);
			long nominal = Math.min(DeliveryOutbox.MAX_BACKOFF_MS, DeliveryOutbox.BASE_BACKOFF_MS << Math.min(attempt - 1, 16));
			assertTrue("attempt " + attempt + " too short", delay >= nominal * 0.8 - 1);
			assertTrue("attempt " + attempt + " too long", delay <= nominal * 1.2 + 1);
		}
		assertTrue(DeliveryOutbox.delayFor(1, "garbage") <= DeliveryOutbox.BASE_BACKOFF_MS * 1.2 + 1);
		assertTrue("Absurd Retry-After is ignored", DeliveryOutbox.delayFor(1, "999999") < 60_000);
	}

	@Test
	public void expiredEventsArePrunedInsteadOfSentDaysLate() {
		transport.status = 503;
		DeliveryOutbox outbox = newOutbox();
		outbox.submit("LOOT", ACCOUNT_A, loot("x"), null);
		outbox.stop();

		now.addAndGet(DeliveryOutbox.MAX_AGE_MS + 1);
		DeliveryOutbox restarted = newOutbox();
		assertEquals(0, restarted.size());
		assertEquals(0, outboxFiles().length);
	}

	@Test
	public void longOutageIsBoundedAndKeepsTheNewestEvents() {
		transport.status = 503;
		DeliveryOutbox outbox = newOutbox();
		String last = null;
		for (int i = 0; i < DeliveryOutbox.MAX_ENTRIES + 25; i++) {
			now.incrementAndGet();
			last = outbox.submit("LOOT", ACCOUNT_A, loot("item-" + i), null);
		}
		assertEquals(DeliveryOutbox.MAX_ENTRIES, outbox.size());
		assertEquals(DeliveryOutbox.MAX_ENTRIES, outboxFiles().length);
		assertTrue(new File(new File(temporary.getRoot(), "outbox"), last + ".json").exists());
	}

	@Test
	public void diskBudgetDropsOldestAndOversizedPayloadsAreNotStored() {
		transport.status = 503;
		DeliveryOutbox outbox = newOutbox();
		String chunk = new String(new char[1_000_000]).replace('\0', 'x');
		String last = null;
		for (int i = 0; i < 40; i++) {
			now.incrementAndGet();
			Map<String, Object> big = loot("big-" + i);
			big.put("filler", chunk);
			last = outbox.submit("SYNC", ACCOUNT_A, big, null);
		}
		assertTrue("stays inside the disk budget", outbox.size() * 1_000_000L <= DeliveryOutbox.MAX_STORED_CHARS);
		assertTrue(new File(new File(temporary.getRoot(), "outbox"), last + ".json").exists());
		int before = outbox.size();
		Map<String, Object> huge = loot("huge");
		huge.put("filler", chunk + chunk);
		outbox.submit("SYNC", ACCOUNT_A, huge, null);
		assertEquals("an oversized payload is sent once, never stored", before, outbox.size());
	}

	@Test
	public void corruptAndTornFilesAreDiscardedOnStartup() throws Exception {
		File dir = new File(temporary.getRoot(), "outbox");
		assertTrue(dir.mkdirs());
		java.nio.file.Files.write(new File(dir, "aaaaaaaa-0000.json").toPath(), "{not json".getBytes());
		java.nio.file.Files.write(new File(dir, "bbbbbbbb-0000.tmp").toPath(), "{}".getBytes());

		DeliveryOutbox outbox = newOutbox();
		assertEquals(0, outbox.size());
		assertEquals(0, dir.listFiles().length);
	}

	@Test
	public void invalidAccountsAreNeverQueued() {
		DeliveryOutbox outbox = newOutbox();
		assertNull(outbox.submit("LOOT", 0, loot("x"), null));
		assertNull(outbox.submit("LOOT", -1, loot("x"), null));
		assertTrue(transport.sent.isEmpty());
	}

	@Test
	public void classificationCoversTheBackendContract() {
		assertEquals(DeliveryOutcome.DELIVERED, DeliveryOutcome.classify(200, null));
		assertEquals(DeliveryOutcome.DELIVERED, DeliveryOutcome.classify(204, null));
		assertEquals(DeliveryOutcome.AUTH_BLOCKED, DeliveryOutcome.classify(401, null));
		assertEquals(DeliveryOutcome.REJECTED, DeliveryOutcome.classify(403, null));
		assertEquals(DeliveryOutcome.REJECTED, DeliveryOutcome.classify(410, null));
		assertEquals(DeliveryOutcome.RETRY, DeliveryOutcome.classify(429, null));
		assertEquals(DeliveryOutcome.RETRY, DeliveryOutcome.classify(502, null));
		assertEquals(DeliveryOutcome.RETRY, DeliveryOutcome.classify(503, null));
		assertEquals(DeliveryOutcome.RETRY, DeliveryOutcome.classify(0, new IOException("reset")));
	}
}
