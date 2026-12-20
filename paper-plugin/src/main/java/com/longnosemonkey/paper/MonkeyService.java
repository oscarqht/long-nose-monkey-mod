package com.longnosemonkey.paper;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.entity.ai.VanillaGoal;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.longnosemonkey.paper.geyser.GeyserBridge;
import com.longnosemonkey.paper.rig.RigManager;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.EntityEffect;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.SoundGroup;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Turns tagged vanilla wolves into Long-Nose Monkeys and implements the Fabric mod's behaviour on
 * top of the wolf's own taming, sitting, following, defending, collar, breeding and baby logic.
 */
public final class MonkeyService implements Listener {
	private static final String SOUND_PREFIX = "longnosemonkey:entity.long_nose_monkey.";
	public static final Component NAME = Component.text("Long-Nose Monkey");

	private final Plugin plugin;
	private final MonkeyRegistry registry;
	private final RigManager rigs;
	private final Viewers viewers;
	private final GeyserBridge geyser;
	private final SpawnEggs eggs;
	private final boolean bedrockFeedByAttack;
	private final Random random = new Random();
	private final Map<UUID, State> states = new HashMap<>();
	private final Map<UUID, double[]> playerPos = new HashMap<>();
	private final Map<UUID, double[]> playerMotion = new HashMap<>();
	private final Map<UUID, Long> handledTick = new HashMap<>();
	private long tick;

	private static final class State {
		final Wolf wolf;
		final PaperWildlife wildlife;
		int ambient;
		double stepDistance;
		double lastX, lastY, lastZ;
		long lastHurt = -1000;
		Location lastAttacker;

		State(final Wolf wolf, final int ambient) {
			this.wolf = wolf;
			this.wildlife = new PaperWildlife(wolf, null, null);
			this.ambient = ambient;
			this.lastX = wolf.getX();
			this.lastY = wolf.getY();
			this.lastZ = wolf.getZ();
		}
	}

	enum Result { CONSUMED, PASS, VANILLA }

	public MonkeyService(final Plugin plugin, final MonkeyRegistry registry, final RigManager rigs, final Viewers viewers,
		final GeyserBridge geyser, final SpawnEggs eggs, final boolean bedrockFeedByAttack) {
		this.plugin = plugin;
		this.registry = registry;
		this.rigs = rigs;
		this.viewers = viewers;
		this.geyser = geyser;
		this.eggs = eggs;
		this.bedrockFeedByAttack = bedrockFeedByAttack;
	}

	// ------------------------------------------------------------------ identity & lifecycle

	public static boolean isMonkey(final Entity entity) {
		return entity instanceof Wolf wolf && wolf.getPersistentDataContainer().has(MonkeyKeys.MONKEY, PersistentDataType.BYTE);
	}

	public Map<UUID, Wolf> loaded() {
		Map<UUID, Wolf> out = new HashMap<>();
		this.states.forEach((uuid, s) -> out.put(uuid, s.wolf));
		return out;
	}

	/** Spawns a new monkey; the tag is applied before the entity is added (and sent) to clients. */
	public Wolf spawn(final Location location, final CreatureSpawnEvent.SpawnReason reason, final boolean baby, final Consumer<Wolf> extra) {
		return location.getWorld().spawn(location, Wolf.class, reason, wolf -> {
			prepareNew(wolf, baby);
			if (extra != null) {
				extra.accept(wolf);
			}
			this.registry.put(wolf.getUniqueId(), collarState(wolf));
		});
	}

	private void prepareNew(final Wolf wolf, final boolean baby) {
		wolf.getPersistentDataContainer().set(MonkeyKeys.MONKEY, PersistentDataType.BYTE, (byte) 1);
		wolf.setSilent(true);
		wolf.setCollarColor(DyeColor.RED);
		setMaxHealth(wolf, MonkeyRules.WILD_MAX_HEALTH);
		wolf.setHealth(MonkeyRules.WILD_MAX_HEALTH);
		wolf.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(MonkeyRules.ATTACK_DAMAGE);
		if (baby) {
			wolf.setAge(MonkeyRules.BABY_AGE);
		} else {
			wolf.setAdult();
		}
	}

