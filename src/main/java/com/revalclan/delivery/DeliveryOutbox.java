package com.revalclan.delivery;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

/**
 * Durable delivery for fire-and-forget clan activity (loot, pets, collection
 * log, combat achievements, levels, quests, clues, deaths, raids...).
 *
 * <p>Previously these were sent once and lost on any network error or a cold
 * backend. Now each one is written to disk first, sent, and only deleted when
 * the server acknowledges it. Failed sends retry with exponential backoff and
 * survive RuneLite restarts. Entries belong to the account that produced them
 * and are only sent while that same account is logged in and a proven clan
 * member, because the server binds events to the authenticated character.</p>
 *
 * <p>Threading: the client thread only serialises the payload and posts work.
 * Every disk and queue operation runs in order on RuneLite's executor, so the
 * queue needs no locks and never touches the game thread.</p>
 */
@Slf4j
@Singleton
public class DeliveryOutbox {
	/** Sender seam: WebhookService in production, a fake in tests. */
	public interface Transport {
		/** Async. Must invoke {@code done} exactly once with an HTTP status or an error. */
		void send(String payloadJson, byte[] screenshot, Callback done);

		/**
		 * Async. POSTs {@code {"events":[...]}} to the batch endpoint and invokes
		 * {@code done} once with the status and response body. Transports
		 * without batch support answer 404 and the outbox sends one by one.
		 */
		default void sendBatch(String batchJson, BatchCallback done) {
			done.done(404, null, null, null);
		}
	}

	public interface Callback {
		void done(int status, Exception error, String retryAfter);
	}

	public interface BatchCallback {
		void done(int status, Exception error, String retryAfter, String body);
	}

	static final long BASE_BACKOFF_MS = 5_000;
	static final long MAX_BACKOFF_MS = 10 * 60_000;
	static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
	static final int MAX_ATTEMPTS = 60;
	static final int MAX_ENTRIES = 500;
	/** Disk budget for the whole outbox, so a long outage cannot fill a member's drive. */
	static final long MAX_STORED_CHARS = 32L * 1024 * 1024;
	/** Larger payloads exceed what the relay accepts after decompression; they get one direct attempt. */
	static final int MAX_ENTRY_CHARS = 1_500_000;
	/** Minimum gap between two sends while draining a backlog (simple client-side rate limit). */
	static final long SEND_SPACING_MS = 400;
	/** Most events sent in one batch request (the relay accepts up to 10). */
	static final int MAX_BATCH = 10;
	/** After the relay reports no batch endpoint, re-probe it this rarely. */
	static final long BATCH_REPROBE_MS = 6 * 60 * 60_000L;

	private final Gson gson;
	private final OutboxStore store;
	private final SyncHealth health;
	private Transport transport;
	private LongSupplier clock = System::currentTimeMillis;
	private final Executor executor;
	private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
	private boolean draining;
	private volatile long generation;
	// Set by the serialized startup task before it loads this generation's files.
	private long workerGeneration;

	// ── Executor-confined state ──────────────────────────────────────────
	private final Map<String, OutboxEntry> entries = new LinkedHashMap<>();
	private boolean inFlight;
	private long lastSendAt;
	/** 0 = batch endpoint believed available; otherwise when to probe it again. */
	private long batchUnsupportedUntil;

	// ── Read from the client thread, written on the executor ─────────────
	private volatile long nextDueAt = Long.MAX_VALUE;
	private volatile boolean authBlocked;
	private volatile boolean started;

	@Inject
	public DeliveryOutbox(Gson gson, SyncHealth health, ScheduledExecutorService executor) {
		this(gson, health, (Executor) executor);
	}

	DeliveryOutbox(Gson gson, SyncHealth health, Executor executor) {
		this.executor = executor;
		this.gson = gson;
		this.health = health;
		this.store = new OutboxStore(gson);
	}

	/** Test seam. */
	void setClock(LongSupplier clock) {
		this.clock = clock;
	}

	public void useTransport(Transport transport) {
		this.transport = transport;
	}

