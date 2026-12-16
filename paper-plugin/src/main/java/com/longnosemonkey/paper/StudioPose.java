package com.longnosemonkey.paper;

import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix4f;

final class StudioPose {
    // Item coordinates are absolute at quarter scale. Rotate about each original
    // center in parent-first order; rigid children share their parent's matrix.
    static Map<String, Matrix4f> transforms(Spec spec, Clip clip, int ticks, float scale) {
        var poses = new HashMap<String, Matrix4f>();
        var base = new Matrix4f().scale(4 * scale);
        float phase = ticks * spec.tempo() / (20 * clip.seconds());
        for (var part : spec.parts()) {
            var matrix = poses.getOrDefault(part.parent(), base);
            var track = clip.track(part.id());
            if (track != null) {
                float x = part.at()[0]/64, y = part.at()[1]/64, z = part.at()[2]/64;
                matrix = new Matrix4f(matrix).translate(x, y, z)
                        .rotateZYX(track.radians(phase, 2), track.radians(phase, 1), track.radians(phase, 0))
                        .translate(-x, -y, -z);
            }
            poses.put(part.id(), matrix);
        }
        return poses;
    }
}
