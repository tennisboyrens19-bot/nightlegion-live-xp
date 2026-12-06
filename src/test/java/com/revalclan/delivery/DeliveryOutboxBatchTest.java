package com.revalclan.delivery;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Constructor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import net.runelite.client.util.Filepath;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Backlog draining through the relay batch endpoint, and fallback for older relays. */
public class DeliveryOutboxBatchTest {
	@Rule public TemporaryFolder temporary = new TemporaryFolder();

	private static final long ACCOUNT = 1111L;
	private final Gson gson = new Gson();
	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private SyncHealth health;
	private Filepath pluginDir;
	private BatchTransport transport;

	/** Single sends follow {@code singleStatus}; batches are answered by {@code batchReply}. */
	static final class BatchTransport implements DeliveryOutbox.Transport {
		final List<String> singles = new ArrayList<>();
		final List<String> batches = new ArrayList<>();
		int singleStatus = 200;
		int batchStatus = 200;
		Function<JsonArray, String> batchReply;

		@Override
		public void send(String payloadJson, byte[] screenshot, DeliveryOutbox.Callback done) {
			singles.add(payloadJson);
			done.done(singleStatus, null, null);
		}

		@Override
		public void sendBatch(String batchJson, DeliveryOutbox.BatchCallback done) {
			batches.add(batchJson);
			JsonArray events = new Gson().fromJson(batchJson, JsonObject.class).getAsJsonArray("events");
			done.done(batchStatus, null, null, batchReply == null ? null : batchReply.apply(events));
		}
	}

	@Before
	public void setUp() throws Exception {
		health = new SyncHealth();
		transport = new BatchTransport();
		Path root = temporary.getRoot().toPath();
		Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
		constructor.setAccessible(true);
		pluginDir = constructor.newInstance(root, root);
	}

	private DeliveryOutbox outbox() {
		DeliveryOutbox outbox = new DeliveryOutbox(gson, health);
		outbox.setClock(now::get);
		outbox.setExecutor(new DeliveryOutboxTest.InlineExecutor());
		outbox.useTransport(transport);
		outbox.start(pluginDir);
		return outbox;
	}

	private static Map<String, Object> event(String item) {
		Map<String, Object> data = new HashMap<>();
		data.put("eventType", "LOOT");
		data.put("item", item);
		return data;
	}

	private static String reply(int... statuses) {
		StringBuilder json = new StringBuilder("{\"status\":\"success\",\"data\":{\"results\":[");
		for (int i = 0; i < statuses.length; i++) {
			if (i > 0) json.append(',');
			json.append("{\"status\":").append(statuses[i]).append('}');
		}
		return json.append("]}}").toString();
	}

	/** Builds a backlog of {@code count} entries while the relay is down. */
	private DeliveryOutbox backlog(int count) {
		transport.singleStatus = 503;
		DeliveryOutbox outbox = outbox();
		for (int i = 0; i < count; i++) {
			outbox.submit("LOOT", ACCOUNT, event("item " + i), null);
			now.addAndGet(DeliveryOutbox.SEND_SPACING_MS);
		}
		transport.singles.clear();
		transport.singleStatus = 200;
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);
		return outbox;
	}

	@Test
	public void backlogDrainsInBatchesOfStoredBytes() {
		DeliveryOutbox outbox = backlog(12);
		List<String> stored = new ArrayList<>();
		transport.batchReply = events -> {
			for (int i = 0; i < events.size(); i++) stored.add(gson.toJson(events.get(i)));
			int[] ok = new int[events.size()];
			java.util.Arrays.fill(ok, 200);
			return reply(ok);
		};
		outbox.onTick(ACCOUNT, true);
		assertEquals(1, transport.batches.size());
		assertEquals(10, stored.size());
		assertEquals(2, outbox.size());

		now.addAndGet(DeliveryOutbox.SEND_SPACING_MS);
		outbox.onTick(ACCOUNT, true);
		assertEquals(2, transport.batches.size());
		assertEquals(0, outbox.size());
		assertTrue(transport.singles.isEmpty());
		assertEquals(SyncHealth.State.CONNECTED, health.snapshot().state);
	}

	@Test
	public void perEventResultsDecideWhatIsKeptDroppedOrRetried() {
		DeliveryOutbox outbox = backlog(3);
		transport.batchReply = events -> reply(200, 403, 503);
		outbox.onTick(ACCOUNT, true);
		// Delivered and rejected are gone; the 503 stays for a later retry.
		assertEquals(1, outbox.size());
		assertEquals(1, health.snapshot().rejected);
	}

	@Test
	public void olderRelayWithoutBatchEndpointFallsBackWithoutLosingAnything() {
		DeliveryOutbox outbox = backlog(3);
		transport.batchStatus = 404;
		outbox.onTick(ACCOUNT, true);
		assertEquals(1, transport.batches.size());
		assertEquals("The fallback sends the first event at once", 1, transport.singles.size());
		assertEquals(2, outbox.size());

		for (int i = 0; i < 2; i++) {
			now.addAndGet(DeliveryOutbox.SEND_SPACING_MS);
			outbox.onTick(ACCOUNT, true);
		}
		assertEquals("No more batch probes until the re-probe interval", 1, transport.batches.size());
		assertEquals(3, transport.singles.size());
		assertEquals(0, outbox.size());
	}

	@Test
	public void wholeBatchOutageKeepsEveryEventWithBackoff() {
		DeliveryOutbox outbox = backlog(4);
		transport.batchStatus = 503;
		outbox.onTick(ACCOUNT, true);
		assertEquals(4, outbox.size());
		assertEquals(SyncHealth.State.RETRYING, health.snapshot().state);
		assertTrue(outbox.nextDueAt() > now.get());
	}

	@Test
	public void unreadableBatchReplyIsTreatedAsRetryNotDelivery() {
		DeliveryOutbox outbox = backlog(2);
		transport.batchReply = events -> "{\"status\":\"success\",\"data\":{}}";
		outbox.onTick(ACCOUNT, true);
		assertEquals(2, outbox.size());
	}

	@Test
	public void revokedTokenDuringBatchPausesTheWholeQueue() {
		DeliveryOutbox outbox = backlog(3);
		transport.batchStatus = 401;
		outbox.onTick(ACCOUNT, true);
		assertEquals(3, outbox.size());
		assertTrue(outbox.isAuthBlocked());
		assertEquals(SyncHealth.State.AUTH_FAILED, health.snapshot().state);
	}

	@Test
	public void malformedStatusesRetryWithoutStrandingLaterEvents() {
		String[] invalid = {"null", "\"200\"", "\"broken\"", "{}", "[]", "true", "200.5", "999", "-1", "1e100"};
		for (String status : invalid) {
			DeliveryOutbox outbox = backlog(3);
			transport.batchReply = events -> "{\"results\":[{\"status\":200},{\"status\":" + status + "},{\"status\":200}]}";
			outbox.onTick(ACCOUNT, true);
			assertEquals("Only malformed result should remain: " + status, 1, outbox.size());
			assertTrue("Retry must be scheduled: " + status, outbox.nextDueAt() > now.get());
			now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);
			outbox.onTick(ACCOUNT, true);
			assertEquals("Queue must recover: " + status, 0, outbox.size());
			outbox.stop();
		}
	}
}
