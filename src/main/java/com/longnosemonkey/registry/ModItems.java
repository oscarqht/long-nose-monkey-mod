package com.longnosemonkey.registry;

import com.longnosemonkey.LongNoseMonkeyMod;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;

public final class ModItems {
	public static final ResourceKey<Item> LONG_NOSE_MONKEY_SPAWN_EGG_KEY = ResourceKey.create(Registries.ITEM, LongNoseMonkeyMod.id("long_nose_monkey_spawn_egg"));

	public static final Item LONG_NOSE_MONKEY_SPAWN_EGG = Registry.register(
		BuiltInRegistries.ITEM,
		LONG_NOSE_MONKEY_SPAWN_EGG_KEY,
		new SpawnEggItem(new Item.Properties().spawnEgg(ModEntities.LONG_NOSE_MONKEY).setId(LONG_NOSE_MONKEY_SPAWN_EGG_KEY))
	);

	private ModItems() {
	}

	public static void init() {
		// Spawn eggs are sorted alphabetically in vanilla; "long_nose_monkey" sits right after "llama".
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
			.register(output -> output.insertAfter(Items.LLAMA_SPAWN_EGG, LONG_NOSE_MONKEY_SPAWN_EGG));
	}
}
