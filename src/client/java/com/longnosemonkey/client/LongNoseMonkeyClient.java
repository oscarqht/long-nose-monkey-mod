package com.longnosemonkey.client;

import com.longnosemonkey.client.model.LongNoseMonkeyModel;
import com.longnosemonkey.client.render.LongNoseMonkeyRenderer;
import com.longnosemonkey.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;

public class LongNoseMonkeyClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		StudioRenderer.init();
		ModelLayerRegistry.registerModelLayer(LongNoseMonkeyModelLayers.ADULT, LongNoseMonkeyModel::createBodyLayer);
		ModelLayerRegistry.registerModelLayer(LongNoseMonkeyModelLayers.BABY, LongNoseMonkeyModel::createBabyLayer);
		EntityRendererRegistry.register(ModEntities.LONG_NOSE_MONKEY, LongNoseMonkeyRenderer::new);
	}
}
