package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Spec;
import java.util.*;
import org.joml.Vector3d;
import static com.longnosemonkey.CreaturePack.check;

/** Server tick clock. Clips are outputs, never the authority for hits. */
public final class CreatureCombat<T> {
    public record Attack(String id, double damage, double range, double minRange, int cooldown,
                         int windup, int recovery, int priority, String target, Integer phase,
                         String animation, String projectile, double knockback, double radius,
                         String effect, Integer effectTicks) {
        public Attack {
            check(id.matches("[a-z][a-z0-9_]{0,30}") && damage >= 0 && damage <= 100);
            check(range >= .5 && range <= 32 && minRange >= 0 && minRange < range);
            check(windup >= 0 && windup <= 200 && recovery >= 0 && recovery <= 200 && cooldown >= 1 && cooldown <= 1200);
            check(priority >= 0 && priority <= 100 && knockback >= 0 && knockback <= 3 && radius >= 0 && radius <= 6);
            if (target == null) target = "any";
            check(Set.of("any", "player", "monster").contains(target));
            check(effect == null || Set.of("slow", "poison", "weakness").contains(effect));
            check(effectTicks == null || effect != null && effectTicks > 0 && effectTicks <= 400);
            if (effect != null && effectTicks == null) effectTicks = 60;
        }
        boolean eligible(double distance, String kind, int band) {
            return distance >= minRange && distance <= range && (phase == null || phase == band)
                && (target.equals("any") || target.equals(kind));
        }
    }
    public record Projectile(String id, String trajectory, double speed, Double gravity, int lifetime,
                             String origin, String appearance, String trail, String sound) {
        public Projectile {
            check(id.matches("[a-z][a-z0-9_]{0,30}") && Set.of("straight", "ballistic", "homing").contains(trajectory));
            if (gravity == null) gravity = 10.;
            if (appearance == null) appearance = "snow";
            if (trail == null) trail = "none";
            check(speed >= 1 && speed <= 60 && lifetime > 0 && lifetime <= 200 && gravity >= 0 && gravity <= 40);
            check(Set.of("snow", "fire", "crystal").contains(appearance) && Set.of("none", "snow", "smoke", "cloud").contains(trail));
            check(sound == null || Set.of("pop", "jump", "chime").contains(sound));
        }
    }
    public record Contact<T>(Vector3d point, T victim) { }
    public interface World<T> {
        Vector3d aim(T target); // null if dead, friendly or no longer in this world
        Vector3d launch(Projectile projectile);
        Contact<T> trace(Vector3d from, Vector3d to);
        void draw(Projectile projectile, Vector3d point, boolean impact);
        boolean impact(Attack attack, Contact<T> contact);
    }
    private final Spec spec;
    private final CreatureEngine.Controller controller;
    private final Map<String,Integer> ready = new HashMap<>();
    private Attack pending;
    private T locked;
    private int due, free;
    private final List<Shot> shots = new ArrayList<>();

    public CreatureCombat(Spec spec, CreatureEngine.Controller controller) {
        this.spec = spec;
        this.controller = controller;
    }
    void leaveWorld() {
        shots.clear();
        pending = null;
        locked = null;
    }
    private void result(boolean success, int tick) { controller.events.fire(success ? "hit" : "miss", tick); }
    public boolean step(World<T> world, int tick, double hp, T target, double distance, String kind, boolean visible) {
        shots.removeIf(shot -> shot.advance(world, tick));
        var engine = spec.engine();
        var phase = engine.phase(hp);
        int band = phase == null ? 0 : engine.phases().indexOf(phase) + 1;
        if (pending == null && target != null && visible && tick >= free && !spec.temperament().equals("Passive")) {
            if (engine.attacks().isEmpty()) {
                double damage = phase != null ? phase.damage() : engine.combat() == null ? 3 : engine.combat().damage();
                if (distance <= 2 && tick >= ready.getOrDefault("basic", 0))
                    pending = new Attack("basic", damage, 2, 0, 20, 0, 10, 0, null, null, null, null, 0, 0, null, null);
            }
            for (var a : engine.attacks()) {
                if (a.eligible(distance, kind, band) && tick >= ready.getOrDefault(a.id, 0)
                    && (pending == null || a.priority > pending.priority)) pending = a;
            }
            if (pending != null) {
                locked = target;
                due = tick + pending.windup;
                free = due + pending.recovery;
                ready.put(pending.id, tick + pending.cooldown);
                controller.events.beginAttack(tick, free, pending.animation);
            }
        }
        if (pending != null && (tick >= due || !Objects.equals(target, locked))) {
            Attack a = pending;
            pending = null;
            boolean valid = Objects.equals(target, locked) && visible && a.eligible(distance, kind, band);
            locked = null;
            var aim = valid ? world.aim(target) : null;
            if (aim == null) result(false, tick);
            else if (a.projectile == null) result(world.impact(a, new Contact<>(aim, target)), tick);
            else if (shots.size() >= 16) result(false, tick);
            else {
                var p = engine.projectiles().stream().filter(x -> x.id.equals(a.projectile)).findFirst().orElseThrow();
                shots.add(new Shot(a, p, target, world.launch(p), aim));
            }
        }
        return pending != null || tick < free;
    }

    private final class Shot {
        final Attack attack;
        final Projectile projectile;
        final T target;
        final Vector3d velocity;
        Vector3d point;
        int age;
        Shot(Attack attack, Projectile p, T target, Vector3d from, Vector3d aim) {
            this.attack = attack;
            projectile = p;
            this.target = target;
            point = from;
            velocity = direction(aim);
            // Compensate for discrete gravity over the initial time of flight.
            if (p.trajectory.equals("ballistic")) velocity.y += p.gravity * Math.max(0, from.distance(aim) * 20 / p.speed - 1) / 800;
        }
        Vector3d direction(Vector3d aim) {
            var delta = new Vector3d(aim).sub(point);
            if (delta.lengthSquared() < 1e-10) delta.set(0, 0, 1);
            return delta.normalize(projectile.speed / 20);
        }
        boolean advance(World<T> world, int tick) {
            if (projectile.trajectory.equals("homing")) {
                var aim = world.aim(target);
                if (aim != null) velocity.set(direction(aim));
            }
            var next = new Vector3d(point).add(velocity);
            var hit = world.trace(point, next);
            if (hit != null) {
                world.draw(projectile, hit.point, true);
                result(world.impact(attack, hit), tick);
                return true;
            }
            point = next;
            world.draw(projectile, point, false);
            if (projectile.trajectory.equals("ballistic")) velocity.y -= projectile.gravity / 400;
            if (++age < projectile.lifetime) return false;
            result(false, tick);
            return true;
        }
    }
}
