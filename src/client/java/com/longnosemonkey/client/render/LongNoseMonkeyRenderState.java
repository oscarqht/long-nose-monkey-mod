package com.longnosemonkey.client.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.item.DyeColor;
import org.jspecify.annotations.Nullable;

public class LongNoseMonkeyRenderState extends LivingEntityRenderState {
	public boolean isSitting;
	/** Only set for tamed monkeys (wild ones have no collar). */
	public @Nullable DyeColor collarColor;
}
