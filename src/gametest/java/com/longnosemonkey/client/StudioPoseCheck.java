package com.longnosemonkey.client;

import com.longnosemonkey.CreaturePack.Spec;
import com.longnosemonkey.StudioMob;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.level.CameraRenderState;

public final class StudioPoseCheck {
    public static boolean renders(Minecraft mc, StudioMob mob, Spec spec, boolean baby) {
        var dispatcher = mc.getEntityRenderDispatcher();
        var renderer = (StudioRenderer) dispatcher.getRenderer(mob);
        var state = renderer.createRenderState();
        renderer.extractRenderState(mob, state, 0);
        if (state.isBaby != baby) return false;
        renderer.submit(state, new PoseStack(), new SubmitNodeStorage(), new CameraRenderState());
        var expected = baby ? spec.babyParts() : spec.parts();
        return renderer.getModel().spec.parts().equals(expected);
    }

    public static boolean matches(Spec spec) {
        for (boolean baby : new boolean[]{false, true}) {
            var model = new StudioRenderer.Model(spec, baby);
            var state = new StudioRenderer.State();
            for (var clip : spec.animations()) {
                state.sitting = clip.trigger().equals("sit");
                state.walkAnimationSpeed = clip.trigger().equals("idle") ? 0 : 1;
                for (var track : clip.tracks()) {
                    for (int i = 0; i < track.frames().length; i++) {
                        state.ageInTicks = track.time(i) * 20 * clip.seconds() / spec.tempo();
                        state.playback = new com.longnosemonkey.CreatureEngine.Playback(clip, state.ageInTicks);
                        model.setupAnim(state);
                        var node = model.nodes.get(track.part());
                        if (node == null) continue; // No matching part in this form.
                        int[] frame = track.frames()[i];
                        if (Math.abs(Math.toDegrees(node.xRot)-frame[0]) > .01
                            || Math.abs(Math.toDegrees(node.yRot)-frame[1]) > .01
                            || Math.abs(Math.toDegrees(node.zRot)-frame[2]) > .01) return false;
                    }
                }
            }
        }
        return true;
    }
}