	/** Plugin startUp: load whatever a previous run left behind. */
	public synchronized void start(Filepath pluginDirectory) {
		final long session = ++generation;
		started = true;
		run(() -> {
			workerGeneration = session;
			try {
				store.initialize(pluginDirectory);
			} catch (IOException e) {
				log.warn("NightLegion outbox unavailable, events will be sent once without retry: {}", e.getMessage());
				return;
			}
			entries.clear();
			inFlight = false;
			for (OutboxEntry entry : store.readAll()) entries.put(entry.eventId, entry);
			int restored = entries.size();
			pruneExpired();
			if (restored > 0) log.info("NightLegion outbox: restored {} undelivered event(s)", restored);
			recomputeDue();
		});
	}

	/** Plugin shutDown: stop sending. Files stay on disk and replay next start. */
	public synchronized void stop() {
		started = false;
		generation++;
		// Accepted writes finish before the next startup reloads the queue.
		nextDueAt = Long.MAX_VALUE;
	}

	/**
	 * Client thread. Stamps an idempotency id, freezes the payload and hands
	 * it to the outbox. Returns the id, or null when the outbox is not running
	 * (the caller then falls back to a one-shot send).
	 */
	public synchronized String submit(String eventType, long accountHash, Map<String, Object> data, byte[] screenshot) {
		if (!started || transport == null || accountHash == 0 || accountHash == -1) return null;
		String eventId = UUID.randomUUID().toString();
		data.put("eventId", eventId);
		String json = gson.toJson(data);
		long now = clock.getAsLong();
		OutboxEntry entry = new OutboxEntry(eventId, eventType, accountHash, now, json);
		run(() -> {
			if (!store.isInitialized() || json.length() > MAX_ENTRY_CHARS) {
				// Disk unavailable or payload too large to keep: behave like the old client, a single attempt.
				transport.send(json, screenshot, (status, error, retryAfter) -> report(status, error));
				return;
			}
			entries.put(eventId, entry);
			store.write(entry);
			enforceCapacity();
			publishPending();
			// The first attempt carries the screenshot; retries are text only.
			if (workerGeneration == generation && !authBlocked && !inFlight) attempt(entry, screenshot);
			else recomputeDue();
		});
		return eventId;
	}

	/**
	 * Client thread, every tick. Costs two volatile reads unless work is due.
	 * Only the logged-in, clan-verified account's entries are eligible.
	 */
	public void onTick(long currentAccountHash, boolean clanMember) {
		if (!started || authBlocked || !clanMember || currentAccountHash == 0 || currentAccountHash == -1) return;
		long now = clock.getAsLong();
		if (now < nextDueAt) return;
		nextDueAt = Long.MAX_VALUE; // re-armed by the drain
		run(() -> drainOne(currentAccountHash));
	}

	/** Token changed in the config: clear the 401 breaker and try again soon. */
	public void onCredentialsChanged() {
		authBlocked = false;
		health.reset();
		run(this::recomputeDue);
	}

	// ── Executor-confined logic ──────────────────────────────────────────

	private void drainOne(long accountHash) {
		if (workerGeneration != generation || inFlight || authBlocked) return;
		long now = clock.getAsLong();
		pruneExpired();
		if (now - lastSendAt < SEND_SPACING_MS) {
			nextDueAt = lastSendAt + SEND_SPACING_MS;
			return;
		}
		List<OutboxEntry> due = new ArrayList<>();
		for (OutboxEntry entry : entries.values()) {
			if (entry.accountHash == accountHash && entry.nextAttemptAt <= now) {
				due.add(entry);
				if (due.size() >= MAX_BATCH) break;
			}
		}
		if (due.size() >= 2 && now >= batchUnsupportedUntil) {
			attemptBatch(due);
			return;
		}
		if (!due.isEmpty()) {
			attempt(due.get(0), null);
			return;
		}
		recomputeDue();
	}

