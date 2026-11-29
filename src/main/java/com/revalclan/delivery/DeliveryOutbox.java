package com.revalclan.delivery;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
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
 * Every disk and queue operation runs on one private executor thread, so the
 * queue needs no locks and never touches the game thread.</p>
 */
@Slf4j
@Singleton
public class DeliveryOutbox {
	/** Sender seam: WebhookService in production, a fake in tests. */
	public interface Transport {
		/** Async. Must invoke {@code done} exactly once with an HTTP status or an error. */
		void send(String payloadJson, byte[] screenshot, Callback done);
	}

	public interface Callback {
		void done(int status, Exception error, String retryAfter);
	}

	static final long BASE_BACKOFF_MS = 5_000;
	static final long MAX_BACKOFF_MS = 10 * 60_000;
	static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
	static final int MAX_ATTEMPTS = 60;
	static final int MAX_ENTRIES = 500;
	/** Minimum gap between two sends while draining a backlog (simple client-side rate limit). */
	static final long SEND_SPACING_MS = 400;

	private final Gson gson;
	private final OutboxStore store;
	private final SyncHealth health;
	private Transport transport;
	private LongSupplier clock = System::currentTimeMillis;
	private ExecutorService executor;

	// ── Executor-confined state ──────────────────────────────────────────
	private final Map<String, OutboxEntry> entries = new LinkedHashMap<>();
	private boolean inFlight;
	private long lastSendAt;

	// ── Read from the client thread, written on the executor ─────────────
	private volatile long nextDueAt = Long.MAX_VALUE;
	private volatile boolean authBlocked;
	private volatile boolean started;

	@Inject
	public DeliveryOutbox(Gson gson, SyncHealth health) {
		this.gson = gson;
		this.health = health;
		this.store = new OutboxStore(gson);
	}

	/** Test seam. */
	void setClock(LongSupplier clock) {
		this.clock = clock;
	}

	/** Test seam: run work inline instead of on a background thread. */
	void setExecutor(ExecutorService executor) {
		this.executor = executor;
	}

	public void useTransport(Transport transport) {
		this.transport = transport;
	}

	/** Plugin startUp: load whatever a previous run left behind. */
	public void start(Filepath pluginDirectory) {
		if (executor == null || executor.isShutdown()) {
			executor = Executors.newSingleThreadExecutor(r -> {
				Thread thread = new Thread(r, "NightLegion-Outbox");
				thread.setDaemon(true);
				return thread;
			});
		}
		started = true;
		run(() -> {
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
	public void stop() {
		started = false;
		ExecutorService current = executor;
		executor = null;
		if (current != null) {
			current.shutdown();
			try {
				current.awaitTermination(2, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		// Entries stay on disk; start() reloads them on the next executor.
		nextDueAt = Long.MAX_VALUE;
	}

	/**
	 * Client thread. Stamps an idempotency id, freezes the payload and hands
	 * it to the outbox. Returns the id, or null when the outbox is not running
	 * (the caller then falls back to a one-shot send).
	 */
	public String submit(String eventType, long accountHash, Map<String, Object> data, byte[] screenshot) {
		if (!started || transport == null || accountHash == 0 || accountHash == -1) return null;
		String eventId = UUID.randomUUID().toString();
		data.put("eventId", eventId);
		String json = gson.toJson(data);
		long now = clock.getAsLong();
		OutboxEntry entry = new OutboxEntry(eventId, eventType, accountHash, now, json);
		run(() -> {
			if (!store.isInitialized()) {
				// Disk unavailable: behave like the old client, a single attempt.
				transport.send(json, screenshot, (status, error, retryAfter) -> report(status, error));
				return;
			}
			entries.put(eventId, entry);
			store.write(entry);
			enforceCapacity();
			publishPending();
			// The first attempt carries the screenshot; retries are text only.
			if (!authBlocked && !inFlight) attempt(entry, screenshot);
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
		if (inFlight || authBlocked) return;
		long now = clock.getAsLong();
		pruneExpired();
		if (now - lastSendAt < SEND_SPACING_MS) {
			nextDueAt = lastSendAt + SEND_SPACING_MS;
			return;
		}
		for (OutboxEntry entry : entries.values()) {
			if (entry.accountHash == accountHash && entry.nextAttemptAt <= now) {
				attempt(entry, null);
				return;
			}
		}
		recomputeDue();
	}

	private void attempt(OutboxEntry entry, byte[] screenshot) {
		inFlight = true;
		lastSendAt = clock.getAsLong();
		entry.attempts++;
		try {
			transport.send(entry.payloadJson, screenshot,
				(status, error, retryAfter) -> run(() -> onResult(entry, status, error, retryAfter)));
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

	/** Oldest entries go first when a long outage overfills the queue. */
	private void enforceCapacity() {
		if (entries.size() <= MAX_ENTRIES) return;
		List<String> overflow = new ArrayList<>();
		Iterator<String> it = entries.keySet().iterator();
		while (entries.size() - overflow.size() > MAX_ENTRIES && it.hasNext()) overflow.add(it.next());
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

	private void run(Runnable task) {
		ExecutorService current = executor;
		if (current == null || current.isShutdown()) return;
		try {
			current.execute(() -> {
				try {
					task.run();
				} catch (Exception e) {
					log.warn("NightLegion outbox task failed", e);
				}
			});
		} catch (Exception rejected) {
			// Shutting down: the persisted files replay on the next start.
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
