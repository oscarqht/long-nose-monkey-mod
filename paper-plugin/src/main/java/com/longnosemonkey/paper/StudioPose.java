package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Playback;
import com.longnosemonkey.CreaturePose;
import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.Map;
import org.joml.Matrix4f;

final class StudioPose {
    static Matrix4f displayMatrix(Matrix4f pose) {
        // Java rotates the item 180° about Y before applying the display transform.
        // Cancel it in item space, without rotating joint pivots or mutating shared poses.
        return new Matrix4f(pose).rotateY((float) Math.PI);
    }

    // Item coordinates are absolute at quarter scale. Compose local rotations
    // parent-first; untracked descendants share the nearest moving display.
    static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, Clip clip, int ticks,
                                            float scale, boolean sitting, float speed) {
        return CreaturePose.transforms(spec, rig, clip, ticks, scale, sitting, speed, ticks, 0);
    }
    static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, int ticks, float scale,
                                            boolean sitting, float speed, Playback play) {
        return CreaturePose.transforms(spec, rig, play.clip(), ticks, scale, sitting, speed, play.ticks(), play.pose());
    }
}
