package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Spec;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.biome.v1.*;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.tags.FluidTags;
import org.joml.Vector3d;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

public final class StudioMob extends WildlifeAnimal {
    @Override protected CreatureEngine.Behavior behavior() { return spec().engine().behavior(); }
    @Override protected boolean paused() { return controller.events.paused(tickCount); }
    public static final Map<EntityType<StudioMob>, Spec> TYPES = new LinkedHashMap<>();

    public static void init() {
        var loader = FabricLoader.getInstance();
        var definitions = loader.getModContainer(LongNoseMonkeyMod.MOD_ID).orElseThrow()
            .findPath("studio/creatures.json").orElseGet(() -> loader.getConfigDir().resolve("creatures.json"));
        for (Spec s : CreaturePack.load(definitions)) {
            var key = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("studio", s.id()));
            boolean swimmer = s.spawnsInWater();
            var category = swimmer ? MobCategory.WATER_CREATURE : MobCategory.CREATURE;
            var type = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(StudioMob::new, category).sized(s.worldWidth(), s.worldHeight()).build(key));
            TYPES.put(type, s);
            var eggKey = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("studio", s.id() + "_spawn_egg"));
            var egg = Registry.register(BuiltInRegistries.ITEM, eggKey,
                new SpawnEggItem(new Item.Properties().spawnEgg(type).setId(eggKey)));
            CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
                .register(output -> output.accept(egg));
            FabricDefaultAttributeRegistry.register(type, Animal.createAnimalAttributes()
                .add(Attributes.MAX_HEALTH, s.health()).add(Attributes.MOVEMENT_SPEED, s.speed())
                .add(Attributes.ATTACK_DAMAGE, s.engine().combat() == null ? 3 : s.engine().combat().damage()).add(Attributes.FOLLOW_RANGE, 16));
            if (!s.habitat().equals("manual")) {
                var biome = switch (s.habitat()) {
                    case "plains" -> Biomes.PLAINS;
                    case "jungle" -> Biomes.JUNGLE;
                    case "river" -> Biomes.RIVER;
                    case "ocean" -> Biomes.OCEAN;
                    default -> Biomes.FOREST;
                };
                if (swimmer) SpawnPlacements.register(type, SpawnPlacementTypes.IN_WATER, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (entity, world, reason, pos, random) -> world.getFluidState(pos).is(FluidTags.WATER));
                else SpawnPlacements.register(type, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Animal::checkAnimalSpawnRules);
                BiomeModifications.addSpawn(BiomeSelectors.includeByKey(biome), category, type, 6, 1, 3);
            }
        }
    }

    private final CreatureEngine.Controller controller;
    private static final EntityDataAccessor<Integer> ACTION = SynchedEntityData.defineId(StudioMob.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COLLAR = SynchedEntityData.defineId(StudioMob.class, EntityDataSerializers.INT);
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ACTION, 0);
        builder.define(COLLAR, DyeColor.RED.getId());
    }
    public DyeColor collarColor() { return DyeColor.byId(entityData.get(COLLAR)); }
    @Override protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        if (spec().hasCollar()) output.store("StudioCollar", DyeColor.LEGACY_ID_CODEC, collarColor());
    }
    @Override protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        entityData.set(COLLAR, input.read("StudioCollar", DyeColor.LEGACY_ID_CODEC).orElse(DyeColor.RED).getId());
    }
    private final FabricDriver driver;
    private CreatureEngine.Phase phase;
    private boolean initialized;

    private StudioMob(EntityType<? extends StudioMob> type, Level world) {
        super(type, world);
        var physics = spec().engine().physics();
        if (physics != null && physics.stepHeight() != null) getAttribute(Attributes.STEP_HEIGHT).setBaseValue(physics.stepHeight());
        controller = new CreatureEngine.Controller(spec());
        driver = spec().engine().directed() ? new FabricDriver(this, spec(), controller) : null;
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        if (driver != null) driver.tick();
        var engine = spec().engine();
        var v = getDeltaMovement();
        var owner = getOwner();
        controller.events.observe(tickCount, new CreatureEvents.Sample(onGround(), isInWater(),
            !engine.hopOnly() && onGround() && v.horizontalDistance() > .16, (double)getHealth() / getMaxHealth(),
            getTarget() != null, owner != null && distanceToSqr(owner) <= 36, level.isDarkOutside(), level.isRaining(), yBodyRot, v.y));
        effects(level);
        if (controller.spatial != null) steer(level);
        if (!engine.spatial() && engine.movement() != null || controller.events.hopRequested()) {
            MovementController.Path path = null;
            var route = getNavigation().getPath();
            boolean navigating = route != null && !route.isDone();
            if (!engine.spatial() && engine.movement() != null && (navigating || controller.events.hopRequested())) {
                boolean obstructed = engine.hopOnly() && engine.movement().avoidObstacles() && onGround()
                    && !level.noCollision(this, getBoundingBox().expandTowards(0, engine.movement().jumpHeight(), 0));
                path = !navigating ? new MovementController.Path(0, 0, 0, obstructed) : MovementController.route(route.getNextNodeIndex(), route.getNodeCount(), i -> {
                    var node = route.getEntityPosAtNode(this, i).subtract(position());
                    return new MovementController.Point(node.x, node.z);
                }, obstructed);
            }
            var move = controller.motion.step(tickCount, onGround(), isOrderedToSit() || isInSittingPose() || isInWater() || isPassenger() || trees.step() != TreeSequence.Step.FREE || spatialPose() != 0,
                path, new MovementController.Velocity(v.x, v.y, v.z));
            if (controller.motion.beganPreparation(tickCount)) effects(level);
            if (move != null) setDeltaMovement(move.x(), move.y(), move.z());
        }
        if (engine.combat() != null) {
            var next = engine.phase((double)getHealth() / getMaxHealth());
            if (!initialized || next != phase) {
                initialized = true;
                phase = next;
                if (!engine.phases().isEmpty()) getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(phase == null ? spec().speed() : phase.speed());
                getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(phase == null ? engine.combat().damage() : phase.damage());
            }
        }
        super.customServerAiStep(level);
        controller.gripping = trees.gripping();
        controller.resting = trees.resting();
    }
    @Override public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
        return spec().engine().fallDamage() && super.causeFallDamage(distance, multiplier, source);
    }
    // The inherited land checks reject liquid and score dark water as unsuitable.
    @Override public boolean checkSpawnRules(LevelAccessor level, EntitySpawnReason reason) {
        return spec().spawnsInWater() ? level.getFluidState(blockPosition()).is(FluidTags.WATER)
            : super.checkSpawnRules(level, reason);
    }
    @Override public boolean checkSpawnObstruction(LevelReader level) {
        return spec().spawnsInWater() ? level.isUnobstructed(this) : super.checkSpawnObstruction(level);
    }
    // Match the Studio baby mesh, interaction box and projectile origins.
    @Override public float getAgeScale() { return isBaby() ? .55f : 1; }
    @Override public boolean canBreatheUnderwater() { return spec().engine().aquatic() || super.canBreatheUnderwater(); }
    public int spatialPose() { return controller.pose(); }
    private void steer(ServerLevel level) {
        var motion = controller.spatial;
        var velocity = motion.steer(new Vector3d(getX(), getY(), getZ()), getAttributeValue(Attributes.MOVEMENT_SPEED),
            isOrderedToSit() || isInSittingPose() || isPassenger() || isInLove(), controller.events.paused(tickCount), new SpatialMotion.Terrain() {
                public boolean clear(double x, double y, double z) {
                    return level.noCollision(StudioMob.this, getBoundingBox().expandTowards(x, y, z));
                }
                public boolean water(double x, double y, double z) {
                    return level.getFluidState(BlockPos.containing(getX()+x, getY()+y+.05, getZ()+z)).is(FluidTags.WATER);
                }
            });
        setNoGravity(motion.suspended());
        if (motion.pose() != 0) resetFallDistance();
        if (velocity == null) return;
        setDeltaMovement(velocity.x, velocity.y, velocity.z);
        if (Math.hypot(velocity.x, velocity.z) > .01) {
            setYRot((float)Math.toDegrees(Math.atan2(-velocity.x, velocity.z)));
            setYBodyRot(getYRot());
        }
    }
    private boolean hold() {
        return !isPassenger() && (spatialPose() != 0 || !isInWater() && (spec().engine().hopOnly() || controller.events.paused(tickCount)));
    }
    @Override public void travel(Vec3 input) { super.travel(hold() ? Vec3.ZERO : input); }
    @Override public void jumpFromGround() { if (!hold()) super.jumpFromGround(); }
    @Override public boolean shouldTryTeleportToOwner() {
        return !spec().engine().directed() && !spec().engine().hopOnly() && super.shouldTryTeleportToOwner();
    }
    private void effects(ServerLevel level) {
        controller.events.drain(tickCount, a -> {
            if (a.type().equals("sound")) {
                playSound(switch (a.value()) {
                    case "pop" -> SoundEvents.ITEM_PICKUP;
                    case "jump" -> SoundEvents.RABBIT_JUMP;
                    default -> SoundEvents.AMETHYST_BLOCK_CHIME;
                }, .7f, 1);
            } else {
                var particle = switch (a.value()) {
                    case "snow" -> ParticleTypes.SNOWFLAKE;
                    case "heart" -> ParticleTypes.HEART;
                    case "smoke" -> ParticleTypes.SMOKE;
                    default -> ParticleTypes.CLOUD;
                };
                level.sendParticles(particle, getX(), getY() + .2, getZ(), 8, .25, .1, .25, .02);
            }
        });
    }
    @Override public boolean doHurtTarget(ServerLevel level, Entity target) {
        controller.events.fire("attack", tickCount);
        boolean hit = super.doHurtTarget(level, target);
        controller.events.fire(hit ? "hit" : "miss", tickCount);
        return hit;
    }
    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        boolean hurt = super.hurtServer(level, source, amount);
        if (hurt && isAlive()) {
            if (controller.spatial != null) controller.spatial.interrupt();
            controller.events.fire("hurt", tickCount);
        }
        return hurt;
    }
    @Override public void die(DamageSource source) {
        if (level() instanceof ServerLevel server) {
            controller.events.fire("death", tickCount);
            effects(server);
        }
        if (controller.spatial != null) {
            controller.spatial.sync(0);
            setNoGravity(false);
        }
        super.die(source);
    }
    @Override public void tick() {
        super.tick();
        // Include the one-shot clock so late trackers don't start from frame zero.
        if (level().isClientSide()) {
            int packed = entityData.get(ACTION);
            if (controller.spatial != null) controller.spatial.sync(packed >>> 18);
            if (spec().engine().trees()) {
                controller.gripping = (packed >>> 18) == SpatialMotion.CLIMB;
                controller.resting = (packed >>> 18) == 8;
            }
            controller.sync((packed >>> 12) & 63, packed & 4095, tickCount);
        } else {
            if (isDeadOrDying() && level() instanceof ServerLevel server) effects(server);
            var state = controller.state(tickCount, isInSittingPose(), !onGround(), 0, (double)getHealth() / getMaxHealth());
            entityData.set(ACTION, ((controller.resting ? 8 : spatialPose()) << 18) | (state.action() << 12) | state.elapsed());
        }
    }
    public CreatureEngine.Playback playback(float delta, float speed) {
        if (isPassenger()) speed = 0;
        return controller.playback(tickCount + delta, isInSittingPose(), !isPassenger() && !onGround() && !isInWater(), speed > .02f, speed > .65f);
    }
    private Spec spec() { return TYPES.get(getType()); }

    @Override protected void registerGoals() {
        if (spec().engine().floats()) goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new SitWhenOrderedToGoal(this));
        if (!spec().breed().equals("none")) goalSelector.addGoal(2, new BreedGoal(this, 1));
        if (spec().engine().directed()) return;
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.2, true));
        if (spec().engine().follows()) goalSelector.addGoal(4, new FollowOwnerGoal(this, 1.1, 8, 2));
        if (spec().engine().wanders()) goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, .9));
        if (spec().engine().wanders() || spec().engine().follows())
            goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8));
        if (!spec().temperament().equals("Passive")) targetSelector.addGoal(1, new HurtByTargetGoal(this));
        if (spec().temperament().equals("Hostile")) targetSelector.addGoal(2, new NearestAttackableTargetGoal<Player>(this, Player.class, true) {
            @Override public boolean canUse() { return !isTame() && super.canUse(); }
        });
    }

    private boolean matches(ItemStack stack, String item) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("minecraft:" + item);
    }
    @Override public boolean isFood(ItemStack stack) { return matches(stack, spec().breed()); }
    @Override public boolean canMate(Animal other) { return other.getType() == getType() && super.canMate(other); }
    @Override public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob partner) {
        var baby = (StudioMob) getType().create(level, EntitySpawnReason.BREEDING);
        if (baby != null && partner.getType() == getType()) baby.family.born(getUUID(), partner.getUUID());
        return baby;
    }
    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!isTame() && matches(stack, spec().tame())) {
            if (!level().isClientSide()) {
                stack.consume(1, player);
                tame(player);
                controller.events.fire("tamed", tickCount);
                setTarget(null);
            }
            return InteractionResult.SUCCESS;
        }
        if (isTame() && isOwnedBy(player) && spec().hasCollar() && stack.is(ItemTags.DYES)) {
            DyeColor dye = stack.get(DataComponents.DYE);
            if (dye != null && dye != collarColor()) {
                if (!level().isClientSide()) {
                    entityData.set(COLLAR, dye.getId());
                    stack.consume(1, player);
                }
                return InteractionResult.SUCCESS;
            }
        }
        if (isOwnedBy(player) && stack.isEmpty()) {
            if (!level().isClientSide()) {
                boolean pet = player.isShiftKeyDown() && spec().handles("petted");
                if (!pet) setOrderedToSit(!isOrderedToSit());
                controller.events.fire(pet ? "petted" : "commanded", tickCount);
            }
            return InteractionResult.SUCCESS;
        }
        boolean food = isFood(stack);
        var result = super.mobInteract(player, hand);
        if (!level().isClientSide() && food && result.consumesAction()) controller.events.fire("fed", tickCount);
        return result;
    }
    @Override protected void dropCustomDeathLoot(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (!spec().drop().equals("none")) spawnAtLocation(level, BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(spec().drop())));
    }
}
