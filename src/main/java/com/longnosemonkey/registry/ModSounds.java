package com.longnosemonkey.registry;

import com.longnosemonkey.LongNoseMonkeyMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Sound events backed by the code-synthesized .ogg files listed in assets/longnosemonkey/sounds.json. */
public final class ModSounds {
	public static final SoundEvent MONKEY_AMBIENT = register("entity.long_nose_monkey.ambient");
	public static final SoundEvent MONKEY_HURT = register("entity.long_nose_monkey.hurt");
	public static final SoundEvent MONKEY_DEATH = register("entity.long_nose_monkey.death");
	public static final SoundEvent MONKEY_EAT = register("entity.long_nose_monkey.eat");

	private ModSounds() {
	}

	private static SoundEvent register(final String name) {
		Identifier id = LongNoseMonkeyMod.id(name);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	public static void init() {
	}
}