	private static void setMaxHealth(final Wolf wolf, final double value) {
		wolf.getAttribute(Attribute.MAX_HEALTH).setBaseValue(value);
	}

	/** A monkey entered a world (spawned, chunk loaded, plugin reload). */
	public void adopt(final Wolf wolf) {
		if (!wolf.isValid() || this.states.containsKey(wolf.getUniqueId())) {
			return;
		}
		this.registry.put(wolf.getUniqueId(), collarState(wolf));
		this.states.put(wolf.getUniqueId(), new State(wolf, -this.random.nextInt(MonkeyRules.AMBIENT_INTERVAL)));
		wolf.setSilent(true);
		if (NAME.equals(wolf.customName())) {
			// 1.0.0 named every monkey, which Bedrock shows on hover; names are now only used at death.
			wolf.customName(null);
		}
		applyGoals(wolf);
		this.rigs.create(wolf, collarState(wolf));
	}

	private void applyGoals(final Wolf wolf) {
		MobGoals goals = Bukkit.getMobGoals();
		if (goals.hasGoal(wolf, MonkeyGoals.WILD_PANIC)) {
			return;
		}
		// Wolf-only behaviour: begging for bones, avoiding llamas, hunting sheep/rabbits/foxes/turtles
		// and skeletons, anger at players, and the wolf-only (tame pairs) breeding goal.
		goals.removeGoal(wolf, VanillaGoal.WOLF_BEG);
		goals.removeGoal(wolf, VanillaGoal.WOLF_AVOID_ENTITY);
		goals.removeGoal(wolf, VanillaGoal.NON_TAME_RANDOM);
		goals.removeGoal(wolf, VanillaGoal.NEAREST_ATTACKABLE);
		goals.removeGoal(wolf, VanillaGoal.RESET_UNIVERSAL_ANGER);
		goals.removeGoal(wolf, VanillaGoal.BREED);
		goals.addGoal(wolf, 1, new MonkeyGoals.WildPanic(wolf, this));
		goals.addGoal(wolf, 3, new MonkeyGoals.AvoidRushingPlayers(wolf, this));
		goals.addGoal(wolf, 3, new MonkeyGoals.Breed(wolf, this));
		goals.addGoal(wolf, 4, new MonkeyGoals.Tempt(wolf, this));
	}

	public static int collarState(final Wolf wolf) {
		return MonkeyRules.collarState(wolf.isTamed(), wolf.getCollarColor().ordinal());
	}

	/** Push tame/collar changes to Bedrock (entity property) and Java (rig body model). */
	private void sync(final Wolf wolf) {
		int state = collarState(wolf);
		if (this.registry.put(wolf.getUniqueId(), state) && this.geyser != null) {
			this.geyser.pushCollar(wolf.getEntityId(), state);
		}
		this.rigs.refresh(wolf, state);
	}

	@EventHandler
	public void onAdd(final EntityAddToWorldEvent event) {
		if (isMonkey(event.getEntity())) {
			Wolf wolf = (Wolf) event.getEntity();
			this.registry.put(wolf.getUniqueId(), collarState(wolf));
			Bukkit.getScheduler().runTask(this.plugin, () -> adopt(wolf));
		}
	}

	@EventHandler
	public void onRemoveFromWorld(final EntityRemoveFromWorldEvent event) {
		UUID uuid = event.getEntity().getUniqueId();
		if (this.states.remove(uuid) != null) {
			// entities cannot be removed while the world is unloading/removing another one
			Bukkit.getScheduler().runTask(this.plugin, () -> {
				if (!this.states.containsKey(uuid)) {
					this.rigs.remove(uuid);
				}
			});
		}
	}

	@EventHandler
	public void onRemove(final EntityRemoveEvent event) {
		if (event.getCause() != EntityRemoveEvent.Cause.UNLOAD && event.getCause() != EntityRemoveEvent.Cause.PLAYER_QUIT && isMonkey(event.getEntity())) {
			this.registry.remove(event.getEntity().getUniqueId());
		}
	}

