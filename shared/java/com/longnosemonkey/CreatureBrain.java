package com.longnosemonkey;

import java.util.*;
import com.longnosemonkey.CreaturePack.Spec;
import static com.longnosemonkey.CreaturePack.check;

/** Per-creature decision memory. No references to either server API. */
public final class CreatureBrain<T> {
    static final Set<String> TRAITS = Set.of("curiosity", "aggression", "courage", "loyalty", "sociability", "playfulness", "territoriality");
    public record Rule(String when, String action, int priority, Double belowHealth, String item,
                       Double distance, Boolean tamed, int cooldown, Integer duration) {
        public Rule {
            check(Set.of("health_below", "owner_attacked", "approaching", "player_holds", "hostile_near", "attacked", "player_near", "tamed", "always").contains(when));
            check(Set.of("flee", "defend", "approach", "attack", "follow", "wander", "play", "idle").contains(action));
            check(when.equals("health_below") == (belowHealth != null) && (belowHealth == null || belowHealth >= .01 && belowHealth <= 1));
            check(when.equals("player_holds") == (item != null) && (item == null || item.matches("[a-z][a-z0-9_]{0,30}")));
            if (distance == null) distance = 12.;
            if (duration == null) duration = 10;
            check(distance >= .5 && distance <= 32 && priority >= 0 && priority <= 100);
            check(cooldown >= 0 && cooldown <= 1200 && duration >= 1 && duration <= 200);
        }
    }
    public record Contact<T>(T entity, String kind, double distance, String item, boolean approaching, double fromHome) { }
    public record Decision<T>(String action, T focus) {
        public boolean fighting() { return action.equals("attack") || action.equals("defend"); }
    }
    private final Spec spec;
    private final Map<Rule,Integer> ready = new IdentityHashMap<>();
    private Rule active;
    private int until;
    private Decision<T> held;
    public CreatureBrain(Spec spec) { this.spec = spec; }

    void release() { active = null; held = null; }
    public Decision<T> decide(int tick, double hp, boolean tamed, T owner, double ownerDistance,
                              T attacker, T ownerAttacker, List<Contact<T>> nearby) {
        var e = spec.engine();
        var traits = e.personality();
        boolean passive = spec.temperament().equals("Passive");
        Contact<T> player = null, monster = null, friend = null;
        for (var c : nearby) {
            if (c.kind.equals("player") && (player == null || c.distance < player.distance)) player = c;
            if (c.kind.equals("monster") && (monster == null || c.distance < monster.distance)) monster = c;
            if (c.kind.equals("friend") && (friend == null || c.distance < friend.distance)) friend = c;
        }
        T threat = attacker != null ? attacker : monster != null ? monster.entity : player == null ? null : player.entity;
        if (tick >= until || active != null && active.tamed != null && active.tamed != tamed) release();
        Rule best = active;
        Decision<T> choice = held;
        for (Rule r : e.rules()) {
            if (best != null && best.priority >= r.priority || tick < ready.getOrDefault(r, 0) || r.tamed != null && r.tamed != tamed) continue;
            T focus = threat;
            switch (r.when) {
                case "health_below" -> { if (hp >= r.belowHealth) continue; }
                case "tamed" -> { if (!tamed) continue; }
                case "owner_attacked" -> { if (ownerAttacker == null) continue; focus = ownerAttacker; }
                case "attacked" -> { if (attacker == null) continue; focus = attacker; }
                case "hostile_near" -> { if (monster == null || monster.distance > r.distance) continue; focus = monster.entity; }
                case "player_near", "player_holds", "approaching" -> {
                    var found = nearby.stream().filter(c -> c.kind.equals("player") && c.distance <= r.distance
                        && (r.item == null || r.item.equals(c.item)) && (!r.when.equals("approaching") || c.approaching))
                        .min(Comparator.comparingDouble(Contact::distance)).orElse(null);
                    if (found == null) continue;
                    focus = found.entity;
                }
            }
            if (r.action.equals("follow")) focus = owner;
            if (r.action.equals("defend")) focus = ownerAttacker;
            if ((r.action.equals("approach") || r.action.equals("flee")) && focus == null) continue;
            if (Set.of("idle", "wander", "play").contains(r.action)) focus = null;
            var candidate = new Decision<>(r.action, focus);
            if (candidate.fighting() && (passive || focus == null) || r.action.equals("follow") && owner == null) continue;
            best = r;
            choice = candidate;
        }
        if (best != null) {
            if (best != active) {
                active = best;
                held = choice;
                until = tick + best.duration;
                ready.put(best, until + best.cooldown);
            }
            return choice;
        }
        double loyalty = traits.getOrDefault("loyalty", 0.);
        if (threat != null && hp < (1 - traits.getOrDefault("courage", 1.)) * .5) return new Decision<>("flee", threat);
        if (!passive) {
            if (ownerAttacker != null && loyalty >= .5) return new Decision<>("defend", ownerAttacker);
            if (attacker != null) return new Decision<>("attack", attacker);
            if (!tamed && player != null && (player.distance <= traits.getOrDefault("aggression", spec.temperament().equals("Hostile") ? .75 : 0.) * 16
                || player.fromHome < traits.getOrDefault("territoriality", 0.) * 12)) return new Decision<>("attack", player.entity);
        }
        if (e.follows() && owner != null && ownerDistance > 6 - 4 * loyalty) return new Decision<>("follow", owner);
        if (player != null && player.distance < 12 * traits.getOrDefault("curiosity", 0.)) return new Decision<>("approach", player.entity);
        if (friend != null && friend.distance < 12 * traits.getOrDefault("sociability", 0.)) return new Decision<>("approach", friend.entity);
        if (tick % 100 < 40 * traits.getOrDefault("playfulness", 0.)) return new Decision<>("play", null);
        return new Decision<>(e.wanders() ? "wander" : "idle", null);
    }
}
