package com.longnosemonkey.paper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe index of monkey UUIDs and their collar state, read by the Geyser bridge on network
 * threads. It is persisted so that, after a restart, Geyser already knows which wolves are monkeys
 * before their chunks load (no race between entity tracking and plugin events).
 *
 * <p>Collar state: 0 = wild (no collar), 1..16 = tamed with dye id (state - 1).
 */
public final class MonkeyRegistry {
	private final Map<UUID, Integer> monkeys = new ConcurrentHashMap<>();
	private final Path file;
	private volatile boolean dirty;

	public MonkeyRegistry(final Path file) {
		this.file = file;
	}

	public void load() throws IOException {
		if (!Files.exists(this.file)) {
			return;
		}
		for (String line : Files.readAllLines(this.file, StandardCharsets.UTF_8)) {
			String[] parts = line.trim().split("\\s+");
			if (parts.length == 0 || parts[0].isEmpty() || parts[0].startsWith("#")) {
				continue;
			}
			try {
				this.monkeys.put(UUID.fromString(parts[0]), parts.length > 1 ? Integer.parseInt(parts[1]) : 0);
			} catch (IllegalArgumentException ignored) {
				// skip malformed lines
			}
		}
	}

	public void saveIfDirty() throws IOException {
		if (!this.dirty) {
			return;
		}
		this.dirty = false;
		List<String> lines = new ArrayList<>();
		lines.add("# Long-Nose Monkey index (uuid collar-state). Regenerated automatically; safe to delete.");
		this.monkeys.forEach((uuid, collar) -> lines.add(uuid + " " + collar));
		Files.createDirectories(this.file.getParent());
		Path tmp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
		Files.write(tmp, lines, StandardCharsets.UTF_8);
		Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** @return true when the collar state changed (or the monkey is new). */
	public boolean put(final UUID uuid, final int collarState) {
		Integer old = this.monkeys.put(uuid, collarState);
		if (old == null || old != collarState) {
			this.dirty = true;
			return true;
		}
		return false;
	}

	public void remove(final UUID uuid) {
		if (this.monkeys.remove(uuid) != null) {
			this.dirty = true;
		}
	}

	public boolean contains(final UUID uuid) {
		return uuid != null && this.monkeys.containsKey(uuid);
	}

	public int collarState(final UUID uuid) {
		return this.monkeys.getOrDefault(uuid, 0);
	}

	public int size() {
		return this.monkeys.size();
	}
}
