package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Clip;
import com.longnosemonkey.CreaturePack.Spec;
import java.util.List;
import java.util.Map;
import static com.longnosemonkey.CreaturePack.check;

/** Platform-independent policy. The adapters supply native navigation and collision. */
public record CreatureEngine(Movement movement, Physics physics, Combat combat, Behavior behavior, List<Phase> phases, List<CreatureEvents.Rule> events,
                             Map<String, Double> personality, List<CreatureBrain.Rule> rules,
                             List<CreatureCombat.Attack> attacks, List<CreatureCombat.Projectile> projectiles) {
    static final CreatureEngine DEFAULT = new CreatureEngine(null, null, null, null, List.of(), List.of(), null, null, null, null);
    public record Movement(String type, Double jumpHeight, Double hopInterval, Double distance,
                           Double preparation, Double recovery, Double airSteering, Boolean avoidObstacles,
                           Double altitude, Boolean combatOnly) {
        public Movement {
            switch (type) {
                case "hop", "hop_only" -> {
                    check(altitude == null && combatOnly == null);
                    check(jumpHeight != null && jumpHeight >= .25 && jumpHeight <= 4);
                    check(hopInterval != null && hopInterval >= .2 && hopInterval <= 10);
                    if (distance == null) distance = 2.0;
                    if (preparation == null) preparation = .15;
                    if (recovery == null) recovery = .2;
                    if (airSteering == null) airSteering = 0.0;
                    if (avoidObstacles == null) avoidObstacles = true;
                    check(distance >= .25 && distance <= 6 && preparation >= 0 && preparation <= 3);
                    check(recovery >= 0 && recovery <= 5 && airSteering >= 0 && airSteering <= 1);
                }
                case "fly", "hover", "swim", "amphibious", "climb" -> {
                    check(jumpHeight == null && hopInterval == null && distance == null && preparation == null
                        && recovery == null && airSteering == null && avoidObstacles == null);
                    if (type.equals("fly") || type.equals("hover")) {
                        if (altitude == null) altitude = type.equals("fly") ? 3.0 : 1.0;
                        check(altitude >= .5 && altitude <= 12);
                    } else check(altitude == null && combatOnly == null);
                }
                default -> throw new IllegalArgumentException("Invalid movement type");
            }
        }
        public boolean exclusive() { return type.equals("hop_only"); }
        public boolean aquatic() { return type.equals("swim") || type.equals("amphibious"); }
    }
    public boolean hopOnly() { return movement != null && movement.exclusive(); }
    public boolean spatial() { return movement != null && movement.jumpHeight == null; }
    public boolean aquatic() { return movement != null && movement.aquatic(); }
    public boolean floats() {
        return !spatial() || movement.type.equals("climb") || Boolean.TRUE.equals(movement.combatOnly);
    }
    public boolean fitCollision() { return physics == null || physics.fitCollision == null ? spatial() : physics.fitCollision; }
    public record Physics(Boolean fallDamage, Boolean fitCollision, Double stepHeight) { }
    public record Combat(Double damage) { }
    public record Behavior(Boolean followOwner, Boolean wander, String treeSeeking, Integer maxClimbHeight,
                           Integer canopyTicks, Boolean carryOffspring) {
        public static final Behavior MONKEY = new Behavior(true, true, "both", 16, 160, true);
        public Behavior {
            if (treeSeeking == null) check(maxClimbHeight == null && canopyTicks == null);
            else {
                check(List.of("idle", "danger", "both").contains(treeSeeking));
                if (maxClimbHeight == null) maxClimbHeight = 16;
                if (canopyTicks == null) canopyTicks = 160;
                check(maxClimbHeight >= 2 && maxClimbHeight <= 24 && canopyTicks >= 20 && canopyTicks <= 1200);
            }
        }
        public boolean carries() { return Boolean.TRUE.equals(carryOffspring); }
    }
    public boolean trees() { return behavior != null && behavior.treeSeeking != null; }
    public record Phase(double belowHealth, double speed, Double damage) { }

    public boolean directed() { return spatial() || !personality.isEmpty() || !rules.isEmpty() || !attacks.isEmpty(); }
    public CreatureEngine {
        check(movement == null || behavior == null || behavior.treeSeeking == null);
        personality = personality == null ? Map.of() : Map.copyOf(personality);
        personality.forEach((k,v) -> check(CreatureBrain.TRAITS.contains(k) && v >= 0 && v <= 1));
        rules = rules == null ? List.of() : List.copyOf(rules);
        attacks = attacks == null ? List.of() : List.copyOf(attacks);
        projectiles = projectiles == null ? List.of() : List.copyOf(projectiles);
        check(rules.size() <= 16 && attacks.size() <= 12 && projectiles.size() <= 8);
        events = events == null ? List.of() : List.copyOf(events);
        if (physics != null) {
            check(physics.fallDamage != null);
            if (physics.stepHeight != null) check(physics.stepHeight >= 0 && physics.stepHeight <= 2);
        }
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
        public final MovementController motion;
        public final SpatialMotion spatial;
        public final CreatureEvents events;
        // A tree grip uses the existing climb pose, then idle while resting in the crown.
        public boolean gripping, resting;
        public int pose() { return gripping && !resting ? SpatialMotion.CLIMB : spatial == null ? 0 : spatial.pose(); }
        private int sequence;
        private Clip reaction;
        private int started;

        public Controller(Spec spec) {
            this.spec = spec;
            events = new CreatureEvents(spec.engine().events, this::react);
            spatial = spec.engine().spatial() ? new SpatialMotion(spec.engine().movement) : null;
            motion = new MovementController(spatial == null ? spec.engine().movement : null, events);
        }
        public void react(String trigger, int tick) {
            if (trigger.equals("takeoff") && reaction != null && reaction.trigger().equals("prepare")) reaction = null;
            Clip clip = spec.clip(trigger);
            if (clip == null) return;
            if (active(tick) && !trigger.equals("death")) {
                if (reaction.trigger().equals("death")) return;
                if (reaction.trigger().equals("hurt") && !trigger.equals("hurt")) return;
            }
            reaction = clip;
            started = tick;
            sequence = (sequence + 1) & 65535;
        }
        public State state(int tick, boolean sitting, boolean airborne, float speed, double health) {
            boolean active = active(tick);
            if (resting) airborne = false;
            int movement = sitting ? 3 : resting ? 0 : pose() != 0 ? pose()
                : airborne ? 4 : spec.engine().hopOnly() ? 0 : speed > .65f ? 2 : speed > .04f ? 1 : 0;
            return new State(active ? spec.animations().indexOf(reaction) + 1 : 0, sequence,
                active ? tick - started : 0, movement, phaseNumber(health), airborne);
        }
        private int phaseNumber(double health) {
            var phase = spec.engine().phase(health);
            return phase == null ? 0 : spec.engine().phases.indexOf(phase) + 1;
        }
        public void sync(int action, int elapsed, int tick) {
            reaction = action > 0 && action <= spec.animations().size() ? spec.animations().get(action - 1) : null;
            started = tick - elapsed;
        }
        private boolean active(float ticks) {
            return reaction != null && (ticks - started) * spec.tempo() < 20 * reaction.seconds();
        }
        public Playback playback(float ticks, boolean sitting, boolean airborne, boolean moving, boolean running) {
            if (spec.engine().hopOnly()) moving = false;
            if (resting) airborne = moving = running = false;
            int pose = sitting ? 0 : pose();
            if (active(ticks)) return new Playback(reaction, ticks - started, pose);
            Clip clip = switch (pose) {
                case SpatialMotion.FLIGHT -> spec.clip("fly");
                case SpatialMotion.SWIM -> spec.clip("swim");
                case SpatialMotion.CLIMB -> spec.clip("climb");
                default -> null;
            };
            if (pose != 0) {
                moving = pose != SpatialMotion.FLIGHT;
                running = false;
            }
            if (clip == null && (pose == 0 || pose == SpatialMotion.FLIGHT))
                clip = sitting ? spec.clip("sit") : airborne || pose == SpatialMotion.FLIGHT ? spec.clip("airborne") : null;
            if (!sitting && clip == null && moving && running) clip = spec.clip("run");
            if (clip == null) clip = spec.clip(sitting, moving);
            return new Playback(clip, ticks, pose);
        }
    }
    // Wire IDs: action is the one-based clip index, movement = idle/walk/run/sit/airborne/fly/swim/climb.
    public record State(int action, int sequence, int elapsed, int movement, int phase, boolean airborne) { }
    public record Playback(Clip clip, float ticks, int pose) {
        public Playback(Clip clip, float ticks) { this(clip, ticks, 0); }
    }
}
