package com.longnosemonkey;

import com.longnosemonkey.CreatureCombat.*;
import java.util.Collection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Vector3d;

final class FabricDriver extends CreatureDriver<LivingEntity> {
    private final StudioMob mob;
    FabricDriver(StudioMob mob, CreaturePack.Spec spec, CreatureEngine.Controller controller) {
        super(mob, spec, controller);
        this.mob = mob;
    }
    private LivingEntity attacker(LivingEntity e) {
        return e != null && e.tickCount - e.getLastHurtByMobTimestamp() <= 100 ? e.getLastHurtByMob() : null;
    }
    void tick() {
        var owner = mob.getOwner();
        step(mob.tickCount, (double)mob.getHealth()/mob.getMaxHealth(), mob.isOrderedToSit() || mob.isPassenger() || mob.isInLove() || mob.wildlifeNavigating(),
            mob.isTame(), owner, attacker(mob), attacker(owner));
    }
    protected Object worldId() { return level().dimension(); }
    private static Vec3 vec(Vector3d v) { return new Vec3(v.x, v.y, v.z); }
    private static Vector3d point(Vec3 v) { return new Vector3d(v.x, v.y, v.z); }
    private ServerLevel level() { return (ServerLevel)mob.level(); }
    protected Vector3d position(LivingEntity e) { return point(e.position()); }
    protected boolean valid(LivingEntity e) { return e.isAlive() && !e.isSpectator() && e.level() == level(); }
    protected boolean enemy(LivingEntity e) {
        if (e == mob || e.getType() == mob.getType() || e == mob.getOwner() || mob.isAlliedTo(e) || !mob.canAttack(e)) return false;
        return !(e instanceof TamableAnimal pet && mob.getOwner() != null && pet.getOwner() == mob.getOwner());
    }
    protected boolean visible(LivingEntity e) { return mob.hasLineOfSight(e); }
    protected String kind(LivingEntity e) {
        return e instanceof Player ? "player" : e instanceof Enemy ? "monster" : e.getType() == mob.getType() ? "friend" : "other";
    }
    protected String heldItem(LivingEntity e) { return e instanceof Player ? BuiltInRegistries.ITEM.getKey(e.getMainHandItem().getItem()).getPath() : ""; }
    @Override protected Collection<? extends LivingEntity> players(Vector3d center, double radius) { return level().players(); }
    protected Collection<LivingEntity> nearby(Vector3d center, double radius) {
        return level().getEntitiesOfClass(LivingEntity.class, new AABB(vec(center),vec(center)).inflate(radius));
    }
    @Override protected boolean inWater() { return mob.isInWater(); }
    protected void go(Vector3d to, double speed) { mob.getNavigation().moveTo(to.x, to.y, to.z, speed); }
    protected void stop() {
        if (mob.isPassenger() || mob.wildlifeNavigating()) return;
        if (!mob.isInLove() || mob.isOrderedToSit()) mob.getNavigation().stop();
    }
    protected void target(LivingEntity e) {
        if (mob.getTarget() != e) mob.setTarget(e);
        if (e != null) mob.getLookControl().setLookAt(e, 30, 30);
    }
    public Vector3d aim(LivingEntity e) { return valid(e) && enemy(e) ? point(e.getBoundingBox().getCenter()) : null; }
    public Vector3d launch(Projectile p) {
        if (p.sound() != null) mob.playSound(switch (p.sound()) {
            case "pop" -> SoundEvents.ITEM_PICKUP;
            case "jump" -> SoundEvents.RABBIT_JUMP;
            default -> SoundEvents.AMETHYST_BLOCK_CHIME;
        }, .7f, 1);
        var eye = point(mob.getEyePosition());
        if (p.origin() == null) return eye;
        var muzzle = position(mob).add(CreaturePose.origin(spec, p.origin(), mob.playback(0, 0), mob.tickCount,
            spec.modelScale() * (mob.isBaby() ? .55f : 1), mob.yBodyRot));
        return eye.distance(muzzle) <= 16 && clear(eye, muzzle) ? muzzle : eye;
    }
    private BlockHitResult block(Vector3d from, Vector3d to) {
        return level().clip(new ClipContext(vec(from), vec(to), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
    }
    protected boolean clear(Vector3d from, Vector3d to) { return block(from, to).getType() == HitResult.Type.MISS; }
    public Contact<LivingEntity> trace(Vector3d from, Vector3d to) {
        if (!level().hasChunkAt(BlockPos.containing(vec(to)))) return new Contact<>(from, null);
        var block = block(from, to);
        Contact<LivingEntity> best = block.getType() == HitResult.Type.MISS ? null : new Contact<>(point(block.getLocation()), null);
        var start = vec(from);
        for (var e : level().getEntitiesOfClass(LivingEntity.class, new AABB(start, vec(to)).inflate(.1))) {
            if (!valid(e) || !enemy(e)) continue;
            var box = e.getBoundingBox().inflate(.1);
            var hit = box.contains(start) ? start : box.clip(start, vec(to)).orElse(null);
            if (hit != null && (best == null || start.distanceToSqr(hit) < from.distanceSquared(best.point()))) best = new Contact<>(point(hit), e);
        }
        return best;
    }
    public void draw(Projectile p, Vector3d at, boolean impact) {
        for (String name : new String[]{p.appearance(), p.trail()}) if (!name.equals("none")) {
            var particle = switch (name) {
                case "fire" -> ParticleTypes.FLAME;
                case "crystal" -> ParticleTypes.END_ROD;
                case "smoke" -> ParticleTypes.SMOKE;
                case "cloud" -> ParticleTypes.CLOUD;
                default -> ParticleTypes.SNOWFLAKE;
            };
            level().sendParticles(particle, at.x, at.y, at.z, impact ? 14 : 3, .06, .06, .06, .01);
        }
    }
    protected boolean damage(LivingEntity e, Attack a) {
        if (!e.hurtServer(level(), mob.damageSources().mobAttack(mob), (float)a.damage())) return false;
        if (a.knockback() > 0) e.knockback(a.knockback(), mob.getX()-e.getX(), mob.getZ()-e.getZ(), mob.damageSources().mobAttack(mob), (float)a.damage());
        if (a.effect() != null) e.addEffect(new MobEffectInstance(switch (a.effect()) {
            case "slow" -> MobEffects.SLOWNESS;
            case "poison" -> MobEffects.POISON;
            default -> MobEffects.WEAKNESS;
        }, a.effectTicks()), mob);
        return true;
    }
}
