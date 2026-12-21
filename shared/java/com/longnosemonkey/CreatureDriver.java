package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Spec;
import com.longnosemonkey.CreatureCombat.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3d;

/** World adapters provide sensing, pathfinding, ray casts and damage, never AI goals. */
public abstract class CreatureDriver<T> implements CreatureCombat.World<T> {
    protected final T self;
    protected final Spec spec;
    protected final CreatureEngine.Controller controller;
    private final CreatureBrain<T> brain;
    private final CreatureCombat<T> combat;
    private final boolean playersOnly, checkItem, checkApproach;
    private final Map<T,Double> lastDistance = new HashMap<>();
    private List<CreatureBrain.Contact<T>> contacts = List.of();
    private Vector3d home;
    private Object world;
    protected abstract Object worldId();
    private int scanAt, routeAt;
    private CreatureBrain.Decision<T> last;
    protected CreatureDriver(T self, Spec spec, CreatureEngine.Controller controller) {
        this.self = self;
        this.spec = spec;
        this.controller = controller;
        // Avoid scanning the entire herd for player-only rules. Generic threat
        // decisions (including low courage) still need monsters, as do area hits.
        var engine = spec.engine();
        playersOnly = engine.personality().getOrDefault("sociability", 0.) == 0
            && engine.personality().getOrDefault("courage", 1.) == 1
            && engine.rules().stream().allMatch(r -> switch (r.when()) {
                case "player_near", "player_holds", "approaching", "attacked", "owner_attacked" -> true;
                case "always", "tamed", "health_below" -> !Set.of("flee", "attack", "approach").contains(r.action());
                default -> false;
            });
        checkItem = engine.rules().stream().anyMatch(r -> r.item() != null);
        checkApproach = engine.rules().stream().anyMatch(r -> r.when().equals("approaching"));
        brain = new CreatureBrain<>(spec);
        combat = new CreatureCombat<>(spec, controller);
    }
    protected abstract Vector3d position(T entity);
    protected abstract boolean valid(T entity);
    protected abstract boolean enemy(T entity);
    protected abstract boolean visible(T entity);
    protected abstract String kind(T entity);
    protected abstract String heldItem(T entity);
    protected Collection<? extends T> players(Vector3d center, double radius) { return nearby(center, radius); }
    protected abstract Collection<T> nearby(Vector3d center, double radius);
    protected abstract void go(Vector3d destination, double speed);
    protected abstract void stop();
    protected abstract void target(T entity);
    protected abstract boolean damage(T entity, Attack attack);
    protected abstract boolean clear(Vector3d from, Vector3d to);
    protected boolean inWater() { return false; }
    private void route(Vector3d to, double pace) {
        var spatial = controller.spatial;
        if (spatial != null) spatial.route(to, pace);
        if (spatial == null || spatial.nativePath()) go(to, pace);
    }
    private void halt() {
        if (controller.spatial != null) controller.spatial.route(null, 1);
        stop();
    }
    private boolean allowed(T t) { return t != null && valid(t) && enemy(t); }
    @Override public boolean impact(Attack a, Contact<T> hit) {
        boolean success = allowed(hit.victim()) && damage(hit.victim(), a);
        if (a.radius() > 0) for (T t : nearby(hit.point(), a.radius())) {
            if (t == hit.victim() || !allowed(t)) continue;
            var center = aim(t);
            if (center != null && center.distance(hit.point()) <= a.radius() && clear(hit.point(), center)) success |= damage(t, a);
        }
        return success;
    }
    public void step(int tick, double hp, boolean resting, boolean tamed, T owner, T attacker, T ownerAttacker) {
        var here = position(self);
        Object currentWorld = worldId();
        if (!Objects.equals(world, currentWorld)) {
            world = currentWorld;
            combat.leaveWorld();
            lastDistance.clear();
            home = new Vector3d(here);
            scanAt = tick;
            last = null;
            brain.release();
        }
        if (resting || last != null && last.focus() != null && (!valid(last.focus()) || last.fighting() && !enemy(last.focus()))) {
            brain.release();
            scanAt = tick;
        }
        if (owner != null && !valid(owner)) owner = null;
        if (!resting && tick >= scanAt) {
            contacts = new ArrayList<>();
            var current = checkApproach ? new HashMap<T,Double>() : null;
            for (T t : playersOnly ? players(here, 32) : nearby(here, 32)) {
                if (t == self || !valid(t)) continue;
                String type = kind(t);
                if (type.equals("other") || type.equals("player") && (t == owner || !enemy(t))) continue;
                var at = position(t);
                double distance = at.distance(here);
                if (distance > 32) continue;
                if (checkApproach && type.equals("player")) current.put(t, distance);
                contacts.add(new CreatureBrain.Contact<>(t, type, distance, checkItem ? heldItem(t) : "",
                    checkApproach && lastDistance.getOrDefault(t, distance) - distance > .85, at.distance(home)));
            }
            lastDistance.clear();
            if (checkApproach) lastDistance.putAll(current);
            scanAt = tick + 5;
        }
        var next = resting ? new CreatureBrain.Decision<T>("idle", null) : brain.decide(tick, hp, tamed, owner,
            owner == null ? 0 : position(owner).distance(here), allowed(attacker) ? attacker : null,
            owner != null && allowed(ownerAttacker) ? ownerAttacker : null, contacts);
        T focus = next.focus() != null && valid(next.focus()) ? next.focus() : null;
        T victim = next.fighting() && allowed(focus) ? focus : null;
        target(victim);
        var spatial = controller.spatial;
        if (spatial != null && spatial.environment(inWater(), victim != null)) {
            halt();
            routeAt = tick;
        }
        double distance = focus == null ? 0 : position(focus).distance(here);
        boolean busy = combat.step(this, tick, hp, victim, distance, victim == null ? "" : kind(victim), victim != null && visible(victim));
        if (!next.equals(last)) { halt(); routeAt = tick; last = next; }
        if (resting || controller.events.paused(tick) || busy && victim != null) { halt(); routeAt = tick; return; }
        if (tick < routeAt) return;
        routeAt = tick + 5;
        switch (next.action()) {
            case "attack", "defend", "follow", "approach" -> {
                if (focus == null || next.fighting() && victim == null || distance <= (next.fighting() ? 1 : 2)) halt();
                else route(position(focus), 1.1);
            }
            case "flee" -> {
                if (focus != null && distance > .01) route(new Vector3d(here).add(here.sub(position(focus)).normalize(7)), 1.35);
                else halt();
            }
            case "wander", "play" -> {
                boolean play = next.action().equals("play");
                double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                double dy = spec.engine().aquatic() && inWater() ? ThreadLocalRandom.current().nextDouble(-2, 2) : 0;
                route(here.add(6 * Math.cos(angle), dy, 6 * Math.sin(angle)), play ? 1.35 : .8);
                routeAt = tick + (play ? 12 : 60);
            }
            // Changes to idle already stopped the engine route. Do not cancel an external path repeatedly.
            default -> { }
        }
    }
}
