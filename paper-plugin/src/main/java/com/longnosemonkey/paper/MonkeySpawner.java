package com.longnosemonkey.paper;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.plugin.Plugin;

/**
 * Natural spawning in jungles and mangrove swamps: groups of 2-4 on the ground (never on the leaf
 * canopy), in newly generated chunks and occasionally (capped) in loaded chunks around players.
 */
public final class MonkeySpawner implements Listener {
	private static final Set<Material> EXTRA_GROUND = Set.of(Material.MUD, Material.MUDDY_MANGROVE_ROOTS, Material.MANGROVE_ROOTS,
		Material.PODZOL, Material.COARSE_DIRT, Material.MOSS_BLOCK);
	private final Plugin plugin;
	private final MonkeyService service;
	private final Random random = new Random();
	private final boolean enabled;
	private final Set<NamespacedKey> biomes = new HashSet<>();
	private final int groupMin, groupMax;
	private final double chunkChance;
	private final boolean periodic;
	private final double playerChance;
	private final int minDistance, maxDistance, maxNearby;
	private final double nearbyRadius;
	final int interval;
	private Tag<Material> animalsSpawnableOn;

	public MonkeySpawner(final Plugin plugin, final MonkeyService service, final ConfigurationSection c) {
		this.plugin = plugin;
		this.service = service;
		this.enabled = c.getBoolean("enabled", true);
		for (String b : c.getStringList("biomes")) {
			NamespacedKey key = NamespacedKey.fromString(b);
			if (key != null) {
				this.biomes.add(key);
			}
		}
		this.groupMin = Math.max(1, c.getInt("group-min", 2));
		this.groupMax = Math.max(this.groupMin, c.getInt("group-max", 4));
		this.chunkChance = c.getDouble("new-chunk-chance", 0.02);
		this.periodic = c.getBoolean("periodic.enabled", true);
		this.interval = Math.max(20, c.getInt("periodic.interval-ticks", 400));
		this.playerChance = c.getDouble("periodic.chance-per-player", 0.1);
		this.minDistance = c.getInt("periodic.min-distance", 24);
		this.maxDistance = Math.max(this.minDistance + 1, c.getInt("periodic.max-distance", 64));
		this.maxNearby = c.getInt("periodic.max-nearby", 6);
		this.nearbyRadius = c.getDouble("periodic.nearby-radius", 48);
		this.animalsSpawnableOn = Bukkit.getTag(Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft("animals_spawnable_on"), Material.class);
	}

	private boolean spawningAllowed(final World world) {
		return this.enabled && !Boolean.FALSE.equals(world.getGameRuleValue(GameRules.SPAWN_MOBS));
	}

	@EventHandler
	public void onChunkLoad(final ChunkLoadEvent event) {
		if (!event.isNewChunk() || !spawningAllowed(event.getWorld()) || this.random.nextDouble() >= this.chunkChance) {
			return;
		}
		Chunk chunk = event.getChunk();
		int x = (chunk.getX() << 4) + this.random.nextInt(16);
		int z = (chunk.getZ() << 4) + this.random.nextInt(16);
		World world = event.getWorld();
		Bukkit.getScheduler().runTask(this.plugin, () -> {
			if (world.isChunkLoaded(chunk.getX(), chunk.getZ())) {
				spawnGroup(world, x, z, CreatureSpawnEvent.SpawnReason.NATURAL);
			}
		});
	}

	/** Runs every {@code interval} ticks. */
	public void periodicTick() {
		if (!this.periodic) {
			return;
		}
		for (Player player : Bukkit.getOnlinePlayers()) {
			World world = player.getWorld();
			if (player.getGameMode() == GameMode.SPECTATOR || !spawningAllowed(world) || this.random.nextDouble() >= this.playerChance) {
				continue;
			}
			double angle = this.random.nextDouble() * Math.PI * 2;
			double dist = this.minDistance + this.random.nextDouble() * (this.maxDistance - this.minDistance);
			int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
			int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
			if (!world.isChunkLoaded(x >> 4, z >> 4)) {
				continue;
			}
			Location center = new Location(world, x, player.getY(), z);
			int nearby = world.getNearbyEntitiesByType(Wolf.class, center, this.nearbyRadius, MonkeyService::isMonkey).size();
			if (nearby < this.maxNearby) {
				spawnGroup(world, x, z, CreatureSpawnEvent.SpawnReason.NATURAL);
			}
		}
	}

	/** @return number of monkeys spawned */
	public int spawnGroup(final World world, final int x, final int z, final CreatureSpawnEvent.SpawnReason reason) {
		Location first = groundSpot(world, x, z);
		if (first == null || !this.biomes.contains(world.getBiome(first).getKey())) {
			return 0;
		}
		int size = this.groupMin + this.random.nextInt(this.groupMax - this.groupMin + 1);
		int spawned = 0;
		for (int i = 0; i < size; i++) {
			for (int attempt = 0; attempt < 4; attempt++) {
				int sx = x + this.random.nextInt(6) - this.random.nextInt(6);
				int sz = z + this.random.nextInt(6) - this.random.nextInt(6);
				Location spot = groundSpot(world, sx, sz);
				if (spot != null && this.biomes.contains(world.getBiome(spot).getKey())) {
					spot.setYaw(this.random.nextFloat() * 360.0F);
					this.service.spawn(spot, reason, false, null);
					spawned++;
					break;
				}
			}
		}
		if (spawned > 0) {
			this.plugin.getLogger().fine("Spawned " + spawned + " monkeys at " + x + "," + z + " (" + reason + ")");
		}
		return spawned;
	}

	/** Top of the ground ignoring leaves (MOTION_BLOCKING_NO_LEAVES), on a valid block, bright enough. */
	Location groundSpot(final World world, final int x, final int z) {
		if (!world.isChunkLoaded(x >> 4, z >> 4)) {
			return null;
		}
		int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
		Block ground = world.getBlockAt(x, y, z);
		Block feet = ground.getRelative(0, 1, 0);
		Block head = ground.getRelative(0, 2, 0);
		if (!isSpawnableOn(ground.getType()) || !feet.isPassable() || feet.isLiquid() || !head.isPassable() || head.isLiquid()) {
			return null;
		}
		if (Math.max(feet.getLightFromSky(), feet.getLightFromBlocks()) <= 8) {
			return null;
		}
		return feet.getLocation().add(0.5, 0, 0.5);
	}

	private boolean isSpawnableOn(final Material m) {
		return EXTRA_GROUND.contains(m) || m == Material.GRASS_BLOCK || this.animalsSpawnableOn != null && this.animalsSpawnableOn.isTagged(m);
	}

	public List<NamespacedKey> biomes() {
		return List.copyOf(this.biomes);
	}
}