	/** Backlog drain: one request for up to MAX_BATCH stored payloads, each byte-identical. */
	private void attemptBatch(List<OutboxEntry> batch) {
		inFlight = true;
		lastSendAt = clock.getAsLong();
		StringBuilder json = new StringBuilder("{\"events\":[");
		for (int i = 0; i < batch.size(); i++) {
			if (i > 0) json.append(',');
			json.append(batch.get(i).payloadJson);
			batch.get(i).attempts++;
		}
		json.append("]}");
		try {
			final long session = workerGeneration;
			transport.sendBatch(json.toString(),
				(status, error, retryAfter, body) -> runResult(session, () -> onBatchResult(batch, status, error, retryAfter, body)));
		} catch (Exception e) {
			onBatchResult(batch, 0, e, null, null);
		}
	}

	private void onBatchResult(List<OutboxEntry> batch, int status, Exception error, String retryAfter, String body) {
		long now = clock.getAsLong();
		if (error == null && (status == 404 || status == 405 || status == 501)) {
			// Older relay: no batch endpoint. Not a failed delivery, nothing is lost.
			inFlight = false;
			for (OutboxEntry entry : batch) entry.attempts = Math.max(0, entry.attempts - 1);
			batchUnsupportedUntil = now + BATCH_REPROBE_MS;
			attempt(batch.get(0), null);
			return;
		}
		JsonArray results = error == null && status >= 200 && status < 300 ? parseResults(body) : null;
		if (results == null || results.size() != batch.size()) {
			// Whole request failed (or an unreadable reply): treat each like a failed single send.
			if (error == null && status >= 200 && status < 300) status = 502;
			for (int i = 0; i < batch.size(); i++) {
				inFlight = true;
				onResult(batch.get(i), status, error, retryAfter);
			}
			return;
		}
		for (int i = 0; i < batch.size(); i++) {
			int eventStatus = resultStatus(results.get(i));
			inFlight = true;
			onResult(batch.get(i), eventStatus, null, null);
		}
	}

	/** A malformed per-event reply must never throw and strand the queue in flight. */
	private static int resultStatus(JsonElement row) {
		if (row == null || !row.isJsonObject()) return 502;
		JsonElement status = row.getAsJsonObject().get("status");
		if (status == null || !status.isJsonPrimitive() || !status.getAsJsonPrimitive().isNumber()) return 502;
		try {
			int code = status.getAsBigDecimal().intValueExact();
			return code >= 100 && code <= 599 ? code : 502;
		} catch (ArithmeticException | NumberFormatException invalid) {
			return 502;
		}
	}

	private JsonArray parseResults(String body) {
		if (body == null) return null;
		try {
			JsonObject root = gson.fromJson(body, JsonObject.class);
			JsonObject data = root.has("data") && root.get("data").isJsonObject() ? root.getAsJsonObject("data") : root;
			return data.has("results") && data.get("results").isJsonArray() ? data.getAsJsonArray("results") : null;
		} catch (Exception e) {
			return null;
		}
	}

	private void attempt(OutboxEntry entry, byte[] screenshot) {
		inFlight = true;
		lastSendAt = clock.getAsLong();
		entry.attempts++;
		try {
			final long session = workerGeneration;
			transport.send(entry.payloadJson, screenshot,
				(status, error, retryAfter) -> runResult(session, () -> onResult(entry, status, error, retryAfter)));
		} catch (Exception e) {
			onResult(entry, 0, e, null);
		}
	}

	private void onResult(OutboxEntry entry, int status, Exception error, String retryAfter) {
		inFlight = false;
		long now = clock.getAsLong();
		DeliveryOutcome outcome = DeliveryOutcome.classify(status, error);
		report(status, error);
		switch (outcome) {
			case DELIVERED:
				remove(entry);
				// Backlog: keep draining at the spacing interval.
				nextDueAt = now + SEND_SPACING_MS;
				break;
			case REJECTED:
				log.warn("NightLegion rejected {} event {} with HTTP {}; dropping it", entry.eventType, entry.eventId, status);
				health.recordRejected();
				remove(entry);
				nextDueAt = now + SEND_SPACING_MS;
				break;
			case AUTH_BLOCKED:
				// No point hammering the server with a bad token. Keep everything.
				entry.attempts = Math.max(0, entry.attempts - 1);
				authBlocked = true;
				store.write(entry);
				nextDueAt = Long.MAX_VALUE;
				break;
			case RETRY:
			default:
				if (entry.attempts >= MAX_ATTEMPTS) {
					log.warn("NightLegion outbox: giving up on {} after {} attempts", entry.eventId, entry.attempts);
					remove(entry);
				} else {
					entry.nextAttemptAt = now + delayFor(entry.attempts, retryAfter);
					store.write(entry);
				}
				// One failure means the server is likely down for everyone: do not
				// walk the whole backlog, wait for the earliest due entry.
				recomputeDue();
				break;
		}
		publishPending();
	}

