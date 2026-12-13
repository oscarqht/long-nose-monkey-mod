package com.longnosemonkey.paper;

import com.longnosemonkey.paper.geyser.GeyserBridge;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Decides who sees what.
 *
 * <ul>
 *   <li>Java players with the monkey resource pack loaded ("rig viewers"): the wolf is hidden and
 *       the item-display rig (+ interaction hitbox) is shown.</li>
 *   <li>Bedrock players: the wolf is shown, as the custom Bedrock entity (via Geyser).</li>
 *   <li>Java players without the pack (MCAI bots and camera on loopback, or before the pack has
 *       loaded): the plain wolf is shown, never the untextured rig.</li>
 * </ul>
 * Rig entities are spawned hidden by default and shown per player.
 */
public final class Viewers {
	private final Plugin plugin;
	private final GeyserBridge geyser;
	private final Set<UUID> rigViewers = ConcurrentHashMap.newKeySet();

	public Viewers(final Plugin plugin, final GeyserBridge geyser) {
		this.plugin = plugin;
		this.geyser = geyser;
	}

	public boolean isBedrock(final Player player) {
		if (this.geyser != null) {
			try {
				if (this.geyser.isBedrockPlayer(player.getUniqueId())) {
					return true;
				}
			} catch (RuntimeException | LinkageError ignored) {
				// Geyser not ready yet; fall back to the Floodgate UUID format below.
			}
		}
		// Floodgate UUIDs are 00000000-0000-0000-xxxx-xxxxxxxxxxxx.
		return player.getUniqueId().getMostSignificantBits() == 0L;
	}

	public boolean isRigViewer(final Player player) {
		return this.rigViewers.contains(player.getUniqueId());
	}

	public boolean hasRigViewers() {
		return !this.rigViewers.isEmpty();
	}

	public void forEachRigViewer(final Consumer<Player> action) {
		for (UUID uuid : this.rigViewers) {
			Player p = Bukkit.getPlayer(uuid);
			if (p != null) {
				action.accept(p);
			}
		}
	}

	/** Called when a Java player's monkey pack finished loading. */
	public void addRigViewer(final Player player, final Iterable<? extends Entity> wolves, final Iterable<? extends Entity> rigEntities) {
		if (isBedrock(player) || !this.rigViewers.add(player.getUniqueId())) {
			return;
		}
		for (Entity wolf : wolves) {
			player.hideEntity(this.plugin, wolf);
		}
		for (Entity e : rigEntities) {
			player.showEntity(this.plugin, e);
		}
	}

	public void removeRigViewer(final Player player) {
		this.rigViewers.remove(player.getUniqueId());
	}

	/** Apply visibility for a newly loaded/spawned monkey and its rig. */
	public void applyNew(final Entity wolf, final Iterable<? extends Entity> rigEntities) {
		forEachRigViewer(p -> {
			if (wolf != null) {
				p.hideEntity(this.plugin, wolf);
			}
			for (Entity e : rigEntities) {
				p.showEntity(this.plugin, e);
			}
		});
	}
}
