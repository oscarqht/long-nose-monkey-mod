package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.List;
import static com.longnosemonkey.CreaturePack.check;

/** Platform-independent policy. The adapters supply native navigation and collision. */
public record CreatureEngine(Movement movement, Physics physics, Combat combat, Behavior behavior, List<Phase> phases) {
    static final CreatureEngine DEFAULT = new CreatureEngine(null, null, null, null, List.of());
    public record Movement(String type, double jumpHeight, double hopInterval) { }
    public record Physics(Boolean fallDamage) { }
    public record Combat(Double damage) { }
    public record Behavior(Boolean followOwner, Boolean wander) { }
    public record Phase(double belowHealth, double speed, Double damage) { }

    public CreatureEngine {
        if (movement != null) {
            check("hop".equals(movement.type) && movement.jumpHeight >= .25 && movement.jumpHeight <= 4);
            check(movement.hopInterval >= .2 && movement.hopInterval <= 10);
        }
        if (physics != null) check(physics.fallDamage != null);
        if (combat != null) check(combat.damage != null && combat.damage >= 0 && combat.damage <= 100);
        phases = phases == null ? List.of() : List.copyOf(phases);
        check(phases.isEmpty() || (combat != null && phases.size() <= 4));
        double previous = 1;
        for (var p : phases) {
            check(p.belowHealth >= .01 && p.belowHealth <= .99 && p.belowHealth < previous);
            check(p.speed >= .05 && p.speed <= .6 && p.damage != null && p.damage >= 0 && p.damage <= 100);
            previous = p.belowHealth;
        }
    }
    public boolean follows() { return behavior == null || !Boolean.FALSE.equals(behavior.followOwner); }
    public boolean wanders() { return behavior == null || !Boolean.FALSE.equals(behavior.wander); }
    public boolean fallDamage() { return physics == null || physics.fallDamage; }
    public Phase phase(double healthFraction) {
        for (int i = phases.size()-1; i >= 0; i--) {
            if (healthFraction < phases.get(i).belowHealth) return phases.get(i);
        }
        return null;
    }

    // Vanilla air: move, subtract gravity, then apply drag. Solve for the target apex.
    static double launchSpeed(double height) {
        double low = 0, high = 1;
        for (int i = 0; i < 24; i++) {
            double mid = (low + high) / 2, apex = 0;
            for (double v = mid; v > 0; v = (v - .08) * .98) apex += v;
            if (apex < height) low = mid;
            else high = mid;
        }
        return high;
    }

    /** Per-entity state, never stored on the shared species or renderer. */
    public static final class Controller {
        private final Spec spec;
        private final double impulse;
        private int nextHop;
        private Clip reaction;
        private int started;

        public Controller(Spec spec) {
            this.spec = spec;
            var motion = spec.engine().movement;
            impulse = motion == null ? 0 : launchSpeed(motion.jumpHeight);
        }
        public double hop(int tick, boolean grounded, boolean navigating, boolean blocked) {
            if (impulse == 0 || blocked || !grounded || !navigating || tick < nextHop) return 0;
            nextHop = tick + (int)Math.ceil(20 * spec.engine().movement.hopInterval);
            return impulse;
        }
        public void react(String trigger, int tick) {
            Clip clip = spec.clip(trigger);
            if (clip == null || (trigger.equals("attack") && active(tick) && reaction.trigger().equals("hurt"))) return;
            reaction = clip;
            started = tick;
        }
        private boolean active(float ticks) {
            return reaction != null && (ticks - started) * spec.tempo() < 20 * reaction.seconds();
        }
        public Playback playback(float ticks, boolean sitting, boolean airborne, boolean moving, boolean running) {
            if (active(ticks)) return new Playback(reaction, ticks - started);
            Clip clip = sitting ? spec.clip("sit") : airborne ? spec.clip("airborne") : null;
            if (!sitting && clip == null && moving && running) clip = spec.clip("run");
            if (clip == null) clip = spec.clip(sitting, moving);
            return new Playback(clip, ticks);
        }
    }
    public record Playback(Clip clip, float ticks) { }
}
