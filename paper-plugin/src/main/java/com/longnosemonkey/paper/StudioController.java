package com.longnosemonkey.paper;

import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.longnosemonkey.CreatureEngine;
import com.longnosemonkey.CreaturePack.Spec;
import com.longnosemonkey.CreatureEvents;
import com.longnosemonkey.MovementController;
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
    private boolean held;
    private CreatureEngine.State state;
    private final CreatureEngine.Controller controller;
    private CreatureEngine.Phase phase;

    final PaperDriver driver;

    StudioController(Spec spec, Wolf proxy, NamespacedKey species) {
        this.spec = spec;
        controller = new CreatureEngine.Controller(spec);
        driver = new PaperDriver(proxy, spec, controller, species);
        // Keep swimming physics but no hunting, begging, leaping, breeding or target goals.
        var goals = Bukkit.getMobGoals();
        for (var goal : java.util.List.copyOf(goals.getAllGoals(proxy)))
            if (!goal.getKey().equals(VanillaGoal.FLOAT)) goals.removeGoal(proxy, goal);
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

    void react(String trigger, int tick) { controller.events.fire(trigger, tick); }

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

    private Path path(Wolf mob) {
        var path = mob.getPathfinder().getCurrentPath();
        boolean navigating = path != null && path.getNextPoint() != null && path.getFinalPoint() != null;
        if (!navigating && !controller.events.hopRequested()) return null;
        boolean obstructed = spec.engine().hopOnly() && spec.engine().movement().avoidObstacles() && mob.isOnGround()
            && mob.getWorld().rayTraceBlocks(mob.getEyeLocation(), new Vector(0, 1, 0),
                spec.engine().movement().jumpHeight() + mob.getHeight() - mob.getEyeHeight(), FluidCollisionMode.NEVER, true) != null;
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
        boolean water = mob.isInWater(), airborne = !mob.isOnGround() && !water;
        if (!engine.phases().isEmpty() && phase != engine.phase(health)) applyStats(mob);
        if (!mob.isDead()) driver.tick(tick, health, sitting || mob.isInsideVehicle());
        var v = mob.getVelocity();
        boolean nearby = mob.getOwner() instanceof Player p && p.getWorld() == mob.getWorld()
            && p.getLocation().distanceSquared(mob.getLocation()) <= 36;
        controller.events.observe(tick, new CreatureEvents.Sample(mob.isOnGround(), water, speed > .65f && !airborne,
            health, mob.getTarget() != null, nearby, !mob.getWorld().isDayTime(), mob.getWorld().hasStorm(), mob.getBodyYaw(), v.getY()));
        effects(mob);
        hold(mob, !water && !mob.isInsideVehicle() && (engine.hopOnly() || controller.events.paused(tick)));
        if (!mob.isDead() && (engine.movement() != null || !engine.events().isEmpty())) {
            var move = controller.motion.step(tick, mob.isOnGround(), sitting || water || mob.isInsideVehicle(),
                engine.movement() == null ? null : path(mob), new Velocity(v.getX(), v.getY(), v.getZ()));
            if (controller.motion.beganPreparation(tick)) effects(mob);
            if (move != null) mob.setVelocity(new Vector(move.x(), move.y(), move.z()));
        }
        state = controller.state(tick, sitting, airborne, speed, health);
        return controller.playback(tick, sitting, airborne, speed > .04f, speed > .65f);
    }
}
