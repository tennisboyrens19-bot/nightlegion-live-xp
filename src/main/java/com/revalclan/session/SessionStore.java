package com.revalclan.session;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

/**
 * Crash-safe persistence for in-progress sessions in the plugin data directory.
 * File access is restricted to RuneLite's {@link Filepath} API, and every disk
 * operation runs in order on RuneLite's shared executor, never on the game or
 * Swing thread (ported from Reval 2.23.6's session lifecycle work).
 *
 * <p>Writes are coalesced per session: a newer snapshot or a delete replaces a
 * queued one, so a burst of heartbeats costs one write. Completed writes survive
 * a client crash; {@link #flush()} lets a graceful exit wait for queued work.
 */
@Slf4j
@Singleton
public class SessionStore
{
	private static final long MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000;

	private final Gson gson;
	private final Executor executor;
	private volatile Filepath sessionDir;
	// One pending value per session; a delete tombstone supersedes queued snapshots.
	private final Map<String, Optional<PersistedSession>> pending = new LinkedHashMap<>();
	private boolean scheduled;
	private CompletableFuture<Void> flushed = CompletableFuture.completedFuture(null);

	@Inject
	SessionStore(Gson gson, ScheduledExecutorService executor)
	{
		this(gson, (Executor) executor);
	}

	SessionStore(Gson gson, Executor executor)
	{
		this.gson = gson;
		this.executor = executor;
	}

	/**
	 * Called by the plugin during startup with its RuneLite-owned data directory.
	 * The directory itself is created on the disk worker.
	 */
	public void initialize(Filepath pluginDirectory)
	{
		sessionDir = pluginDirectory.joinSegment("sessions");
	}

	/** Persisted shape. {@code summary} stays a JsonObject so numbers survive exactly. */
	public static class PersistedSession
	{
		public long accountHash;
		public String username;
		public int world;
		public List<String> worldFlags;
		/** Membership was proven while this session was recorded — safe to send at startup */
		public boolean member;
		/**
		 * The relay refused this summary with 403 when it was replayed under a
		 * different identity (another character, or before login). It is then
		 * only retried when its own character logs in, where the relay can bind it.
		 */
		public boolean foreignReplayRejected;
		public JsonObject summary;

		public String sessionId()
		{
			try
			{
				return summary.get("sessionId").getAsString();
			}
			catch (Exception e)
			{
				return null;
			}
		}

		public long startedAt()
		{
			try
			{
				return summary.get("startedAt").getAsLong();
			}
			catch (Exception e)
			{
				return 0;
			}
		}
	}

	private Filepath dir() throws IOException
	{
		Filepath d = sessionDir;
		if (d == null)
		{
			throw new IOException("Session store not initialized");
		}
		d.createDirectories();
		return d;
	}

	private Filepath fileFor(String sessionId) throws IOException
	{
		return dir().joinSegment(sessionId + ".json");
	}

	private void update(String id, Optional<PersistedSession> value)
	{
		if (id == null)
		{
			return;
		}
		synchronized (this)
		{
			pending.put(id, value);
		}
		flush();
	}

	/**
	 * Completes once every queued snapshot has been attempted. ClientShutdown
	 * registers this with RuneLite's graceful-exit wait; a hard kill can still
	 * lose work that was queued but not yet written.
	 */
	public CompletableFuture<Void> flush()
	{
		CompletableFuture<Void> result;
		synchronized (this)
		{
			if (scheduled || pending.isEmpty())
			{
				return flushed;
			}
			scheduled = true;
			result = flushed = new CompletableFuture<>();
		}
		try
		{
			executor.execute(() -> drain(result));
		}
		catch (RuntimeException error)
		{
			synchronized (this)
			{
				scheduled = false;
			}
			log.warn("Could not schedule session persistence", error);
			result.completeExceptionally(error);
		}
		return result;
	}

	private void drain(CompletableFuture<Void> result)
	{
		Exception failure = null;
		while (true)
		{
			Map<String, Optional<PersistedSession>> batch;
			synchronized (this)
			{
				if (pending.isEmpty())
				{
					scheduled = false;
					break;
				}
				batch = new LinkedHashMap<>(pending);
				pending.clear();
			}
			for (Map.Entry<String, Optional<PersistedSession>> entry : batch.entrySet())
			{
				try
				{
					if (entry.getValue().isPresent())
					{
						writeNow(entry.getValue().get());
					}
					else
					{
						deleteNow(entry.getKey());
					}
				}
				catch (IOException | RuntimeException error)
				{
					failure = error;
					log.warn("Session persistence failed for {}: {}", entry.getKey(), error.getMessage());
				}
			}
		}
		if (failure == null)
		{
			result.complete(null);
		}
		else
		{
			result.completeExceptionally(failure);
		}
	}

	/** Queue an atomic write (temp file then move, so a crash mid-write never leaves a torn file). */
	public void write(PersistedSession session)
	{
		update(session.sessionId(), Optional.of(session));
	}

	private void writeNow(PersistedSession session) throws IOException
	{
		String id = session.sessionId();
		if (id == null)
		{
			return;
		}
		Filepath target = fileFor(id);
		Filepath tmp = dir().joinSegment(id + ".tmp");
		try
		{
			tmp.write(gson.toJson(session));
			try
			{
				tmp.moveTo(target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (IOException atomicUnsupported)
			{
				tmp.moveTo(target, StandardCopyOption.REPLACE_EXISTING);
			}
		}
		finally
		{
			tmp.deleteIfExists();
		}
	}

	public void delete(String sessionId)
	{
		if (sessionId == null)
		{
			return;
		}
		update(sessionId, Optional.empty());
	}

	private void deleteNow(String sessionId) throws IOException
	{
		fileFor(sessionId).deleteIfExists();
	}

	/**
	 * Every readable persisted session, newest first, read on the disk worker after
	 * queued writes were attempted. One failed write must not hide other saved sessions.
	 */
	public CompletableFuture<List<PersistedSession>> readAll()
	{
		CompletableFuture<List<PersistedSession>> result = new CompletableFuture<>();
		flush().whenComplete((ignored, failure) ->
		{
			try
			{
				executor.execute(() ->
				{
					try
					{
						result.complete(readAllNow());
					}
					catch (RuntimeException error)
					{
						result.completeExceptionally(error);
					}
				});
			}
			catch (RuntimeException error)
			{
				result.completeExceptionally(error);
			}
		});
		return result;
	}

	private List<PersistedSession> readAllNow()
	{
		List<PersistedSession> out = new ArrayList<>();
		List<Filepath> files;
		try (Stream<Filepath> listing = dir().walk(1))
		{
			files = listing.filter(f -> f.isFile() && f.getFileName().endsWith(".json")).collect(Collectors.toList());
		}
		catch (IOException error)
		{
			log.warn("Failed to read persisted sessions: {}", error.getMessage());
			return out;
		}
		long now = System.currentTimeMillis();
		for (Filepath file : files)
		{
			PersistedSession session = null;
			try (Reader reader = file.openReader())
			{
				session = gson.fromJson(reader, PersistedSession.class);
			}
			catch (Exception ignored)
			{
			}
			if (session == null || session.summary == null || session.sessionId() == null
				|| now - session.startedAt() > MAX_AGE_MS)
			{
				try
				{
					file.deleteIfExists();
				}
				catch (IOException e)
				{
					log.warn("Could not remove stale session file {}: {}", file.getFileName(), e.getMessage());
				}
				continue;
			}
			out.add(session);
		}
		out.sort((a, b) -> Long.compare(b.startedAt(), a.startedAt()));
		return out;
	}
}
