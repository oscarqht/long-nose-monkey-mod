package com.longnosemonkey;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import static com.longnosemonkey.CreaturePack.check;

/** Per-entity edge detector and bounded, data-only timeline. All times are server ticks. */
public final class CreatureEvents {
    public record Rule(String on, List<Action> actions, int cooldown) { }
    public record Action(String type, String value, int delay, int ticks) { }
    public record Sample(boolean ground, boolean water, boolean running, double health, boolean target,
                         boolean nearby, boolean night, boolean rain, float yaw, double vertical) { }
    private record Pending(int due, Action action) { }
    private static final Set<String> BUILT_INS = Set.of("prepare", "takeoff", "landing", "turn", "run_start",
        "attack", "hit", "miss", "recovery", "hurt", "low_health", "healed", "death", "fed", "tamed", "petted",
        "commanded", "enemy_spotted", "owner_nearby", "target_lost", "enter_water", "night", "rain");
    static boolean trigger(String name) {
        return BUILT_INS.contains(name) || name.matches("custom_[a-z][a-z0-9_]{0,23}");
    }
    static void validate(List<Rule> rules, Set<String> clips) {
        check(rules.size() <= 32);
        Set<String> names = new HashSet<>();
        for (Rule rule : rules) {
            check(trigger(rule.on) && names.add(rule.on) && rule.cooldown >= 0 && rule.cooldown <= 1200);
            check(!rule.actions.isEmpty() && rule.actions.size() <= 8);
        }
        for (Rule rule : rules) for (Action a : rule.actions) {
            check(a.delay >= 0 && a.delay <= 200);
            if (!a.type.equals("pause")) check(a.ticks == 0);
            check(switch (a.type) {
                case "animation" -> clips.contains(a.value) && trigger(a.value);
                case "sound" -> Set.of("chime", "pop", "jump").contains(a.value);
                case "particle" -> Set.of("snow", "heart", "smoke", "cloud").contains(a.value);
                case "pause" -> a.value == null && a.ticks >= 1 && a.ticks <= 200;
                case "hop" -> a.value == null;
                case "action" -> !rule.on.startsWith("custom_") && a.value.startsWith("custom_") && names.contains(a.value);
                default -> false;
            });
        }
    }

    private final Map<String, Rule> rules = new HashMap<>();
    private final Map<String, Integer> cooldowns = new HashMap<>();
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private final BiConsumer<String, Integer> animate;
    private Sample previous;
    private float heading;
    private int pausedUntil, recoverAt = -1;
    private boolean hop, dead;

    CreatureEvents(List<Rule> definitions, BiConsumer<String, Integer> animate) {
        this.animate = animate;
        for (Rule rule : definitions) rules.put(rule.on, rule);
    }
    void beginAttack(int tick, int end, String clip) {
        // An attack may begin on the very tick the previous recovery ends.
        recover(tick);
        fire("attack", tick, clip == null ? "attack" : clip);
        recoverAt = end;
    }
    public void fire(String name, int tick) { fire(name, tick, name); }
    private void fire(String name, int tick, String clip) {
        if (tick < cooldowns.getOrDefault(name, 0)) return;
        if (name.equals("attack")) recoverAt = tick + 10;
        if (name.equals("death")) {
            pending.clear();
            hop = false;
            dead = true;
        }
        Rule rule = rules.get(name);
        animate.accept(clip, tick);
        if (rule == null) return;
        if (rule.cooldown > 0) cooldowns.put(name, tick + rule.cooldown);
        for (Action a : rule.actions) {
            if (pending.size() >= 64) break;
            pending.add(new Pending(tick + a.delay, a));
        }
    }
    private void recover(int tick) {
        if (recoverAt >= 0 && tick >= recoverAt) {
            recoverAt = -1;
            fire("recovery", tick);
        }
    }
    public void observe(int tick, Sample now) {
        if (dead) return;
        Sample was = previous;
        previous = now;
        recover(tick);
        if (was == null) heading = now.yaw;
        if (now.target && (was == null || !was.target)) fire("enemy_spotted", tick);
        if (now.nearby && (was == null || !was.nearby)) fire("owner_nearby", tick);
        if (now.night && (was == null || !was.night)) fire("night", tick);
        if (now.rain && (was == null || !was.rain)) fire("rain", tick);
        if (now.water && (was == null || !was.water)) fire("enter_water", tick);
        if (now.running && (was == null || !was.running)) fire("run_start", tick);
        if (now.health < .3 && (was == null || was.health >= .3)) fire("low_health", tick);
        if (was == null) return;
        if (was.target && !now.target) fire("target_lost", tick);
        if (now.health > was.health) fire("healed", tick);
        if (Math.abs(Math.IEEEremainder(now.yaw - heading, 360)) >= 60) {
            heading = now.yaw;
            fire("turn", tick);
        }
        if (!was.water && !now.water) {
            if (was.ground && !now.ground && now.vertical > 0) fire("takeoff", tick);
            if (!was.ground && now.ground) fire("landing", tick);
        }
    }
    public void drain(int tick, Consumer<Action> effect) {
        // Named actions are leaf sequences; a second pass runs their immediate steps this tick.
        for (int pass = 0; pass < 2; pass++) {
            for (int n = pending.size(); n > 0; n--) {
                var item = pending.remove();
                if (item.due > tick) { pending.add(item); continue; }
                Action a = item.action;
                switch (a.type) {
                    case "action" -> fire(a.value, tick);
                    case "animation" -> animate.accept(a.value, tick);
                    case "pause" -> pausedUntil = Math.max(pausedUntil, tick + a.ticks);
                    case "hop" -> hop = true;
                    default -> effect.accept(a);
                }
            }
        }
    }
    public boolean paused(int tick) { return tick < pausedUntil; }
    public boolean hopRequested() { return hop; }
    void clearHop() { hop = false; }
}
