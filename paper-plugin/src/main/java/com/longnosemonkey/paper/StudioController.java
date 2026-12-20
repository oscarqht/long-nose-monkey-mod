package com.longnosemonkey.paper;

import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.longnosemonkey.CreatureEngine;
import com.longnosemonkey.CreaturePack.Spec;
import com.longnosemonkey.CreatureEvents;
import com.longnosemonkey.MovementController;
import com.longnosemonkey.SpatialMotion;
import java.util.function.Predicate;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3d;
import com.longnosemonkey.MovementController.Path;
import com.longnosemonkey.MovementController.Velocity;
import org.bukkit.*;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Wolf;

/** Keep proxy-specific goal setup outside the shared movement and animation policy. */
final class StudioController {
    private static final NamespacedKey HOLD = new NamespacedKey("studio", "hold");
    private final Spec spec;
    private final PaperWildlife wildlife;
    private boolean held;
    private CreatureEngine.State state;
    private final CreatureEngine.Controller controller;
    private CreatureEngine.Phase phase;

    final PaperDriver driver;

    StudioController(Spec spec, Wolf proxy, NamespacedKey species) {
        this.spec = spec;
        wildlife = new PaperWildlife(proxy, spec, species);
        controller = new CreatureEngine.Controller(spec);
        driver = new PaperDriver(proxy, spec, controller, species, wildlife);
        // Keep swimming physics but no hunting, begging, leaping, breeding or target goals.
        var goals = Bukkit.getMobGoals();
        for (var goal : java.util.List.copyOf(goals.getAllGoals(proxy)))
            if (!spec.engine().floats() || !goal.getKey().equals(VanillaGoal.FLOAT)) goals.removeGoal(proxy, goal);
        // Fit the native body inside the authored box. Paper only exposes uniform scale.
        var engine = spec.engine();
        proxy.getAttribute(Attribute.SCALE).setBaseValue(engine.fitCollision() ? spec.proxyScale() : 1);
        var step = proxy.getAttribute(Attribute.STEP_HEIGHT);
        step.setBaseValue(engine.physics() != null && engine.physics().stepHeight() != null
            ? engine.physics().stepHeight() : step.getDefaultValue());
        proxy.setGravity(true);
        proxy.setSilent(true);
        proxy.setTarget(null);
        if (spec.engine().hopOnly()) hold(proxy, true);
        applyStats(proxy);
    }

    void applyStats(Mob mob) {
        var engine = spec.engine();
        phase = engine.phase(mob.getHealth() / mob.getAttribute(Attribute.MAX_HEALTH).getValue());
        if (!engine.phases().isEmpty()) mob.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(phase == null ? spec.speed() : phase.speed());
        if (engine.combat() != null) mob.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(phase == null ? engine.combat().damage() : phase.damage());
    }

    void react(String trigger, int tick) {
        if (trigger.equals("hurt")) wildlife.hurt();
        if (controller.spatial != null && trigger.equals("hurt")) controller.spatial.interrupt();
        controller.events.fire(trigger, tick);
    }

    CreatureEngine.State state() { return state; }

