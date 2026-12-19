package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.Map;
import org.joml.Matrix4f;

final class StudioPose {
    // Item coordinates are absolute at quarter scale. Compose local rotations
    // parent-first; untracked descendants share the nearest moving display.
    static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, Clip clip, int ticks,
                                            float scale, boolean sitting, float speed) {
        return transforms(spec, rig, clip, ticks, scale, sitting, speed, ticks);
    }
    static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, Clip clip, int ticks,
                                            float scale, boolean sitting, float speed, float clipTicks) {
        return com.longnosemonkey.CreaturePose.transforms(spec, rig, clip, ticks, scale, sitting, speed, clipTicks);
    }
}
