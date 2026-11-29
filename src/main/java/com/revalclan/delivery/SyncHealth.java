package com.revalclan.delivery;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Connection state shown in the side panel: last successful exchange, the
 * current problem (if any) and how many events are waiting. Written from HTTP
 * and outbox threads; listeners are called on the writer's thread and must hop
 * to the EDT themselves.
 */
@Slf4j
@Singleton
public class SyncHealth {
	public enum State { NOT_LINKED, CONNECTING, CONNECTED, RETRYING, AUTH_FAILED }

	/** Immutable view for rendering. */
	public static final class Snapshot {
		public final State state;
		public final long lastSuccessAt;
		public final long lastFailureAt;
		public final String message;
		public final int pending;
		public final int rejected;

		Snapshot(State state, long lastSuccessAt, long lastFailureAt, String message, int pending, int rejected) {
			this.state = state;
			this.lastSuccessAt = lastSuccessAt;
			this.lastFailureAt = lastFailureAt;
			this.message = message;
			this.pending = pending;
			this.rejected = rejected;
		}
	}

	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private State state = State.CONNECTING;
	private long lastSuccessAt;
	private long lastFailureAt;
	private String message = "Waiting for first sync";
	private int pending;
	private int rejected;

	public synchronized Snapshot snapshot() {
		return new Snapshot(state, lastSuccessAt, lastFailureAt, message, pending, rejected);
	}

	public void addListener(Runnable listener) {
		listeners.add(listener);
	}

	public void removeListener(Runnable listener) {
		listeners.remove(listener);
	}

	/** Any authenticated exchange (send, panel fetch) that the server accepted. */
	public void recordSuccess(long now) {
		synchronized (this) {
			lastSuccessAt = now;
			state = State.CONNECTED;
			message = "Connected";
		}
		fire();
	}

	public void recordFailure(long now, int status, Exception error) {
		DeliveryOutcome outcome = DeliveryOutcome.classify(status, error);
		// A per-event rejection (e.g. a stale replay refused with 403) says nothing
		// about the connection: the outbox counts it via recordRejected().
		if (outcome == DeliveryOutcome.REJECTED) return;
		synchronized (this) {
			lastFailureAt = now;
			message = DeliveryOutcome.describe(status, error);
			if (outcome == DeliveryOutcome.AUTH_BLOCKED) {
				state = error != null ? State.NOT_LINKED : State.AUTH_FAILED;
			} else if (outcome == DeliveryOutcome.RETRY) {
				state = State.RETRYING;
			}
		}
		fire();
	}

	public void recordRejected() {
		synchronized (this) {
			rejected++;
		}
		fire();
	}

	public void setPending(int count) {
		boolean changed;
		synchronized (this) {
			changed = pending != count;
			pending = count;
		}
		if (changed) fire();
	}

	/** Token changed: forget the old verdict until the next exchange says otherwise. */
	public void reset() {
		synchronized (this) {
			state = State.CONNECTING;
			message = "Connecting";
			rejected = 0;
		}
		fire();
	}

	private void fire() {
		for (Runnable listener : listeners) {
			try {
				listener.run();
			} catch (Exception e) {
				log.debug("Sync health listener failed", e);
			}
		}
	}
}