	private void report(int status, Exception error) {
		long now = clock.getAsLong();
		if (DeliveryOutcome.classify(status, error) == DeliveryOutcome.DELIVERED) health.recordSuccess(now);
		else health.recordFailure(now, status, error);
	}

	/** Exponential backoff with ±20% jitter, honouring a sane Retry-After. */
	static long delayFor(int attempts, String retryAfter) {
		long base = BASE_BACKOFF_MS << Math.min(Math.max(attempts - 1, 0), 16);
		long delay = Math.min(MAX_BACKOFF_MS, base);
		double jitter = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
		delay = (long) (delay * jitter);
		if (retryAfter != null) {
			try {
				long seconds = Long.parseLong(retryAfter.trim());
				if (seconds > 0 && seconds <= 3600) delay = Math.max(delay, seconds * 1000);
			} catch (NumberFormatException ignored) {
				// HTTP-date form is not used by this backend.
			}
		}
		return delay;
	}

	private void pruneExpired() {
		long now = clock.getAsLong();
		Iterator<OutboxEntry> it = entries.values().iterator();
		while (it.hasNext()) {
			OutboxEntry entry = it.next();
			if (now - entry.createdAt > MAX_AGE_MS) {
				it.remove();
				store.delete(entry.eventId);
			}
		}
	}

	/** Oldest entries go first when a long outage overfills the queue (count or disk budget). */
	private void enforceCapacity() {
		long stored = 0;
		for (OutboxEntry entry : entries.values()) stored += entry.payloadJson.length();
		if (entries.size() <= MAX_ENTRIES && stored <= MAX_STORED_CHARS) return;
		List<String> overflow = new ArrayList<>();
		Iterator<OutboxEntry> it = entries.values().iterator();
		while ((entries.size() - overflow.size() > MAX_ENTRIES || stored > MAX_STORED_CHARS) && it.hasNext()) {
			OutboxEntry oldest = it.next();
			overflow.add(oldest.eventId);
			stored -= oldest.payloadJson.length();
		}
		for (String id : overflow) {
			entries.remove(id);
			store.delete(id);
		}
		log.warn("NightLegion outbox full: dropped {} oldest event(s)", overflow.size());
	}

	private void remove(OutboxEntry entry) {
		entries.remove(entry.eventId);
		store.delete(entry.eventId);
	}

	private void recomputeDue() {
		if (authBlocked || inFlight) return;
		long earliest = Long.MAX_VALUE;
		for (OutboxEntry entry : entries.values()) earliest = Math.min(earliest, entry.nextAttemptAt);
		nextDueAt = earliest;
	}

	private void publishPending() {
		health.setPending(entries.size());
	}

	private synchronized void runResult(long session, Runnable task) {
		if (session == generation) run(task);
	}

	private synchronized void run(Runnable task) {
		if (!started) return;
		tasks.addLast(task);
		if (!draining) {
			draining = true;
			executor.execute(this::drainTasks);
		}
	}

	private void drainTasks() {
		while (true) {
			Runnable task;
			synchronized (this) {
				task = tasks.pollFirst();
				if (task == null) {
					draining = false;
					return;
				}
			}
			try {
				task.run();
			} catch (Exception e) {
				log.warn("NightLegion outbox task failed", e);
			}
		}
	}

	// ── Test visibility ──────────────────────────────────────────────────
	int size() {
		return entries.size();
	}

	long nextDueAt() {
		return nextDueAt;
	}

	boolean isAuthBlocked() {
		return authBlocked;
	}
}
