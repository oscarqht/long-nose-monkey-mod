package com.longnosemonkey.client.render;

import com.longnosemonkey.LongNoseMonkeyMod;
import com.longnosemonkey.client.LongNoseMonkeyModelLayers;
import com.longnosemonkey.client.model.LongNoseMonkeyModel;
import com.longnosemonkey.entity.LongNoseMonkey;
import net.minecraft.client.renderer.entity.AgeableMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.Identifier;

public class LongNoseMonkeyRenderer extends AgeableMobRenderer<LongNoseMonkey, LongNoseMonkeyRenderState, LongNoseMonkeyModel> {
	public static final Identifier TEXTURE = LongNoseMonkeyMod.id("textures/entity/long_nose_monkey.png");

	public LongNoseMonkeyRenderer(final EntityRendererProvider.Context context) {
		super(
			context,
			new LongNoseMonkeyModel(context.bakeLayer(LongNoseMonkeyModelLayers.ADULT)),
			new LongNoseMonkeyModel(context.bakeLayer(LongNoseMonkeyModelLayers.BABY)),
			0.45F
		);
		this.addLayer(new LongNoseMonkeyCollarLayer(this));
	}

	@Override
	public Identifier getTextureLocation(final LongNoseMonkeyRenderState state) {
		return TEXTURE;
	}

	@Override
	public LongNoseMonkeyRenderState createRenderState() {
		return new LongNoseMonkeyRenderState();
	}

	@Override
	public void extractRenderState(final LongNoseMonkey entity, final LongNoseMonkeyRenderState state, final float partialTicks) {
		super.extractRenderState(entity, state, partialTicks);
		state.isSitting = entity.isInSittingPose();
		state.collarColor = entity.isTame() ? entity.getCollarColor() : null;
	}
}
