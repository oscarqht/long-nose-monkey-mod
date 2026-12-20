package com.longnosemonkey;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** Fabric bindings common to the original monkey and data-driven animals. */
public abstract class WildlifeAnimal extends TamableAnimal implements CreatureFamily.Host, TreeSequence.Host {
    protected final CreatureFamily family = new CreatureFamily();
    protected final TreeSequence trees = new TreeSequence();
    private boolean predator, aligning, recovering, familyMoving;
    final boolean wildlifeNavigating() { return familyMoving || trees.step() != TreeSequence.Step.FREE; }

    protected WildlifeAnimal(EntityType<? extends TamableAnimal> type, Level level) { super(type, level); }
    protected abstract CreatureEngine.Behavior behavior();
    protected boolean paused() { return false; }
    public TreeSequence.Step treeStep() { return trees.step(); }
    private static Point feet(Entity e) { return new Point(e.getX(), e.getY(), e.getZ()); }
    private static Body body(Entity e) { return new Body(e.getBbWidth(), e.getBbHeight()); }

    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (!family.save().isEmpty()) out.putString("StudioParents", family.save());
        if (trees.gripping() || recovering) out.putBoolean("StudioDescending", true);
    }
    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        family.load(in.getStringOr("StudioParents", ""));
        recovering = in.getBooleanOr("StudioDescending", false);
    }
    @Override public Cell cell(int x, int y, int z) {
        var pos = new BlockPos(x, y, z);
        if (!level().hasChunkAt(pos) || !level().getWorldBorder().isWithinBounds(pos)) return Cell.BLOCKED;
        var state = level().getBlockState(pos);
        if (state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)) return Cell.AIR;
        if (state.is(BlockTags.LOGS)) return Cell.LOG;
        if (state.is(BlockTags.LEAVES)) return Cell.LEAVES;
        if (state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || !state.getFluidState().isEmpty()) return Cell.BLOCKED;
        return state.isCollisionShapeFullBlock(level(), pos) ? Cell.FLOOR : Cell.BLOCKED;
    }
    private WildlifeAnimal relative(UUID id) {
        if (((ServerLevel)level()).getEntity(id) instanceof WildlifeAnimal adult && adult.isAlive()
            && adult.getType() == getType() && !adult.isBaby() && adult != this) return adult;
        return null;
    }
    @Override public CreatureFamily.Parent parent(UUID id) {
        var p = relative(id);
        return p == null ? null : new CreatureFamily.Parent(id, feet(p), body(p),
            !p.isPassenger() && !p.isVehicle() && !p.isOrderedToSit(), p.onGround() && !p.isInWater());
    }
    @Override public boolean mount(UUID id) {
        var p = relative(id);
        if (p == null || p.isVehicle() || p.isPassenger() || isPassenger() || !hasLineOfSight(p)) return false;
        getNavigation().stop();
        return startRiding(p);
    }
    @Override public boolean canControlVehicle() { return !(getVehicle() instanceof WildlifeAnimal) && super.canControlVehicle(); }
    @Override public Vec3 getPassengerRidingPosition(Entity rider) {
        if (rider.getType() != getType()) return super.getPassengerRidingPosition(rider);
        double yaw = Math.toRadians(yBodyRot), back = getBbWidth() * .12;
        return position().add(Math.sin(yaw) * back, getBbHeight() * (isInSittingPose() ? .59 : .76), -Math.cos(yaw) * back);
    }
    @Override public boolean release(Point p) {
        stopRiding();
        if (isPassenger()) return false;
        snapTo(p.x(), p.y(), p.z());
        setDeltaMovement(Vec3.ZERO);
        protectFall();
        return true;
    }
    @Override public void protectFall() { resetFallDistance(); }
    @Override public void approach(Point p) { getNavigation().moveTo(p.x(), p.y(), p.z(), 1.15); }
    @Override public void grip(double dx, double dy, double dz, float yaw) {
        aligning = true;
        getNavigation().stop();
        setYRot(yaw);
        setYBodyRot(yaw);
        resetFallDistance();
        setDeltaMovement(dx, dy, dz);
    }
    @Override public void travel(Vec3 input) { super.travel(aligning ? Vec3.ZERO : input); }
    @Override public void jumpFromGround() { if (!aligning) super.jumpFromGround(); }
    @Override public boolean shouldTryTeleportToOwner() { return !trees.gripping() && super.shouldTryTeleportToOwner(); }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide() || !isAlive()) return;
        var b = behavior();
        // Passenger ticks still run even when native pathfinding is suspended.
        familyMoving = (b != null && b.carries() || isPassenger())
            && family.tick(this, b != null && b.carries(), getAge(), feet(this), body(this),
                isPassenger() ? getVehicle().getUUID() : null, onGround(), isOrderedToSit() || isVehicle() || isLeashed() || paused());
        if (recovering) {
            resetFallDistance();
            if (onGround() || isInWater()) recovering = false;
        }
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        aligning = false;
        var b = behavior();
        if (b == null || b.treeSeeking() == null || isBaby() || isPassenger()) return;
        if (tickCount % 20 == 0) predator = !level.getEntities(this, getBoundingBox().inflate(6), e -> e instanceof Enemy && e.isAlive()).isEmpty();
        boolean hurt = getLastHurtByMob() != null && tickCount - getLastHurtByMobTimestamp() < 100;
        boolean follow = !Boolean.FALSE.equals(b.followOwner()) && getOwner() != null && distanceToSqr(getOwner()) > 144;
        var rider = getFirstPassenger();
        boolean carrying = rider instanceof WildlifeAnimal baby && baby.getType() == getType()
            && baby.family.recognizes(getUUID()) && getPassengers().size() == 1;
        var size = carrying ? body(this).withRider(body(rider)) : body(this);
        boolean gripping = trees.gripping();
        trees.tick(this, b, feet(this), size, onGround(), hurt || predator,
            rider != null && !carrying || paused() || isOrderedToSit() || isInLove() || isInWater() || follow || isLeashed(), getTarget() != null);
        // Knockback or missing ground can end a grip while still airborne.
        if (gripping && !trees.gripping() && !onGround()) recovering = true;
    }
}
