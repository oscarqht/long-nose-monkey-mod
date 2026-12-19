package com.longnosemonkey;

import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix4f;

public final class CreaturePose {
    // Item coordinates are absolute at quarter scale. Compose local rotations
    // parent-first; untracked descendants share the nearest moving display.
    public static Map<String, Matrix4f> transforms(Spec spec, CreatureRig rig, Clip clip, int ticks,
                                            float scale, boolean sitting, float speed, float clipTicks, int pose) {
        var poses = new HashMap<String, Matrix4f>();
        float t = ticks * spec.tempo();
        var gait = rig.gait(t, spec.swing(), sitting, SpatialMotion.gaitSpeed(pose, speed));
        float wave = (float)Math.toRadians(spec.swing() * Math.sin(t*.35));
        var base = new Matrix4f().scale(4 * scale);
        float phase = clip == null ? 0 : clipTicks * spec.tempo() / (20 * clip.seconds());
        base.translate(0, (clip == null || clip.usesGaitHeight(spec) ? gait.height() : clip.lift(phase))/64, 0);
        for (var part : spec.parts()) {
            var matrix = poses.getOrDefault(part.parent(), base);
            var track = clip == null ? null : clip.track(part.id());
            float rx = 0, ry = 0, rz = 0;
            if (track != null) {
                rx = track.radians(phase, 0);
                ry = track.radians(phase, 1);
                rz = track.radians(phase, 2);
            } else if (clip == null || clip.overlay()) {
                switch (part.motion()) {
                    case "leg" -> rx = rig.legAngle(part, gait);
                    case "head" -> ry = (float)Math.sin(t*.08)*.12f;
                    case "tail" -> ry = pose == SpatialMotion.SWIM ? wave : (float)Math.sin(t*.15)*.25f;
                    case "wing" -> rz = Math.signum(part.at()[0]) * (pose == SpatialMotion.FLIGHT
                        ? wave : .15f+.06f*(float)Math.sin(t*.1));
                }
            }
            boolean rootTrack = part.parent() == null && track != null;
            if (rx != 0 || ry != 0 || rz != 0 || rootTrack) {
                var pivot = rig.pivot(part.id());
                float x = pivot[0]/64, y = pivot[1]/64, z = pivot[2]/64;
                matrix = new Matrix4f(matrix).translate(x, y, z);
                if (rootTrack) matrix.translate(track.offset(phase, 0)/64, track.offset(phase, 1)/64,
                        track.offset(phase, 2)/64).scale(track.scale(phase));
                matrix.rotateZYX(rz, ry, rx).translate(-x, -y, -z);
            }
            poses.put(part.id(), matrix);
        }
        return poses;
    }

    public static org.joml.Vector3d origin(Spec spec, String part, CreatureEngine.Playback play, int tick, float scale, float yaw) {
        var poses = transforms(spec, new CreatureRig(spec), play.clip(), tick, scale, false, 0, play.ticks(), play.pose());
        var at = spec.parts().stream().filter(p -> p.id().equals(part)).findFirst().orElseThrow().at();
        var point = poses.get(part).transformPosition(new org.joml.Vector3f(at[0], at[1], at[2]).div(64));
        return new org.joml.Vector3d(point).rotateY(-Math.toRadians(yaw));
    }
}
