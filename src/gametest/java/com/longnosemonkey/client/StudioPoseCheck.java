package com.longnosemonkey.client;

import com.longnosemonkey.CreaturePack.Spec;

public final class StudioPoseCheck {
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
