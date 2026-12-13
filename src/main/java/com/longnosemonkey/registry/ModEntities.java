package com.longnosemonkey.registry;

import com.longnosemonkey.LongNoseMonkeyMod;
import com.longnosemonkey.entity.LongNoseMonkey;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
	public static final ResourceKey<EntityType<?>> LONG_NOSE_MONKEY_KEY = ResourceKey.create(Registries.ENTITY_TYPE, LongNoseMonkeyMod.id("long_nose_monkey"));

	public static final EntityType<LongNoseMonkey> LONG_NOSE_MONKEY = Registry.register(
		BuiltInRegistries.ENTITY_TYPE,
		LONG_NOSE_MONKEY_KEY,
		EntityType.Builder.of(LongNoseMonkey::new, MobCategory.CREATURE)
			.sized(0.7F, 1.0F)
			.eyeHeight(0.85F)
			.clientTrackingRange(10)
			.build(LONG_NOSE_MONKEY_KEY)
	);

	private ModEntities() {
	}

	public static void init() {
		FabricDefaultAttributeRegistry.register(LONG_NOSE_MONKEY, LongNoseMonkey.createAttributes());
	}
}