	@EventHandler
	public void onQuit(final PlayerQuitEvent event) {
		UUID uuid = event.getPlayer().getUniqueId();
		this.playerPos.remove(uuid);
		this.playerMotion.remove(uuid);
		this.handledTick.remove(uuid);
	}

	// ------------------------------------------------------------------ per-tick work

	public void tick() {
		this.tick++;
		for (Player p : Bukkit.getOnlinePlayers()) {
			Location l = p.getLocation();
			double[] prev = this.playerPos.put(p.getUniqueId(), new double[] {l.getX(), l.getZ()});
			this.playerMotion.put(p.getUniqueId(), prev == null ? new double[2] : new double[] {l.getX() - prev[0], l.getZ() - prev[1]});
		}
		for (State s : new ArrayList<>(this.states.values())) {
			Wolf wolf = s.wolf;
			if (!wolf.isValid()) {
				continue;
			}
			s.wildlife.tick(false);
			double dx = wolf.getX() - s.lastX, dy = wolf.getY() - s.lastY, dz = wolf.getZ() - s.lastZ;
			s.lastX = wolf.getX();
			s.lastY = wolf.getY();
			s.lastZ = wolf.getZ();
			if (wolf.isOnGround()) {
				s.stepDistance += Math.sqrt(dx * dx + dz * dz) * 0.6;
				if (s.stepDistance > 1.0) {
					s.stepDistance = 0.0;
					playStep(wolf);
				}
			}
			if (this.random.nextInt(1000) < s.ambient++) {
				s.ambient = -MonkeyRules.AMBIENT_INTERVAL;
				play(wolf, "ambient", MonkeyRules.SOUND_VOLUME, voicePitch(wolf));
			}
			if (!this.rigs.has(wolf.getUniqueId()) && !wolf.isDead()) {
				this.rigs.create(wolf, collarState(wolf));
			}
			if (this.tick % 20 == 0 && wolf.isAngry()) {
				wolf.setAngry(false);
			}
		}
		this.rigs.tick();
	}

	// ------------------------------------------------------------------ sounds & particles

	private float voicePitch(final Wolf wolf) {
		return (this.random.nextFloat() - this.random.nextFloat()) * 0.2F + (wolf.isAdult() ? 1.0F : 1.5F);
	}

	void play(final Wolf wolf, final String event, final float volume, final float pitch) {
		wolf.getWorld().playSound(wolf.getLocation(), SOUND_PREFIX + event, SoundCategory.NEUTRAL, volume, pitch);
	}

	private void playEat(final Wolf wolf) {
		play(wolf, "eat", 1.0F, 1.0F + (this.random.nextFloat() - this.random.nextFloat()) * 0.2F);
	}

	private void playStep(final Wolf wolf) {
		Block below = wolf.getLocation().subtract(0, 0.2, 0).getBlock();
		if (below.getType().isAir()) {
			return;
		}
		SoundGroup group = below.getBlockData().getSoundGroup();
		Sound step = group.getStepSound();
		wolf.getWorld().playSound(wolf.getLocation(), step, SoundCategory.NEUTRAL, group.getVolume() * 0.15F, group.getPitch());
	}

	/** Entity events (hearts, smoke) reach Bedrock and pack-less clients; rig viewers get particles. */
	private void effect(final Wolf wolf, final EntityEffect effect, final Particle particle) {
		wolf.playEffect(effect);
		Location at = wolf.getLocation().add(0, wolf.isAdult() ? 0.6 : 0.3, 0);
		this.viewers.forEachRigViewer(p -> {
			if (p.getWorld() == at.getWorld() && p.getLocation().distanceSquared(at) < 4096) {
				p.spawnParticle(particle, at, 7, 0.35, 0.35, 0.35, 0.02);
			}
		});
	}

	// ------------------------------------------------------------------ interaction

