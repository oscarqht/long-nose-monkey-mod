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
        brain = new CreatureBrain<>(spec);
        combat = new CreatureCombat<>(spec, controller);
    }
    protected abstract Vector3d position(T entity);
    protected abstract boolean valid(T entity);
    protected abstract boolean enemy(T entity);
    protected abstract boolean visible(T entity);
    protected abstract String kind(T entity);
    protected abstract String heldItem(T entity);
    protected abstract Collection<T> nearby(Vector3d center, double radius);
    protected abstract void go(Vector3d destination, double speed);
    protected abstract void stop();
    protected abstract void target(T entity);
    protected abstract boolean damage(T entity, Attack attack);
    protected abstract boolean clear(Vector3d from, Vector3d to);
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
            var current = new HashMap<T,Double>();
            for (T t : nearby(here, 32)) {
                if (t == self || !valid(t)) continue;
                String type = kind(t);
                if (type.equals("other") || type.equals("player") && (t == owner || !enemy(t))) continue;
                var at = position(t);
                double distance = at.distance(here);
                if (distance > 32) continue;
                current.put(t, distance);
                contacts.add(new CreatureBrain.Contact<>(t, type, distance, heldItem(t),
                    lastDistance.getOrDefault(t, distance) - distance > .85, at.distance(home)));
            }
            lastDistance.clear();
            lastDistance.putAll(current);
            scanAt = tick + 5;
        }
        var next = resting ? new CreatureBrain.Decision<T>("idle", null) : brain.decide(tick, hp, tamed, owner,
            owner == null ? 0 : position(owner).distance(here), allowed(attacker) ? attacker : null,
            owner != null && allowed(ownerAttacker) ? ownerAttacker : null, contacts);
        T focus = next.focus() != null && valid(next.focus()) ? next.focus() : null;
        T victim = next.fighting() && allowed(focus) ? focus : null;
        target(victim);
        double distance = focus == null ? 0 : position(focus).distance(here);
        boolean busy = combat.step(this, tick, hp, victim, distance, victim == null ? "" : kind(victim), victim != null && visible(victim));
        if (!next.equals(last)) { stop(); routeAt = tick; last = next; }
        if (resting || controller.events.paused(tick) || busy && victim != null) { stop(); routeAt = tick; return; }
        if (tick < routeAt) return;
        routeAt = tick + 5;
        switch (next.action()) {
            case "attack", "defend", "follow", "approach" -> {
                if (focus == null || next.fighting() && victim == null || distance <= (next.fighting() ? 1 : 2)) stop();
                else go(position(focus), 1.1);
            }
            case "flee" -> {
                if (focus != null && distance > .01) go(new Vector3d(here).add(here.sub(position(focus)).normalize(7)), 1.35);
                else stop();
            }
            case "wander", "play" -> {
                boolean play = next.action().equals("play");
                double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                go(here.add(6 * Math.cos(angle), 0, 6 * Math.sin(angle)), play ? 1.35 : .8);
                routeAt = tick + (play ? 12 : 60);
            }
            // Changes to idle already stopped the engine route. Do not cancel an external path repeatedly.
            default -> { }
        }
    }
}
