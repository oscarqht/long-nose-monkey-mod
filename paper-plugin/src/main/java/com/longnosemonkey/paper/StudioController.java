package com.longnosemonkey.paper;

import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.longnosemonkey.CreatureEngine;
import com.longnosemonkey.CreaturePack.Spec;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Wolf;

/** Keep proxy-specific goal setup outside the shared movement and animation policy. */
final class StudioController {
    private final Spec spec;
    private final CreatureEngine.Controller controller;
    private CreatureEngine.Phase phase;

    StudioController(Spec spec, Wolf proxy) {
        this.spec = spec;
        controller = new CreatureEngine.Controller(spec);
        var goals = Bukkit.getMobGoals();
        if (!spec.engine().follows()) goals.removeGoal(proxy, VanillaGoal.FOLLOW_OWNER);
        if (!spec.engine().wanders()) goals.removeGoal(proxy, VanillaGoal.WATER_AVOIDING_RANDOM_STROLL);
        applyStats(proxy);
    }

    void applyStats(Mob mob) {
        var engine = spec.engine();
        phase = engine.phase(mob.getHealth() / mob.getAttribute(Attribute.MAX_HEALTH).getValue());
        if (!engine.phases().isEmpty()) mob.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(phase == null ? spec.speed() : phase.speed());
        if (engine.combat() != null) mob.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(phase == null ? engine.combat().damage() : phase.damage());
    }

    void react(String trigger, int tick) { controller.react(trigger, tick); }

    CreatureEngine.Playback update(Mob mob, boolean sitting, float speed) {
        var engine = spec.engine();
        int tick = mob.getTicksLived();
        if (!engine.phases().isEmpty() && phase != engine.phase(mob.getHealth() / mob.getAttribute(Attribute.MAX_HEALTH).getValue())) applyStats(mob);
        if (engine.movement() != null) {
            var velocity = mob.getVelocity();
            double up = controller.hop(tick, mob.isOnGround(), mob.getPathfinder().hasPath(),
                sitting || mob.isInWater() || mob.isInsideVehicle() || velocity.getY() > 0);
            if (up > 0) mob.setVelocity(velocity.setY(up));
        }
        return controller.playback(tick, sitting, !mob.isOnGround() && !mob.isInWater(), speed > .04f, speed > .65f);
    }
}