	@EventHandler(priority = EventPriority.LOW)
	public void onInteract(final PlayerInteractEntityEvent event) {
		Entity clicked = event.getRightClicked();
		Player player = event.getPlayer();
		Wolf wolf;
		boolean viaHitbox = false;
		if (clicked instanceof Interaction hitbox && hitbox.getPersistentDataContainer().has(MonkeyKeys.RIG)) {
			wolf = this.rigs.wolfForHitbox(hitbox.getUniqueId());
			viaHitbox = true;
			event.setCancelled(true);
			if (wolf == null || wolf.isDead()) {
				return;
			}
		} else if (isMonkey(clicked)) {
			wolf = (Wolf) clicked;
		} else {
			if (this.eggs.isEgg(player.getInventory().getItem(event.getHand()))) {
				event.setCancelled(true); // a monkey egg on another mob does nothing
			}
			return;
		}
		event.setCancelled(true);
		Long handled = this.handledTick.get(player.getUniqueId());
		if (event.getHand() == EquipmentSlot.OFF_HAND && handled != null && handled == this.tick) {
			return;
		}
		Result result = interact(player, wolf, event.getHand(), viaHitbox);
		if (result == Result.VANILLA) {
			event.setCancelled(false);
		} else if (result == Result.CONSUMED) {
			this.handledTick.put(player.getUniqueId(), this.tick);
		}
	}

	/** Port of {@code LongNoseMonkey.mobInteract}. */
	Result interact(final Player player, final Wolf wolf, final EquipmentSlot hand, final boolean viaHitbox) {
		ItemStack item = player.getInventory().getItem(hand);
		String id = item.getType().getKey().getKey();
		if (this.eggs.isEgg(item)) {
			if (this.eggs.mayUse(player)) {
				spawn(wolf.getLocation(), CreatureSpawnEvent.SpawnReason.SPAWNER_EGG, true, null);
				consume(player, hand, item);
			}
			return Result.CONSUMED;
		}
		if (item.getType() == Material.LEAD || item.getType() == Material.NAME_TAG || wolf.isLeashed() && player.equals(wolf.getLeashHolder())) {
			return viaHitbox ? leashOrName(player, wolf, hand, item) : Result.VANILLA;
		}
		boolean owner = wolf.isTamed() && player.getUniqueId().equals(wolf.getOwnerUniqueId());
		if (wolf.isTamed()) {
			if (owner) {
				double max = wolf.getAttribute(Attribute.MAX_HEALTH).getValue();
				if (MonkeyRules.isHealingFood(id) && wolf.getHealth() < max) {
					consume(player, hand, item);
					wolf.heal(MonkeyRules.healAmount(id));
					playEat(wolf);
					return Result.CONSUMED;
				}
				int dye = MonkeyRules.dyeId(id);
				if (dye >= 0 && dye != wolf.getCollarColor().ordinal()) {
					consume(player, hand, item);
					wolf.setCollarColor(DyeColor.values()[dye]);
					sync(wolf);
					return Result.CONSUMED;
				}
			}
			Result result = animalInteract(player, wolf, hand, item, id);
			if (result != Result.CONSUMED && owner) {
				wolf.setSitting(!wolf.isSitting());
				wolf.setJumping(false);
				wolf.getPathfinder().stopPathfinding();
				wolf.setTarget(null);
				return Result.CONSUMED;
			}
			return result;
		}
		if (MonkeyRules.isTamingFood(id)) {
			consume(player, hand, item);
			tryTame(player, wolf);
			return Result.CONSUMED;
		}
		return animalInteract(player, wolf, hand, item, id);
	}

