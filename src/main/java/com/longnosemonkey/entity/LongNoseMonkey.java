package com.longnosemonkey.entity;

import com.longnosemonkey.registry.ModEntities;
import com.longnosemonkey.registry.ModSounds;
import com.longnosemonkey.registry.ModTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import com.longnosemonkey.WildlifeAnimal;
import com.longnosemonkey.CreatureEngine;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.SitWhenOrderedToGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Long-Nose (proboscis) Monkey.
 *
 * <ul>
 *   <li>Wild: skittish like an ocelot - flees players that rush towards it unless they hold its food,
 *       panics when hurt, can be tempted with apples / melon slices.</li>
 *   <li>Taming: feed apples; each apple has a 1 in 3 chance (hearts on success, smoke on failure).</li>
 *   <li>Tamed: follows and teleports to its owner, sits/stands on right-click, defends its owner,
 *       heals from apples / melon slices, wears a dyeable collar.</li>
 *   <li>Breeding: melon slices, wild or tame. A baby is tame only when both parents are tame.</li>
 * </ul>
 */
public class LongNoseMonkey extends WildlifeAnimal {
	@Override protected CreatureEngine.Behavior behavior() { return CreatureEngine.Behavior.MONKEY; }
	private static final EntityDataAccessor<Integer> DATA_COLLAR_COLOR = SynchedEntityData.defineId(LongNoseMonkey.class, EntityDataSerializers.INT);
	private static final DyeColor DEFAULT_COLLAR_COLOR = DyeColor.RED;
	public static final double WILD_MAX_HEALTH = 10.0;
	public static final double TAME_MAX_HEALTH = 30.0;
	public static final int TAME_CHANCE_ONE_IN = 3;

