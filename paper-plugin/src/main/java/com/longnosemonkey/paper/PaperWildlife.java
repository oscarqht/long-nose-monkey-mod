package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Behavior;
import com.longnosemonkey.CreatureFamily;
import com.longnosemonkey.CreaturePack.Spec;
import com.longnosemonkey.TreeSequence;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

/** Both original and Studio mobs use real wolf passengers; the rigs follow their own proxy. */
final class PaperWildlife implements CreatureFamily.Host, TreeSequence.Host {
    private static final NamespacedKey PARENTS = NamespacedKey.fromString("longnosemonkey:parents");
    private static final NamespacedKey GRIP = NamespacedKey.fromString("longnosemonkey:climbing");
    private final Wolf wolf;
    private final Spec spec;
    private final NamespacedKey species;
    private final CreatureFamily family = new CreatureFamily();
    final TreeSequence trees = new TreeSequence();
    private boolean predator, recovering, familyMoving;
    private int hurtTicks;
    boolean climbing() { return trees.step() != TreeSequence.Step.FREE; }
    boolean navigating() { return familyMoving || climbing(); }

    static void born(Wolf baby, Wolf a, Wolf b) {
        var family = new CreatureFamily();
        family.born(a.getUniqueId(), b.getUniqueId());
        baby.getPersistentDataContainer().set(PARENTS, PersistentDataType.STRING, family.save());
    }
    PaperWildlife(Wolf wolf, Spec spec, NamespacedKey species) {
        this.wolf = wolf;
        this.spec = spec;
        this.species = species;
        var data = wolf.getPersistentDataContainer();
        family.load(data.getOrDefault(PARENTS, PersistentDataType.STRING, ""));
        recovering = data.has(GRIP);
    }
    void hurt() { hurtTicks = 100; }
    private static Point feet(Entity e) { return new Point(e.getX(), e.getY(), e.getZ()); }
    private Body body(Wolf e) {
        double scale = e.isAdult() ? 1 : .55;
        return spec == null ? new Body(e.getWidth(), e.getHeight()) : new Body(
            Math.max(e.getWidth(), spec.worldWidth() * scale), Math.max(e.getHeight(), spec.worldHeight() * scale));
    }
    private Location at(Point p) { return new Location(wolf.getWorld(), p.x(), p.y(), p.z()); }
    @Override public Cell cell(int x, int y, int z) {
        var world = wolf.getWorld();
        if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)
            || !world.getWorldBorder().isInside(new Location(world, x + .5, y, z + .5))) return Cell.BLOCKED;
        Material m = world.getBlockAt(x, y, z).getType();
        if (m.isAir() || m == Material.SHORT_GRASS || m == Material.FERN) return Cell.AIR;
        if (Tag.LOGS.isTagged(m)) return Cell.LOG;
        if (Tag.LEAVES.isTagged(m)) return Cell.LEAVES;
        return m.isOccluding() && m != Material.MAGMA_BLOCK ? Cell.FLOOR : Cell.BLOCKED;
    }
    private Wolf relative(UUID id) {
        if (!(wolf.getWorld().getEntity(id) instanceof Wolf p) || !p.isValid() || p.isDead() || !p.isAdult() || p == wolf) return null;
        boolean same = spec == null ? MonkeyService.isMonkey(p) : spec.id().equals(p.getPersistentDataContainer().get(species, PersistentDataType.STRING));
        return same ? p : null;
    }
    @Override public CreatureFamily.Parent parent(UUID id) {
        Wolf p = relative(id);
        return p == null ? null : new CreatureFamily.Parent(id, feet(p), body(p),
            !p.isInsideVehicle() && p.getPassengers().isEmpty() && !p.isSitting(), p.isOnGround() && !p.isInWater());
    }
    @Override public boolean mount(UUID id) {
        Wolf p = relative(id);
        if (p == null || !p.getPassengers().isEmpty() || p.isInsideVehicle() || wolf.isInsideVehicle() || !wolf.hasLineOfSight(p)) return false;
        wolf.getPathfinder().stopPathfinding();
        return p.addPassenger(wolf);
    }
    @Override public boolean release(Point p) {
        if (!wolf.leaveVehicle()) return false;
        if (!wolf.teleport(at(p))) {
            // Respect a cancelled teleport; vanilla has already placed the rider beside a grounded parent.
            protectFall();
            return !wolf.isInsideVehicle();
        }
        wolf.setVelocity(new Vector());
        protectFall();
        return true;
    }
    @Override public void approach(Point p) { wolf.getPathfinder().moveTo(at(p), 1.15); }
    @Override public void protectFall() { wolf.setFallDistance(0); }
    @Override public void grip(double dx, double dy, double dz, float yaw) {
        wolf.getPathfinder().stopPathfinding();
        wolf.setRotation(yaw, 0);
        wolf.setBodyYaw(yaw);
        wolf.setVelocity(new Vector(dx, dy, dz));
        protectFall();
    }
    void tick(boolean paused) {
        if (wolf.isDead()) return;
        if (recovering) {
            protectFall();
            if (wolf.isOnGround() || wolf.isInWater()) {
                wolf.getPersistentDataContainer().remove(GRIP);
                recovering = false;
            }
        }
        Behavior b = spec == null ? Behavior.MONKEY : spec.engine().behavior();
        boolean busy = paused || wolf.isSitting() || wolf.isLeashed();
        var vehicle = wolf.getVehicle();
        familyMoving = family.tick(this, b != null && b.carries(), wolf.getAge(), feet(wolf), body(wolf),
            vehicle == null ? null : vehicle.getUniqueId(), wolf.isOnGround(), busy || !wolf.getPassengers().isEmpty());
        if (familyMoving) return;
        if (b == null || b.treeSeeking() == null || !wolf.isAdult() || vehicle != null) return;
        if (wolf.getTicksLived() % 20 == 0) predator = wolf.getNearbyEntities(6, 6, 6).stream().anyMatch(e -> e instanceof Enemy);
        boolean follow = !Boolean.FALSE.equals(b.followOwner()) && wolf.getOwner() instanceof Player owner
            && (owner.getWorld() != wolf.getWorld() || wolf.getLocation().distanceSquared(owner.getLocation()) > 144);
        var size = body(wolf);
        var passengers = wolf.getPassengers();
        if (!passengers.isEmpty()) {
            if (passengers.size() == 1 && passengers.getFirst() instanceof Wolf baby && familyOf(baby)) size = size.withRider(body(baby));
            else busy = true;
        }
        boolean grip = trees.gripping();
        trees.tick(this, b, feet(wolf), size, wolf.isOnGround(), hurtTicks > 0 || predator,
            busy || wolf.getLoveModeTicks() > 0 || wolf.isInWater() || follow, wolf.getTarget() != null);
        if (hurtTicks > 0) hurtTicks--;
        if (grip != trees.gripping()) {
            if (!grip) wolf.getPersistentDataContainer().set(GRIP, PersistentDataType.BYTE, (byte)1);
            else if (wolf.isOnGround()) wolf.getPersistentDataContainer().remove(GRIP);
            else recovering = true; // Protect a displaced climber until it actually lands.
        }
    }
    private boolean familyOf(Wolf baby) {
        var child = new CreatureFamily();
        child.load(baby.getPersistentDataContainer().getOrDefault(PARENTS, PersistentDataType.STRING, ""));
        return child.recognizes(wolf.getUniqueId());
    }
}