	/** Vanilla Animal.mobInteract with melon slices: fall in love, or grow a baby faster. */
	private Result animalInteract(final Player player, final Wolf wolf, final EquipmentSlot hand, final ItemStack item, final String id) {
		if (!MonkeyRules.isBreedingFood(id)) {
			return Result.PASS;
		}
		int age = wolf.getAge();
		if (age == 0 && !wolf.isLoveMode()) {
			consume(player, hand, item);
			wolf.setLoveModeTicks(MonkeyRules.LOVE_TICKS);
			wolf.setBreedCause(player.getUniqueId());
			effect(wolf, EntityEffect.LOVE_HEARTS, Particle.HEART);
			playEat(wolf);
			return Result.CONSUMED;
		}
		if (age < 0) {
			consume(player, hand, item);
			wolf.setAge(MonkeyRules.ageAfterFeeding(age));
			wolf.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, wolf.getLocation().add(0, 0.4, 0), 6, 0.3, 0.3, 0.3);
			playEat(wolf);
			return Result.CONSUMED;
		}
		return Result.PASS;
	}

	/** Leads and name tags used through the Java hitbox (Bedrock players hit the wolf itself). */
	private Result leashOrName(final Player player, final Wolf wolf, final EquipmentSlot hand, final ItemStack item) {
		if (wolf.isLeashed() && player.equals(wolf.getLeashHolder())) {
			wolf.setLeashHolder(null);
			if (player.getGameMode() != GameMode.CREATIVE) {
				wolf.getWorld().dropItemNaturally(wolf.getLocation(), new ItemStack(Material.LEAD));
			}
			return Result.CONSUMED;
		}
		if (item.getType() == Material.LEAD && !wolf.isLeashed()) {
			if (wolf.setLeashHolder(player)) {
				consume(player, hand, item);
			}
			return Result.CONSUMED;
		}
		if (item.getType() == Material.NAME_TAG && item.hasItemMeta() && item.getItemMeta().hasCustomName()) {
			wolf.customName(item.getItemMeta().customName());
			consume(player, hand, item);
			return Result.CONSUMED;
		}
		return Result.PASS;
	}

	private void consume(final Player player, final EquipmentSlot hand, final ItemStack item) {
		if (player.getGameMode() == GameMode.CREATIVE) {
			return;
		}
		item.setAmount(item.getAmount() - 1);
		player.getInventory().setItem(hand, item.getAmount() > 0 ? item : null);
	}

	private void tryTame(final Player player, final Wolf wolf) {
		if (this.random.nextInt(MonkeyRules.TAME_CHANCE_ONE_IN) == 0 && new EntityTameEvent(wolf, player).callEvent()) {
			tame(wolf, player);
		} else {
			effect(wolf, EntityEffect.TAMING_FAILED, Particle.SMOKE);
		}
		playEat(wolf);
	}

	/** Tames for {@code owner} and orders it to sit (hearts); max health 10 -> 30. */
	public void tame(final Wolf wolf, final OfflinePlayer owner) {
		wolf.setTamed(true);
		wolf.setOwner(owner);
		setMaxHealth(wolf, MonkeyRules.TAME_MAX_HEALTH);
		wolf.setHealth(MonkeyRules.TAME_MAX_HEALTH);
		wolf.getPathfinder().stopPathfinding();
		wolf.setTarget(null);
		wolf.setSitting(true);
		effect(wolf, EntityEffect.TAMING_SUCCEEDED, Particle.HEART);
		sync(wolf);
	}

	// ------------------------------------------------------------------ breeding

	boolean canMate(final Wolf self, final Wolf other) {
		return other != self && isMonkey(other) && other.isValid() && other.isAdult() && self.isAdult()
			&& !self.isSitting() && !other.isSitting() && self.isLoveMode() && other.isLoveMode();
	}

	void breed(final Wolf a, final Wolf b) {
		if (!canMate(a, b)) {
			return;
		}
		UUID feederId = a.getBreedCause() != null ? a.getBreedCause() : b.getBreedCause();
		Player feeder = feederId == null ? null : Bukkit.getPlayer(feederId);
		boolean tame = a.isTamed() && b.isTamed();
		Wolf baby = spawn(a.getLocation(), CreatureSpawnEvent.SpawnReason.BREEDING, true, w -> {
			PaperWildlife.born(w, a, b);
			if (tame) {
				UUID owner = MonkeyRules.babyOwner(feederId, a.getOwnerUniqueId(), b.getOwnerUniqueId());
				w.setTamed(true);
				w.setOwner(Bukkit.getOfflinePlayer(owner));
				setMaxHealth(w, MonkeyRules.TAME_MAX_HEALTH);
				w.setHealth(MonkeyRules.TAME_MAX_HEALTH);
				w.setCollarColor(mixedCollar(a, b));
			}
		});
		int xp = this.random.nextInt(7) + 1;
		EntityBreedEvent breedEvent = new EntityBreedEvent(baby, a, b, feeder, null, xp);
		if (!breedEvent.callEvent()) {
			baby.remove();
			return;
		}
		a.setAge(MonkeyRules.BREED_COOLDOWN_TICKS);
		b.setAge(MonkeyRules.BREED_COOLDOWN_TICKS);
		a.setLoveModeTicks(0);
		b.setLoveModeTicks(0);
		effect(a, EntityEffect.LOVE_HEARTS, Particle.HEART);
		if (breedEvent.getExperience() > 0 && Boolean.TRUE.equals(a.getWorld().getGameRuleValue(GameRules.MOB_DROPS))) {
			a.getWorld().spawn(a.getLocation(), ExperienceOrb.class, orb -> orb.setExperience(breedEvent.getExperience()));
		}
		sync(baby);
	}

	/** Vanilla DyeColor.getMixedColor: the crafting result of both dyes, else one at random. */
	private DyeColor mixedCollar(final Wolf a, final Wolf b) {
		DyeColor ca = a.getCollarColor(), cb = b.getCollarColor();
		if (ca == cb) {
			return ca;
		}
		try {
			ItemStack[] matrix = new ItemStack[9];
			matrix[0] = new ItemStack(Material.valueOf(ca.name() + "_DYE"));
			matrix[1] = new ItemStack(Material.valueOf(cb.name() + "_DYE"));
			Recipe recipe = Bukkit.getCraftingRecipe(matrix, a.getWorld());
			if (recipe != null) {
				int dye = MonkeyRules.dyeId(recipe.getResult().getType().getKey().getKey());
				if (dye >= 0) {
					return DyeColor.values()[dye];
				}
			}
		} catch (RuntimeException ignored) {
			// fall back to a random parent colour
		}
		return this.random.nextBoolean() ? ca : cb;
	}

	@EventHandler(ignoreCancelled = true)
	public void onVanillaBreed(final EntityBreedEvent event) {
		// a vanilla wolf must never pair with a monkey (our own breeding goal fires its event with a monkey baby)
		if (isMonkey(event.getMother()) != isMonkey(event.getFather()) || isMonkey(event.getMother()) && !isMonkey(event.getEntity())) {
			event.setCancelled(true);
		}
	}

	// ------------------------------------------------------------------ combat

	boolean recentlyHurt(final Wolf wolf, final int ticks) {
		State s = this.states.get(wolf.getUniqueId());
		return s != null && this.tick - s.lastHurt <= ticks;
	}

	Location lastAttackerLocation(final Wolf wolf) {
		State s = this.states.get(wolf.getUniqueId());
		return s == null ? null : s.lastAttacker;
	}

	boolean holdingFood(final Player p) {
		return MonkeyRules.isHealingFood(p.getInventory().getItemInMainHand().getType().getKey().getKey())
			|| MonkeyRules.isHealingFood(p.getInventory().getItemInOffHand().getType().getKey().getKey());
	}

	boolean frightens(final Wolf wolf, final Player p) {
		double[] motion = this.playerMotion.getOrDefault(p.getUniqueId(), new double[2]);
		Location pl = p.getLocation(), wl = wolf.getLocation();
		return MonkeyRules.isFrightening(wolf.isTamed(), holdingFood(p), p.isSprinting(), motion[0], motion[1],
			wl.getX() - pl.getX(), wl.getZ() - pl.getZ());
	}

	/**
	 * Monkeys carry no name (Bedrock would show it on hover), so vanilla death messages would say
	 * "Wolf". Name the monkey only for the instant it, or a player it hits, dies; cleared next tick.
	 */
	private void nameForDeathMessage(final Wolf wolf) {
		if (wolf.customName() != null) {
			return;
		}
		wolf.customName(NAME);
		Bukkit.getScheduler().runTask(this.plugin, () -> {
			if (wolf.isValid() && NAME.equals(wolf.customName())) {
				wolf.customName(null);
			}
		});
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onLethalDamage(final EntityDamageEvent event) {
		if (event.getEntity() instanceof Wolf wolf && isMonkey(wolf) && wolf.getHealth() - event.getFinalDamage() <= 0) {
			nameForDeathMessage(wolf);
		} else if (event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Wolf wolf && isMonkey(wolf)
			&& event.getEntity() instanceof LivingEntity victim && victim.getHealth() - event.getFinalDamage() <= 0) {
			nameForDeathMessage(wolf);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDamage(final EntityDamageEvent event) {
		if (!(event.getEntity() instanceof Wolf wolf) || !isMonkey(wolf)) {
			return;
		}
		State s = this.states.get(wolf.getUniqueId());
		if (s != null) {
			s.lastHurt = this.tick;
			s.wildlife.hurt();
			s.lastAttacker = event instanceof EntityDamageByEntityEvent byEntity ? byEntity.getDamager().getLocation() : null;
		}
		if (wolf.getHealth() - event.getFinalDamage() > 0) {
			play(wolf, "hurt", MonkeyRules.SOUND_VOLUME, voicePitch(wolf));
		}
	}

	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
	public void onBedrockFeedByAttack(final EntityDamageByEntityEvent event) {
		if (!this.bedrockFeedByAttack || !(event.getDamager() instanceof Player player) || !isMonkey(event.getEntity()) || !this.viewers.isBedrock(player)) {
			return;
		}
		String id = player.getInventory().getItemInMainHand().getType().getKey().getKey();
		if (MonkeyRules.isHealingFood(id) || MonkeyRules.dyeId(id) >= 0) {
			event.setCancelled(true);
			interact(player, (Wolf) event.getEntity(), EquipmentSlot.HAND, false);
		}
	}

	/** Java players hit the rig's interaction hitbox; forward it as a real attack on the monkey. */
	@EventHandler(priority = EventPriority.LOW)
	public void onHitboxAttack(final PrePlayerAttackEntityEvent event) {
		if (event.getAttacked() instanceof Interaction hitbox && hitbox.getPersistentDataContainer().has(MonkeyKeys.RIG)) {
			event.setCancelled(true);
			Wolf wolf = this.rigs.wolfForHitbox(hitbox.getUniqueId());
			if (wolf != null && wolf.isValid() && !wolf.isDead()) {
				event.getPlayer().attack(wolf);
			}
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onDeath(final EntityDeathEvent event) {
		if (event.getEntity() instanceof Wolf wolf && isMonkey(wolf)) {
			play(wolf, "death", MonkeyRules.SOUND_VOLUME, voicePitch(wolf));
		}
	}

	/** Wild monkeys never fight back; tame ones only defend (owner goals) or retaliate. */
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onTarget(final EntityTargetLivingEntityEvent event) {
		if (event.getTarget() == null || !isMonkey(event.getEntity())) {
			return;
		}
		Wolf wolf = (Wolf) event.getEntity();
		EntityTargetEvent.TargetReason reason = event.getReason();
		boolean allowed = wolf.isTamed() && (reason == EntityTargetEvent.TargetReason.OWNER_ATTACKED_TARGET
			|| reason == EntityTargetEvent.TargetReason.TARGET_ATTACKED_OWNER
			|| reason == EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY
			|| reason == EntityTargetEvent.TargetReason.CUSTOM);
		if (!allowed || event.getTarget() instanceof Wolf other && isMonkey(other) && other.isTamed()
			&& other.getOwnerUniqueId() != null && other.getOwnerUniqueId().equals(wolf.getOwnerUniqueId())) {
			event.setCancelled(true);
		}
	}

	public int loadedCount() {
		return this.states.size();
	}

	public static LivingEntity asLiving(final Entity e) {
		return e instanceof LivingEntity l ? l : null;
	}
}
