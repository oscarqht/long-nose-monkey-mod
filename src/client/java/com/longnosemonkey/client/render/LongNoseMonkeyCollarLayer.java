package com.longnosemonkey.client.render;

import com.longnosemonkey.LongNoseMonkeyMod;
import com.longnosemonkey.client.model.LongNoseMonkeyModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.DyeColor;

/** Draws the white, code-generated collar texture over the monkey, tinted with the collar's dye colour. */
public class LongNoseMonkeyCollarLayer extends RenderLayer<LongNoseMonkeyRenderState, LongNoseMonkeyModel> {
	public static final Identifier COLLAR_TEXTURE = LongNoseMonkeyMod.id("textures/entity/long_nose_monkey_collar.png");

	public LongNoseMonkeyCollarLayer(final RenderLayerParent<LongNoseMonkeyRenderState, LongNoseMonkeyModel> renderer) {
		super(renderer);
	}

	@Override
	public void submit(
		final PoseStack poseStack,
		final SubmitNodeCollector submitNodeCollector,
		final int lightCoords,
		final LongNoseMonkeyRenderState state,
		final float yRot,
		final float xRot
	) {
		DyeColor collarColor = state.collarColor;
		if (collarColor != null && !state.isInvisible) {
			submitNodeCollector.order(1)
				.submitModel(
					this.getParentModel(), state, poseStack, RenderTypes.entityCutout(COLLAR_TEXTURE), lightCoords, OverlayTexture.NO_OVERLAY,
					collarColor.getTextureDiffuseColor(), null, state.outlineColor
				);
		}
	}
}