    // Suppress native acceleration during an engine hold, not gravity or knockback.
    void hold(Wolf mob, boolean enabled) {
        if (enabled == held) return;
        held = enabled;
        for (var key : new Attribute[]{ Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH }) {
            var attr = mob.getAttribute(key);
            if (attr == null) continue;
            attr.removeModifier(HOLD);
            if (enabled) attr.addTransientModifier(new AttributeModifier(HOLD, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
    }

    private BoundingBox body(Wolf mob, Location loc) {
        double age = mob.isAdult() ? 1 : .55;
        double width = spec.engine().fitCollision() ? spec.worldWidth() * age : mob.getWidth();
        double height = spec.engine().fitCollision() ? spec.worldHeight() * age : mob.getHeight();
        double x = loc.getX(), y = loc.getY(), z = loc.getZ();
        return new BoundingBox(x-width/2, y, z-width/2, x+width/2, y+height, z+width/2);
    }
    boolean obstructed(Wolf mob, Location from, Location to) {
        if (!spec.engine().fitCollision() || from.getWorld() != to.getWorld()) return false;
        return blocked(body(mob, from), to.getX()-from.getX(), to.getY()-from.getY(), to.getZ()-from.getZ(),
            mob::wouldCollideUsing);
    }
    static boolean blocked(BoundingBox box, double dx, double dy, double dz, Predicate<BoundingBox> collides) {
        // Don't trap a mob already inside an obstruction. Sweep at the higher
        // elevation so the riser itself doesn't veto stepping up or down.
        if (collides.test(box)) return false;
        if (dy != 0) {
            var vertical = box.clone();
            if (dy < 0) vertical.shift(dx, 0, dz);
            if (collides.test(vertical.expandDirectional(0, dy, 0))) return true;
        }
        return (dx != 0 || dz != 0) && collides.test(box.clone().shift(0, Math.max(0, dy), 0)
            .expandDirectional(dx, 0, dz));
    }
    private void steer(Wolf mob, boolean resting, int tick) {
        var motion = controller.spatial;
        var loc = mob.getLocation();
        var box = body(mob, loc);
        if (spec.engine().aquatic() && mob.isInWater()) mob.setRemainingAir(mob.getMaximumAir());
        var velocity = motion.steer(new Vector3d(loc.getX(), loc.getY(), loc.getZ()), phase == null ? spec.speed() : phase.speed(),
            resting, controller.events.paused(tick), new SpatialMotion.Terrain() {
                public boolean clear(double x, double y, double z) {
                    return !mob.wouldCollideUsing(box.clone().expandDirectional(x, y, z));
                }
                public boolean water(double x, double y, double z) {
                    return loc.clone().add(x, y + .05, z).getBlock().getType() == Material.WATER;
                }
            });
        if (mob.hasGravity() == motion.suspended()) mob.setGravity(!motion.suspended());
        if (motion.pose() != 0) mob.setFallDistance(0);
        if (velocity == null) return;
        mob.setVelocity(new Vector(velocity.x, velocity.y, velocity.z));
        if (Math.hypot(velocity.x, velocity.z) > .01) {
            float yaw = (float)Math.toDegrees(Math.atan2(-velocity.x, velocity.z));
            mob.setRotation(yaw, 0);
            mob.setBodyYaw(yaw);
        }
    }
    private Path path(Wolf mob) {
        var path = mob.getPathfinder().getCurrentPath();
        boolean navigating = path != null && path.getNextPoint() != null && path.getFinalPoint() != null;
        if (!navigating && !controller.events.hopRequested()) return null;
        boolean obstructed = spec.engine().hopOnly() && spec.engine().movement().avoidObstacles() && mob.isOnGround()
            && mob.wouldCollideUsing(body(mob, mob.getLocation()).expandDirectional(0, spec.engine().movement().jumpHeight(), 0));
        if (!navigating) return new Path(0, 0, 0, obstructed);
        var pos = mob.getLocation();
        var points = path.getPoints();
        return MovementController.route(path.getNextPointIndex(), points.size(), i -> {
            var node = points.get(i);
            return new MovementController.Point(node.getX() + .5 - pos.getX(), node.getZ() + .5 - pos.getZ());
        }, obstructed);
    }

    void effects(Wolf mob) {
        controller.events.drain(mob.getTicksLived(), a -> {
            if (a.type().equals("sound")) {
                mob.getWorld().playSound(mob.getLocation(), switch (a.value()) {
                    case "pop" -> "entity.item.pickup";
                    case "jump" -> "entity.rabbit.jump";
                    default -> "block.amethyst_block.chime";
                }, .7f, 1);
            } else {
                Particle particle = switch (a.value()) {
                    case "snow" -> Particle.SNOWFLAKE;
                    case "heart" -> Particle.HEART;
                    case "smoke" -> Particle.SMOKE;
                    default -> Particle.CLOUD;
                };
                mob.getWorld().spawnParticle(particle, mob.getLocation().add(0, .2, 0), 8, .25, .1, .25, .02);
            }
        });
    }

    CreatureEngine.Playback update(Wolf mob, boolean sitting, float speed) {
        var engine = spec.engine();
        int tick = mob.getTicksLived();
        double health = mob.getHealth() / mob.getAttribute(Attribute.MAX_HEALTH).getValue();
        boolean water = mob.isInWater(), airborne = !mob.isOnGround() && !water && !mob.isInsideVehicle();
        if (!engine.phases().isEmpty() && phase != engine.phase(health)) applyStats(mob);
        if (!mob.isDead()) driver.tick(tick, health, sitting || mob.isInsideVehicle());
        var v = mob.getVelocity();
        boolean nearby = mob.getOwner() instanceof Player p && p.getWorld() == mob.getWorld()
            && p.getLocation().distanceSquared(mob.getLocation()) <= 36;
        controller.events.observe(tick, new CreatureEvents.Sample(mob.isOnGround(), water, speed > .65f && !airborne,
            health, mob.getTarget() != null, nearby, !mob.getWorld().isDayTime(), mob.getWorld().hasStorm(), mob.getBodyYaw(), v.getY()));
        effects(mob);
        hold(mob, !water && !mob.isInsideVehicle() && (engine.hopOnly() || controller.events.paused(tick)));
        if (controller.spatial != null) steer(mob, sitting || mob.isInsideVehicle() || mob.isDead(), tick);
        if (!mob.isDead() && ((!engine.spatial() && engine.movement() != null) || controller.events.hopRequested())) {
            var move = controller.motion.step(tick, mob.isOnGround(), sitting || water || mob.isInsideVehicle() || wildlife.climbing() || controller.spatial != null && controller.spatial.pose() != 0,
                engine.movement() == null || engine.spatial() ? null : path(mob), new Velocity(v.getX(), v.getY(), v.getZ()));
            if (controller.motion.beganPreparation(tick)) effects(mob);
            if (move != null) mob.setVelocity(new Vector(move.x(), move.y(), move.z()));
        }
        wildlife.tick(controller.events.paused(tick));
        controller.gripping = wildlife.trees.gripping();
        controller.resting = wildlife.trees.resting();
        state = controller.state(tick, sitting, airborne, speed, health);
        return controller.playback(tick, sitting, airborne, speed > .04f, speed > .65f);
    }
}
