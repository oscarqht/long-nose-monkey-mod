package com.longnosemonkey;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.longnosemonkey.registry.ModEntities;
import com.longnosemonkey.registry.ModItems;
import com.longnosemonkey.registry.ModSounds;
import com.longnosemonkey.registry.ModSpawns;

public class LongNoseMonkeyMod implements ModInitializer {
	public static final String MOD_ID = "longnosemonkey";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		ModSounds.init();
		ModEntities.init();
		ModItems.init();
		ModSpawns.init();
		StudioMob.init();
		LOGGER.info("Long-Nose Monkey loaded");
	}
}
