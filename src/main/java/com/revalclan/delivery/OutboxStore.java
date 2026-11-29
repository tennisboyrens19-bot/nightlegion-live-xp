package com.revalclan.delivery;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

/**
 * Crash-safe event files under the plugin data directory. Same rules as
 * SessionStore: RuneLite's {@link Filepath} API only, atomic temp-then-move
 * writes, unreadable files removed. Only ever touched from the outbox executor.
 */
@Slf4j
final class OutboxStore {
	static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

	private final Gson gson;
	private Filepath dir;

	OutboxStore(Gson gson) {
		this.gson = gson;
	}

	void initialize(Filepath pluginDirectory) throws IOException {
		dir = pluginDirectory.joinSegment("outbox");
		dir.createDirectories();
	}

	boolean isInitialized() {
		return dir != null;
	}

	boolean write(OutboxEntry entry) {
		if (dir == null || !entry.isValid()) return false;
		Filepath target = dir.joinSegment(entry.eventId + ".json");
		Filepath tmp = dir.joinSegment(entry.eventId + ".tmp");
		try {
			tmp.write(gson.toJson(entry));
			try {
				tmp.moveTo(target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicUnsupported) {
				tmp.moveTo(target, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException e) {
			log.warn("NightLegion outbox: could not persist {}: {}", entry.eventId, e.getMessage());
			return false;
		}
	}

	void delete(String eventId) {
		if (dir == null || eventId == null || !SAFE_ID.matcher(eventId).matches()) return;
		try {
			dir.joinSegment(eventId + ".json").deleteIfExists();
		} catch (IOException e) {
			log.warn("NightLegion outbox: could not delete {}: {}", eventId, e.getMessage());
		}
	}

	/** Every readable entry, oldest first. Torn temp files and unreadable entries are removed. */
	List<OutboxEntry> readAll() {
		List<OutboxEntry> out = new ArrayList<>();
		if (dir == null) return out;
		try (Stream<Filepath> files = dir.walk(1)) {
			files.filter(Filepath::isFile).forEach(file -> {
				String name = file.getFileName();
				if (name.endsWith(".tmp")) {
					quietDelete(file);
				} else if (name.endsWith(".json")) {
					OutboxEntry entry = read(file);
					if (entry == null || !entry.isValid() || !name.equals(entry.eventId + ".json")) {
						quietDelete(file);
					} else {
						out.add(entry);
					}
				}
			});
		} catch (IOException e) {
			log.warn("NightLegion outbox: could not list entries: {}", e.getMessage());
		}
		out.sort(Comparator.comparingLong((OutboxEntry e) -> e.createdAt).thenComparing(e -> e.eventId));
		return out;
	}

	private OutboxEntry read(Filepath file) {
		try (var reader = file.openReader()) {
			return gson.fromJson(reader, OutboxEntry.class);
		} catch (Exception e) {
			return null;
		}
	}

	private static void quietDelete(Filepath file) {
		try {
			file.deleteIfExists();
		} catch (IOException ignored) {
		}
	}
}
