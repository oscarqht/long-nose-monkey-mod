package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Part;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.HashMap;
import java.util.Map;

/** Rest-space joints, in model units. Keep in sync with studio/src/rig.ts. */
public final class CreatureRig {
    private final Map<String, float[]> pivots = new HashMap<>();
    private final Map<String, Leg> legs = new HashMap<>();
    private record Leg(float stride, float tuck) {}
    private final float drop;

    public CreatureRig(Spec spec) {
        var parts = new HashMap<String, Part>();
        var root = spec.parts().getFirst();
        float lower = Float.POSITIVE_INFINITY;
        for (Part p : spec.parts()) {
            var parent = parts.get(p.parent());
            parts.put(p.id(), p);
            var pivot = joint(p, parent);
            pivots.put(p.id(), pivot);
            if (!p.motion().equals("leg") || parent != null && parent.motion().equals("leg")) continue;
            int side = p.at()[0] < root.at()[0] ? -1 : 1;
            int end = p.at()[2] > root.at()[2] ? 1 : -1;
            legs.put(p.id(), new Leg(side * end, end * 68));
            float reach = pivot[1] - p.at()[1] + p.size()[1]/2f;
            lower = Math.min(lower, Math.max(.12f*reach, .625f*reach - .464f*p.size()[2]));
        }
        drop = legs.isEmpty() ? 0 : lower;
    }

    private static float[] joint(Part p, Part parent) {
        if (parent == null) return p.at();
        float[] pivot = new float[3];
        for (int i = 0; i < 3; i++) {
            float a = p.at()[i], b = parent.at()[i], r = p.size()[i]/2f, s = parent.size()[i]/2f;
            float lo = Math.max(a-r, b-s), hi = Math.min(a+r, b+s);
            if (lo > hi + 1e-5f) return p.at();
            pivot[i] = (lo+hi)/2;
            if (hi-lo < 1e-5f) pivot[i] += Math.signum(b-a)*.125f;
        }
        return pivot;
    }

    public float[] pivot(String id) { return pivots.get(id); }

    public record Gait(boolean sitting, float height, float swing) {}

    public Gait gait(float ticks, float amplitude, boolean sitting, float speed) {
        float fast = Math.clamp((speed-.5f)*2, 0f, 1f);
        float wave = (float)Math.sin(ticks*.35);
        float height = sitting ? -drop : speed > .02f ? (.28f+.2f*fast)*wave*wave : .08f*(float)Math.sin(ticks*.1);
        float swing = speed > .02f ? wave*Math.min(85, amplitude*(1+.3f*fast)) : 0;
        return new Gait(sitting, height, swing);
    }

    public float legAngle(Part p, Gait gait) {
        var leg = legs.get(p.id());
        return leg == null ? 0 : (float)Math.toRadians(gait.sitting ? leg.tuck : gait.swing*leg.stride);
    }
}