	public LongNoseMonkey(final EntityType<? extends LongNoseMonkey> type, final Level level) {
		super(type, level);
		this.setTame(false, false);
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Animal.createAnimalAttributes()
			.add(Attributes.MAX_HEALTH, WILD_MAX_HEALTH)
			.add(Attributes.MOVEMENT_SPEED, 0.3)
			.add(Attributes.ATTACK_DAMAGE, 3.0)
			.add(Attributes.FOLLOW_RANGE, 16.0);
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(1, new FloatGoal(this));
		// wild monkeys flee from any attack; tame ones only from fire, lava, etc. (they fight back instead)
		this.goalSelector.addGoal(1, new PanicGoal(this, 1.5,
			mob -> ((LongNoseMonkey) mob).isTame() ? DamageTypeTags.PANIC_ENVIRONMENTAL_CAUSES : DamageTypeTags.PANIC_CAUSES));
		this.goalSelector.addGoal(2, new SitWhenOrderedToGoal(this));
		this.goalSelector.addGoal(3, new AvoidRushingPlayersGoal(this));
		// like cows: an animal in love keeps looking for its mate even while the player still holds food
		this.goalSelector.addGoal(3, new BreedGoal(this, 1.0));
		this.goalSelector.addGoal(4, new TemptGoal(this, 0.8, stack -> stack.is(ModTags.MONKEY_FOOD), true));
		this.goalSelector.addGoal(5, new LeapAtTargetGoal(this, 0.35F));
		this.goalSelector.addGoal(6, new MeleeAttackGoal(this, 1.25, true));
		this.goalSelector.addGoal(7, new FollowOwnerGoal(this, 1.1, 8.0F, 2.0F));
		this.goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 0.9));
		this.goalSelector.addGoal(10, new LookAtPlayerGoal(this, Player.class, 8.0F));
		this.goalSelector.addGoal(10, new RandomLookAroundGoal(this));
		this.targetSelector.addGoal(1, new OwnerHurtByTargetGoal(this));
		this.targetSelector.addGoal(2, new OwnerHurtTargetGoal(this));
		this.targetSelector.addGoal(3, new HurtByTargetGoal(this) {
			@Override
			public boolean canUse() {
				return LongNoseMonkey.this.isTame() && super.canUse();
			}
		});
	}

	// ------------------------------------------------------------------ data / persistence

	@Override
	protected void defineSynchedData(final SynchedEntityData.Builder entityData) {
		super.defineSynchedData(entityData);
		entityData.define(DATA_COLLAR_COLOR, DEFAULT_COLLAR_COLOR.getId());
	}

	@Override
	protected void addAdditionalSaveData(final ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.store("CollarColor", DyeColor.LEGACY_ID_CODEC, this.getCollarColor());
	}

	@Override
	protected void readAdditionalSaveData(final ValueInput input) {
		super.readAdditionalSaveData(input);
		this.setCollarColor(input.read("CollarColor", DyeColor.LEGACY_ID_CODEC).orElse(DEFAULT_COLLAR_COLOR));
	}

	public DyeColor getCollarColor() {
		return DyeColor.byId(this.entityData.get(DATA_COLLAR_COLOR));
	}

	public void setCollarColor(final DyeColor color) {
		this.entityData.set(DATA_COLLAR_COLOR, color.getId());
	}

	@Override
	protected void applyTamingSideEffects() {
		if (this.isTame()) {
			this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TAME_MAX_HEALTH);
			this.setHealth((float) TAME_MAX_HEALTH);
		} else {
			this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(WILD_MAX_HEALTH);
		}
	}

	// ------------------------------------------------------------------ food & interaction

	/** Breeding food (vanilla {@link Animal} logic uses this). */
	@Override
	public boolean isFood(final ItemStack itemStack) {
		return itemStack.is(ModTags.MONKEY_BREEDING_FOOD);
	}

	public static boolean isHealingFood(final ItemStack itemStack) {
		return itemStack.is(ModTags.MONKEY_FOOD);
	}

	public static boolean isTamingFood(final ItemStack itemStack) {
		return itemStack.is(ModTags.MONKEY_TAMING_FOOD);
	}

	@Override
	public InteractionResult mobInteract(final Player player, final InteractionHand hand) {
		ItemStack itemStack = player.getItemInHand(hand);
		if (this.isTame()) {
			if (this.isOwnedBy(player)) {
				if (isHealingFood(itemStack) && this.getHealth() < this.getMaxHealth()) {
					if (!this.level().isClientSide()) {
						this.feed(player, hand, itemStack, 2.0F, 2.0F);
					}
					return InteractionResult.SUCCESS;
				}

				if (itemStack.is(ItemTags.DYES)) {
					DyeColor color = itemStack.get(DataComponents.DYE);
					if (color != null && color != this.getCollarColor()) {
						if (!this.level().isClientSide()) {
							this.setCollarColor(color);
							itemStack.consume(1, player);
						}
						return InteractionResult.SUCCESS;
					}
				}
			}

			InteractionResult result = super.mobInteract(player, hand); // breeding with melon slices
			if (!result.consumesAction() && this.isOwnedBy(player)) {
				this.setOrderedToSit(!this.isOrderedToSit());
				this.jumping = false;
				this.navigation.stop();
				this.setTarget(null);
				return InteractionResult.SUCCESS.withoutItem();
			}
			return result;
		}

		if (isTamingFood(itemStack)) {
			if (!this.level().isClientSide()) {
				itemStack.consume(1, player);
				this.tryToTame(player);
				return InteractionResult.SUCCESS_SERVER;
			}
			return InteractionResult.SUCCESS;
		}

		return super.mobInteract(player, hand);
	}

	private void tryToTame(final Player player) {
		if (this.random.nextInt(TAME_CHANCE_ONE_IN) == 0) {
			this.tameBy(player);
		} else {
			this.level().broadcastEntityEvent(this, (byte) 6); // smoke particles
		}
		this.playEatingSound();
	}

	/** Tames the monkey for {@code player} and orders it to sit (hearts are shown to clients). */
	public void tameBy(final Player player) {
		this.tame(player);
		this.navigation.stop();
		this.setTarget(null);
		this.setOrderedToSit(true);
		this.level().broadcastEntityEvent(this, (byte) 7); // heart particles
	}

	/** Ocelot-like skittishness: is {@code entity} a player rushing at us without food in hand? */
	public boolean isFrightenedBy(final LivingEntity entity) {
		if (!(entity instanceof Player player) || this.isTame()) {
			return false;
		}
		if (isHealingFood(player.getMainHandItem()) || isHealingFood(player.getOffhandItem())) {
			return false;
		}
		if (player.isSprinting()) {
			return true;
		}
		Vec3 moved = new Vec3(player.getX() - player.xo, 0.0, player.getZ() - player.zo);
		Vec3 towardsUs = new Vec3(this.getX() - player.getX(), 0.0, this.getZ() - player.getZ());
		if (towardsUs.lengthSqr() < 1.0E-4) {
			return true;
		}
		// faster than sneaking straight at the monkey
		return moved.dot(towardsUs.normalize()) > 0.1;
	}

	// ------------------------------------------------------------------ combat

	@Override
	public boolean hurtServer(final ServerLevel level, final DamageSource source, final float damage) {
		if (this.isInvulnerableTo(level, source)) {
			return false;
		}
		this.setOrderedToSit(false);
		return super.hurtServer(level, source, damage);
	}

	@Override
	public boolean wantsToAttack(final LivingEntity target, final LivingEntity owner) {
		if (target instanceof Creeper || target instanceof Ghast || target instanceof ArmorStand) {
			return false;
		}
		if (target instanceof LongNoseMonkey monkey) {
			return !monkey.isTame() || monkey.getOwner() != owner;
		}
		if (target instanceof Player targetPlayer && owner instanceof Player ownerPlayer && !ownerPlayer.canHarmPlayer(targetPlayer)) {
			return false;
		}
		if (target instanceof AbstractHorse horse && horse.isTamed()) {
			return false;
		}
		return !(target instanceof TamableAnimal animal && animal.isTame());
	}

	// ------------------------------------------------------------------ breeding

	@Override
	public @Nullable LongNoseMonkey getBreedOffspring(final ServerLevel level, final AgeableMob partner) {
		LongNoseMonkey baby = ModEntities.LONG_NOSE_MONKEY.create(level, EntitySpawnReason.BREEDING);
		if (baby != null && partner instanceof LongNoseMonkey other && this.isTame() && other.isTame()) {
			// Both parents tame: the baby belongs to the player who fed the parents, if they own one of
			// them; otherwise to this parent's owner.
			ServerPlayer feeder = this.getLoveCause() != null ? this.getLoveCause() : other.getLoveCause();
			if (feeder != null && (this.isOwnedBy(feeder) || other.isOwnedBy(feeder))) {
				baby.setOwner(feeder);
			} else {
				baby.setOwnerReference(this.getOwnerReference());
			}
			baby.setTame(true, true);
			baby.setCollarColor(DyeColor.getMixedColor(level, this.getCollarColor(), other.getCollarColor()));
		}
		if (baby != null && partner instanceof LongNoseMonkey) baby.family.born(getUUID(), partner.getUUID());
		return baby;
	}

	@Override
	public boolean canMate(final Animal partner) {
		if (partner == this || !(partner instanceof LongNoseMonkey other)) {
			return false;
		}
		if (this.isInSittingPose() || other.isInSittingPose()) {
			return false;
		}
		return this.isInLove() && other.isInLove();
	}

	// ------------------------------------------------------------------ sounds

	@Override
	protected @Nullable SoundEvent getAmbientSound() {
		return ModSounds.MONKEY_AMBIENT;
	}

	@Override
	protected SoundEvent getHurtSound(final DamageSource source) {
		return ModSounds.MONKEY_HURT;
	}

	@Override
	protected SoundEvent getDeathSound() {
		return ModSounds.MONKEY_DEATH;
	}

	@Override
	protected void playEatingSound() {
		this.playSound(ModSounds.MONKEY_EAT, 1.0F, 1.0F + (this.random.nextFloat() - this.random.nextFloat()) * 0.2F);
	}

	@Override
	protected float getSoundVolume() {
		return 0.8F;
	}

	@Override
	public int getAmbientSoundInterval() {
		return 200;
	}

	// ------------------------------------------------------------------ spawning

	public static boolean checkMonkeySpawnRules(
		final EntityType<LongNoseMonkey> type, final LevelAccessor level, final EntitySpawnReason spawnReason, final BlockPos pos, final RandomSource random
	) {
		return level.getBlockState(pos.below()).is(ModTags.MONKEY_SPAWNABLE_ON) && isBrightEnoughToSpawn(level, pos);
	}

	@Override
	public int getMaxSpawnClusterSize() {
		return 4;
	}

	/** Wild monkeys keep their distance from players who rush at them (and never fight back). */
	private static class AvoidRushingPlayersGoal extends AvoidEntityGoal<Player> {
		private final LongNoseMonkey monkey;

		AvoidRushingPlayersGoal(final LongNoseMonkey monkey) {
			super(monkey, Player.class, 10.0F, 1.1, 1.45,
				entity -> EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(entity) && monkey.isFrightenedBy(entity));
			this.monkey = monkey;
		}

		@Override
		public boolean canUse() {
			return !this.monkey.isTame() && super.canUse();
		}

		@Override
		public boolean canContinueToUse() {
			return !this.monkey.isTame() && super.canContinueToUse();
		}
	}
}
