package com.longnosemonkey.paper;

import com.longnosemonkey.*;
import com.longnosemonkey.CreatureCombat.Attack;
import com.longnosemonkey.CreatureCombat.Contact;
import com.longnosemonkey.CreatureCombat.Projectile;
import java.util.Collection;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import org.joml.Vector3d;

final class PaperDriver extends CreatureDriver<LivingEntity> {
    private final Wolf proxy;
    private final PaperWildlife wildlife;
    private final NamespacedKey species;
    private LivingEntity attacker, ownerAttacker;
    private int hurtAt, ownerHurtAt;
    boolean applying;

    PaperDriver(Wolf proxy, CreaturePack.Spec spec, CreatureEngine.Controller controller, NamespacedKey species, PaperWildlife wildlife) {
        super(proxy, spec, controller);
        this.proxy = proxy;
        this.wildlife = wildlife;
        this.species = species;
    }
    void attacked(LivingEntity source, boolean owner) {
        if (owner) { ownerAttacker = source; ownerHurtAt = self.getTicksLived(); }
        else { attacker = source; hurtAt = self.getTicksLived(); }
    }
    void tick(int tick, double hp, boolean resting) {
        if (tick - hurtAt > 100) attacker = null;
        if (tick - ownerHurtAt > 100) ownerAttacker = null;
        step(tick, hp, resting || wildlife.navigating(), proxy.isTamed(), proxy.getOwner() instanceof Player p ? p : null, attacker, ownerAttacker);
    }
    protected Object worldId() { return self.getWorld().getUID(); }
    private Location loc(Vector3d v) { return new Location(self.getWorld(), v.x, v.y, v.z); }
    private static Vector3d vec(Vector v) { return new Vector3d(v.getX(), v.getY(), v.getZ()); }
    private static Vector delta(Vector3d a, Vector3d b) { return new Vector(b.x-a.x, b.y-a.y, b.z-a.z); }
    protected Vector3d position(LivingEntity e) { return vec(e.getLocation().toVector()); }
    protected boolean valid(LivingEntity e) {
        return e.isValid() && !e.isDead() && e.getWorld() == self.getWorld() && !(e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR);
    }
    protected boolean enemy(LivingEntity e) {
        if (e == self || e instanceof ArmorStand || e.isInvulnerable() || e.equals(proxy.getOwner())) return false;
        if (e instanceof Player p && p.getGameMode() == GameMode.CREATIVE) return false;
        if (e instanceof Tameable pet && proxy.getOwnerUniqueId() != null && proxy.getOwnerUniqueId().equals(pet.getOwnerUniqueId())) return false;
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        var team = board.getEntityTeam(proxy.getOwner() instanceof Player p ? p : self);
        return (team == null || !team.hasEntity(e)) && !kind(e).equals("friend");
    }
    protected boolean visible(LivingEntity e) { return self.hasLineOfSight(e); }
    protected String kind(LivingEntity e) {
        if (e instanceof Wolf w && spec.id().equals(w.getPersistentDataContainer().get(species, org.bukkit.persistence.PersistentDataType.STRING))) return "friend";
        return e instanceof Player ? "player" : e instanceof Enemy ? "monster" : "other";
    }
    protected String heldItem(LivingEntity e) { return e instanceof Player p ? p.getInventory().getItemInMainHand().getType().getKey().getKey() : ""; }
    @Override protected Collection<? extends LivingEntity> players(Vector3d center, double radius) { return self.getWorld().getNearbyPlayers(loc(center), radius); }
    protected Collection<LivingEntity> nearby(Vector3d at, double r) { return self.getWorld().getNearbyLivingEntities(loc(at), r); }
    @Override protected boolean inWater() { return proxy.isInWater(); }
    protected void go(Vector3d to, double speed) { proxy.getPathfinder().moveTo(loc(to), speed); }
    protected void stop() {
        // A mounted mob's pathfinder can resolve to its vehicle's navigation.
        if (!proxy.isInsideVehicle() && !wildlife.navigating()) proxy.getPathfinder().stopPathfinding();
    }
    protected void target(LivingEntity e) {
        if (proxy.getTarget() != e) proxy.setTarget(e);
        if (e != null) proxy.lookAt(e);
    }
    public Vector3d aim(LivingEntity e) { return valid(e) && enemy(e) ? position(e).add(0, e.getHeight() * .5, 0) : null; }
    public Vector3d launch(Projectile p) {
        if (p.sound() != null) self.getWorld().playSound(self.getLocation(), switch (p.sound()) {
            case "pop" -> "entity.item.pickup";
            case "jump" -> "entity.rabbit.jump";
            default -> "block.amethyst_block.chime";
        }, .7f, 1);
        var eye = vec(self.getEyeLocation().toVector());
        if (p.origin() == null) return eye;
        int tick = self.getTicksLived();
        var play = controller.playback(tick, false, !self.isOnGround(), false, false);
        var muzzle = position(self).add(CreaturePose.origin(spec, p.origin(), play, tick, spec.modelScale() * (proxy.isAdult() ? 1 : .55f), self.getYaw()));
        return eye.distance(muzzle) <= 16 && clear(eye, muzzle) ? muzzle : eye;
    }
    protected boolean clear(Vector3d from, Vector3d to) {
        return from.distance(to) < 1e-6 || self.getWorld().rayTraceBlocks(loc(from), delta(from,to), from.distance(to), FluidCollisionMode.NEVER, true) == null;
    }
    public Contact<LivingEntity> trace(Vector3d from, Vector3d to) {
        if (!loc(to).isChunkLoaded()) return new Contact<>(from, null);
        if (from.distance(to) < 1e-6) return null;
        var hit = self.getWorld().rayTrace(loc(from), delta(from,to), from.distance(to), FluidCollisionMode.NEVER, true, .1,
            e -> e instanceof LivingEntity l && valid(l) && enemy(l));
        return hit == null ? null : new Contact<>(vec(hit.getHitPosition()), (LivingEntity)hit.getHitEntity());
    }
    public void draw(Projectile p, Vector3d at, boolean impact) {
        for (String name : new String[]{p.appearance(), p.trail()}) if (!name.equals("none")) {
            Particle particle = switch (name) {
                case "fire" -> Particle.FLAME;
                case "crystal" -> Particle.END_ROD;
                case "cloud" -> Particle.CLOUD;
                case "smoke" -> Particle.SMOKE;
                default -> Particle.SNOWFLAKE;
            };
            self.getWorld().spawnParticle(particle, loc(at), impact ? 14 : 3, .06, .06, .06, .01);
        }
    }
    protected boolean damage(LivingEntity e, Attack a) {
        double before = e.getHealth() + e.getAbsorptionAmount();
        applying = true;
        try { e.damage(a.damage(), self); } finally { applying = false; }
        if (e.getHealth() + e.getAbsorptionAmount() >= before) return false;
        if (a.knockback() > 0) e.knockback(a.knockback(), self.getX()-e.getX(), self.getZ()-e.getZ());
        if (a.effect() != null) e.addPotionEffect(new PotionEffect(switch (a.effect()) {
            case "slow" -> PotionEffectType.SLOWNESS;
            case "poison" -> PotionEffectType.POISON;
            default -> PotionEffectType.WEAKNESS;
        }, a.effectTicks(), 0));
        return true;
    }
}
