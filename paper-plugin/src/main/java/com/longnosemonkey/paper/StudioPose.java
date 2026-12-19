package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix4f;

final class StudioPose {
    // Item coordinates are absolute at quarter scale. Compose local rotations
    // parent-first; untracked descendants share the nearest moving display.
    static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, Clip clip, int ticks,
                                            float scale, boolean sitting, float speed) {
        var poses = new HashMap<String, Matrix4f>();
        float t = ticks * spec.tempo();
        var gait = rig.gait(t, spec.swing(), sitting, speed);
        var base = new Matrix4f().scale(4 * scale);
        if (clip == null) base.translate(0, gait.height()/64, 0);
        float phase = clip == null ? 0 : t / (20 * clip.seconds());
        for (var part : spec.parts()) {
            var matrix = poses.getOrDefault(part.parent(), base);
            var track = clip == null ? null : clip.track(part.id());
            float rx = 0, ry = 0, rz = 0;
            if (track != null) {
                rx = track.radians(phase, 0);
                ry = track.radians(phase, 1);
                rz = track.radians(phase, 2);
            } else if (clip == null) {
                switch (part.motion()) {
                    case "leg" -> rx = rig.legAngle(part, gait);
                    case "head" -> ry = (float)Math.sin(t*.08)*.12f;
                    case "tail" -> ry = (float)Math.sin(t*.15)*.25f;
                    case "wing" -> rz = Math.signum(part.at()[0])*(.15f+.06f*(float)Math.sin(t*.1));
                }
            }
            if (rx != 0 || ry != 0 || rz != 0) {
                var pivot = rig.pivot(part.id());
                float x = pivot[0]/64, y = pivot[1]/64, z = pivot[2]/64;
                matrix = new Matrix4f(matrix).translate(x, y, z).rotateZYX(rz, ry, rx).translate(-x, -y, -z);
            }
            poses.put(part.id(), matrix);
        }
        return poses;
    }
}
