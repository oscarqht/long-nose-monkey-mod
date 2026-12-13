package com.longnosemonkey.registry;

import com.longnosemonkey.entity.LongNoseMonkey;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

/** Natural spawning: jungles (all three variants) and mangrove swamps. */
public final class ModSpawns {
	public static final int SPAWN_WEIGHT = 12;
	public static final int MIN_GROUP = 2;
	public static final int MAX_GROUP = 4;

	private ModSpawns() {
	}

	public static void init() {
		// NO_LEAVES: spawn attempts land on the jungle floor, not on the canopy (vanilla leaves only accept
		// ocelots and parrots as spawners, so MOTION_BLOCKING would make dense jungles nearly monkey-free).
		SpawnPlacements.register(
			ModEntities.LONG_NOSE_MONKEY, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, LongNoseMonkey::checkMonkeySpawnRules
		);
		BiomeModifications.addSpawn(
			BiomeSelectors.includeByKey(Biomes.JUNGLE, Biomes.SPARSE_JUNGLE, Biomes.BAMBOO_JUNGLE, Biomes.MANGROVE_SWAMP),
			MobCategory.CREATURE,
			ModEntities.LONG_NOSE_MONKEY,
			SPAWN_WEIGHT,
			MIN_GROUP,
			MAX_GROUP
		);
	}
}
