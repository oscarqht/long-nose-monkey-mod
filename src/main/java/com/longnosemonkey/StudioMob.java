package com.longnosemonkey;

import com.longnosemonkey.CreaturePack.Spec;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.biome.v1.*;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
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
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

public final class StudioMob extends TamableAnimal {
    public static final Map<EntityType<StudioMob>, Spec> TYPES = new LinkedHashMap<>();

    public static void init() {
        var loader = FabricLoader.getInstance();
        var definitions = loader.getModContainer(LongNoseMonkeyMod.MOD_ID).orElseThrow()
            .findPath("studio/creatures.json").orElseGet(() -> loader.getConfigDir().resolve("creatures.json"));
        for (Spec s : CreaturePack.load(definitions)) {
            var key = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("studio", s.id()));
            var type = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(StudioMob::new, MobCategory.CREATURE).sized(s.worldWidth(), s.worldHeight()).build(key));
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
                    default -> Biomes.FOREST;
                };
                SpawnPlacements.register(type, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Animal::checkAnimalSpawnRules);
                BiomeModifications.addSpawn(BiomeSelectors.includeByKey(biome), MobCategory.CREATURE, type, 6, 1, 3);
            }
        }
    }

    private final CreatureEngine.Controller controller;
    private boolean swinging;
    private CreatureEngine.Phase phase;
    private boolean initialized;

    private StudioMob(EntityType<? extends StudioMob> type, Level world) {
        super(type, world);
        controller = new CreatureEngine.Controller(spec());
    }
    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        var engine = spec().engine();
        if (engine.movement() != null) {
            double up = controller.hop(tickCount, onGround(), !getNavigation().isDone(),
                isOrderedToSit() || isInSittingPose() || isInWater() || isPassenger() || getDeltaMovement().y > 0);
            if (up > 0) {
                var v = getDeltaMovement();
                setDeltaMovement(v.x, up, v.z);
            }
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
    }
    @Override public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
        return spec().engine().fallDamage() && super.causeFallDamage(distance, multiplier, source);
    }
    @Override public void handleDamageEvent(DamageSource source) {
        super.handleDamageEvent(source);
        controller.react("hurt", tickCount);
    }
    @Override public void tick() {
        super.tick();
        if (level().isClientSide()) {
            if (!swinging && isSwinging()) controller.react("attack", tickCount);
            swinging = isSwinging();
        }
    }
    public CreatureEngine.Playback playback(float delta, float speed) {
        return controller.playback(tickCount + delta, isInSittingPose(), !onGround() && !isInWater(), speed > .02f, speed > .65f);
    }
    private Spec spec() { return TYPES.get(getType()); }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new SitWhenOrderedToGoal(this));
        goalSelector.addGoal(2, new BreedGoal(this, 1));
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.2, true));
        if (spec().engine().follows()) goalSelector.addGoal(4, new FollowOwnerGoal(this, 1.1, 8, 2));
        if (spec().engine().wanders()) goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, .9));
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
        return (StudioMob) getType().create(level, EntitySpawnReason.BREEDING);
    }
    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!isTame() && matches(stack, spec().tame())) {
            if (!level().isClientSide()) {
                stack.consume(1, player);
                tame(player);
                setTarget(null);
            }
            return InteractionResult.SUCCESS;
        }
        if (isOwnedBy(player) && stack.isEmpty()) {
            if (!level().isClientSide()) setOrderedToSit(!isOrderedToSit());
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }
    @Override protected void dropCustomDeathLoot(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (!spec().drop().equals("none")) spawnAtLocation(level, BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(spec().drop())));
    }
}
