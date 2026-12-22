package com.longnosemonkey.gametest;

import com.longnosemonkey.LongNoseMonkeyMod;
import com.longnosemonkey.entity.LongNoseMonkey;
import com.longnosemonkey.registry.ModEntities;
import com.longnosemonkey.TreeSequence;
import com.longnosemonkey.WildlifeAnimal;
import com.longnosemonkey.registry.ModItems;
import com.longnosemonkey.StudioMob;
import com.longnosemonkey.registry.ModSounds;
import com.mojang.datafixers.util.Pair;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.sound.sampled.AudioFormat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * End-to-end check of the Long-Nose Monkey in a real 26.3 client + integrated server.
 *
 * <p>Run with {@code ./gradlew runClientGameTest}. Screenshots land in {@code build/run/clientGameTest/screenshots}
 * and a PASS/FAIL report in {@code build/run/clientGameTest/longnosemonkey-test-report.txt}.
 */
public class LongNoseMonkeyClientGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("longnosemonkey-test");
	private static final String[] SOUND_FILES = {"ambient1", "ambient2", "ambient3", "hurt1", "hurt2", "death", "eat1", "eat2"};
	private static final String NATURAL_SPAWN_SEED = "long-nose-monkey";
	private static final double EYE = 1.62;

	private final List<String> report = new ArrayList<>();
	private int failures;

	@Override
	public void runTest(final ClientGameTestContext context) {
		var crowd = System.getenv("STUDIO_CROWD_TEST");
		if (crowd != null) {
			int count = Integer.parseInt(crowd);
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				var server = world.getServer();
				var type = StudioMob.TYPES.keySet().iterator().next();
				server.runCommand("gamemode survival @a");
				server.runCommand("effect give @a resistance 60 4 true");
				context.getInput().lookAt(0, 10);
				context.waitTicks(60);
				server.runOnServer(s -> {
					var pos = player(s).position();
					for (int i = 0; i < count; i++) {
						var mob = type.create(s.overworld(), EntitySpawnReason.COMMAND);
						mob.setPos(pos.x + (i % 6 - 2.5) * 1.4, pos.y, pos.z + 8 + (i / 6 % 4) * 1.5);
						s.overworld().addFreshEntity(mob);
					}
				});
				context.waitTicks(40);
				for (int i = 0; i < 6; i++) {
					context.waitTicks(20);
					System.out.println("STUDIO CROWD " + StudioMob.TYPES.get(type).name() + " fps=" + context.computeOnClient(mc -> mc.getFps())
						+ " mspt=" + server.computeOnServer(s -> s.getAverageTickTimeNanos() / 1e6)
						+ " mobs=" + server.computeOnServer(s -> s.overworld().getEntitiesOfClass(StudioMob.class, player(s).getBoundingBox().inflate(24)).size()));
				}
			}
			return;
		}
		context.getInput().resizeWindow(1280, 720);
		context.runOnClient(mc -> mc.options.fov().set(45));

		if (System.getenv("STUDIO_BABY_TEST") != null) {
			this.checkStudioBaby(context);
			this.writeReport();
			if (this.failures > 0) throw new AssertionError("Studio age model check failed");
			return;
		}

		this.flatWorldTests(context);
		this.naturalSpawnTests(context);

		this.writeReport();
		if (this.failures > 0) {
			throw new AssertionError(this.failures + " Long-Nose Monkey check(s) failed, see longnosemonkey-test-report.txt");
		}
	}

	private void checkStudioBaby(ClientGameTestContext context) {
		var entry = StudioMob.TYPES.entrySet().stream().filter(x -> x.getValue().babyParts() != null)
			.findFirst().orElseThrow(() -> new AssertionError("Missing custom baby fixture"));
		try (var world = context.worldBuilder().create()) {
			var server = world.getServer();
			var child = server.computeOnServer(s -> {
				var level = s.overworld();
				var parent = entry.getKey().create(level, EntitySpawnReason.COMMAND);
				var baby = (StudioMob) parent.getBreedOffspring(level, parent);
				baby.setBaby(true);
				baby.setNoAi(true);
				baby.snapTo(player(s).position().add(2, 0, 0));
				level.addFreshEntity(baby);
				return baby;
			});
			int id = child.getId();
			context.waitTicks(15);
			this.check(context.computeOnClient(mc -> mc.level.getEntity(id) instanceof StudioMob mob
				&& com.longnosemonkey.client.StudioPoseCheck.renders(mc, mob, entry.getValue(), true)),
				"Studio: same-species newborn submits authored baby model");
			server.runOnServer(s -> child.setAge(-2));
			context.waitTicks(15);
			this.check(context.computeOnClient(mc -> mc.level.getEntity(id) instanceof StudioMob mob
				&& com.longnosemonkey.client.StudioPoseCheck.renders(mc, mob, entry.getValue(), false)),
				"Studio: the same entity submits its adult model after maturity");
		}
	}

	// =================================================================================== flat world

	private void checkFrostbun(ClientGameTestContext context, TestServerContext server, EntityType<StudioMob> type, BlockPos origin) {
		var start = Vec3.atBottomCenterOf(origin.offset(-5, 0, -3));
		var mob = server.computeOnServer(s -> spawn(s.overworld(), type, start));
		var target = server.computeOnServer(s -> {
			var pig = spawn(s.overworld(), EntityTypes.PIG, start.add(8, 0, 0));
			pig.setNoAi(true);
			mob.setLastHurtByMob(pig);
			return pig;
		});
		try {
			context.waitTicks(5);
			this.check(server.computeOnServer(s -> target.getHealth() == 10 && mob.getTarget() == target),
				"Studio: Frostbun locks its attacker without hitscan damage");
			context.waitTicks(10);
			this.check(server.computeOnServer(s -> target.getHealth() == 4 && target.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS)),
				"Studio: Frostbun frostball impact deals damage and applies slow once");
			server.runOnServer(s -> mob.setHealth(9));
			context.waitTicks(2);
			this.check(server.computeOnServer(s -> mob.getTarget() == null), "Studio: low health interrupts retaliation");
		} finally {
			server.runOnServer(s -> { target.discard(); mob.discard(); });
		}
	}

	// Exercise the spatial fixture on the server, independently of client animation.
	private void checkSpatial(ClientGameTestContext context, TestServerContext server, EntityType<StudioMob> type, BlockPos origin) {
		var spec = StudioMob.TYPES.get(type);
		var engine = spec.engine();
		var floor = origin.offset(20, 0, 0);
		var start = Vec3.atBottomCenterOf(floor.below(engine.aquatic() ? 2 : 0));
		boolean climb = engine.movement().type().equals("climb");
		var mob = server.computeOnServer(s -> {
			if (engine.aquatic()) {
				for (var pos : BlockPos.betweenClosed(floor.offset(-1,-2,-1), floor.offset(9,-1,1)))
					s.overworld().setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
			} else if (climb) {
				for (var pos : BlockPos.betweenClosed(floor.offset(1,0,-3), floor.offset(1,2,3)))
					s.overworld().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
			}
			return spawn(s.overworld(), type, start);
		});
		var target = server.computeOnServer(s -> {
			var pig = spawn(s.overworld(), EntityTypes.PIG, start.add(8,0,0));
			pig.setNoAi(true);
			mob.setLastHurtByMob(pig);
			return pig;
		});
		try {
			context.waitTicks(10);
			if (engine.aquatic()) {
				this.check(server.computeOnServer(s -> mob.checkSpawnRules(s.overworld(), EntitySpawnReason.NATURAL)
					&& mob.checkSpawnObstruction(s.overworld())), "Studio: underwater spawn checks for " + spec.id());
			}
			int expected = engine.aquatic() ? 6 : climb ? 7 : 5;
			this.check(server.computeOnServer(s -> mob.spatialPose() == expected && mob.isNoGravity() == !climb
				&& (engine.aquatic() ? mob.isInWater() && mob.getX() > start.x + .5 && mob.canBreatheUnderwater()
					: mob.getBoundingBox().minY > start.y + .5)), "Studio: physical " + spec.id() + " movement and gravity");
			if (engine.movement().type().equals("amphibious") || Boolean.TRUE.equals(engine.movement().combatOnly())) {
				server.runOnServer(s -> {
					target.discard();
					if (engine.aquatic()) mob.snapTo(start.x, floor.getY(), start.z + 4, 0, 0);
				});
				context.waitTicks(12);
				this.check(server.computeOnServer(s -> mob.spatialPose() == 0 && !mob.isNoGravity() && mob.onGround()),
					"Studio: " + spec.id() + " resumes native ground physics");
			}
		} finally {
			server.runOnServer(s -> {
				target.discard(); mob.discard();
				if (engine.aquatic()) {
					for (var pos : BlockPos.betweenClosed(floor.offset(-1,-2,-1), floor.offset(9,-1,1)))
						s.overworld().setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
				} else if (climb) {
					for (var pos : BlockPos.betweenClosed(floor.offset(1,0,-3), floor.offset(1,2,3)))
						s.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
				}
			});
		}
	}

	private void checkHopper(ClientGameTestContext context, TestServerContext server, EntityType<StudioMob> type, BlockPos origin) {
		var spec = StudioMob.TYPES.get(type);
		var engine = spec.engine();
		var start = Vec3.atBottomCenterOf(origin.offset(-5, 0, -3));
		var mob = server.computeOnServer(s -> spawn(s.overworld(), type, start));
		try {
			context.waitTicks(3);
			// Measure the actual server hitbox through takeoff, apex and landing, not the rendered model.
			var floor = server.computeOnServer(s -> {
				mob.getNavigation().moveTo(start.x + 10, start.y, start.z, 1);
				return mob.getBoundingBox().minY;
			});
			// Keep the native route alive for a second launch if it has enough room and recovery time.
			boolean repeat = engine.hopOnly() && engine.movement().distance() <= 4 && engine.movement().recovery() >= .3;
			double peak = 0;
			for (int i = 0; i < 30 + 20 * engine.movement().preparation(); i++) {
				context.waitTicks(1);
				double lift = server.computeOnServer(s -> mob.getBoundingBox().minY) - floor;
				if (!repeat && peak == 0 && lift > 0) server.runOnServer(s -> mob.getNavigation().stop());
				peak = Math.max(peak, lift);
				if (peak > 0 && lift == 0) break;
			}
			this.check(Math.abs(peak - engine.movement().jumpHeight()) < .15,
				"Studio: physical hop apex for " + spec.id() + " = " + peak + " blocks");
			this.check(server.computeOnServer(s -> mob.onGround() && Math.abs(mob.getBoundingBox().minY - floor) < .01),
				"Studio: hitbox lands on the ground for " + spec.id());
			if (engine.hopOnly()) {
				var landed = server.computeOnServer(s -> mob.position());
				double distance = landed.x - start.x;
				this.check(Math.abs(distance - engine.movement().distance()) < .08 && Math.abs(landed.z - start.z) < .08,
					"Studio: physical hop forward for " + spec.id() + " = " + distance + " blocks");
				context.waitTicks(5);
				this.check(server.computeOnServer(s -> mob.position().distanceTo(landed) < .001),
					"Studio: no post-landing drift for " + spec.id());
				if (spec.id().equals("hop_only") && spec.clip("custom_bounce") != null) {
					this.check(server.computeOnServer(s -> mob.playback(0, 0).clip() == spec.clip("custom_bounce")),
						"Studio: named landing reaction for " + spec.id());
				}
				if (repeat) {
					var profile = engine.movement();
					boolean lifted = false;
					for (int i = 0; i < 30 + 20 * (profile.preparation() + Math.max(profile.recovery(), profile.hopInterval())); i++) {
						context.waitTicks(1);
						boolean grounded = server.computeOnServer(s -> mob.onGround());
						if (lifted && grounded) break;
						if (!grounded) lifted = true;
					}
					server.runOnServer(s -> mob.getNavigation().stop());
					this.check(lifted && server.computeOnServer(s -> mob.onGround() &&
						mob.position().distanceTo(landed.add(profile.distance(), 0, 0)) < .08),
						"Studio: second forward hop on the same route for " + spec.id());
				}
			}
			if (!engine.fallDamage()) {
				server.runOnServer(s -> mob.snapTo(start.x, floor + 6, start.z, 0, 0));
				context.waitTicks(25);
				this.check(server.computeOnServer(s -> mob.onGround() && mob.getHealth() == mob.getMaxHealth()),
					"Studio: disabled fall damage after a six-block drop for " + spec.id());
			}
			if (!engine.phases().isEmpty()) {
				var phase = engine.phases().getLast();
				server.runOnServer(s -> mob.setHealth((float)(mob.getMaxHealth() * phase.belowHealth() / 2)));
				context.waitTicks(3);
				this.check(server.computeOnServer(s -> mob.getAttribute(Attributes.ATTACK_DAMAGE).getBaseValue() == phase.damage()
					&& mob.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue() == phase.speed()), "Studio: low-health stats for " + spec.id());
				server.runOnServer(s -> mob.setHealth(mob.getMaxHealth()));
				context.waitTicks(3);
				this.check(server.computeOnServer(s -> mob.getAttribute(Attributes.ATTACK_DAMAGE).getBaseValue() == engine.combat().damage()
					&& mob.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue() == spec.speed()), "Studio: restored base stats for " + spec.id());
			}
			if (engine.combat() != null && !spec.temperament().equals("Passive")) {
				this.check(server.computeOnServer(s -> {
					var target = spawn(s.overworld(), EntityTypes.PIG, mob.position().add(1, 0, 0));
					float hp = target.getHealth();
					mob.doHurtTarget(s.overworld(), target);
					double dealt = hp - target.getHealth();
					target.discard();
					return Math.abs(dealt - Math.min(hp, engine.combat().damage())) < .001;
				}), "Studio: melee hit deals configured damage for " + spec.id());
			}
			if (!engine.follows() && !engine.wanders() && !spec.tame().equals("none")) {
				server.runOnServer(s -> {
					mob.tame(player(s));
					mob.setOrderedToSit(false);
					mob.snapTo(start.x - 6, floor, start.z, 0, 0);
					mob.setDeltaMovement(Vec3.ZERO);
				});
				context.waitTicks(30);
				this.check(server.computeOnServer(s -> mob.getNavigation().isDone() && Math.abs(mob.getX() - (start.x - 6)) < .1),
					"Studio: tamed creature stays put with follow and wander disabled for " + spec.id());
				server.runOnServer(s -> {
					mob.setOrderedToSit(true);
					mob.getNavigation().moveTo(start.x, floor, start.z, 1);
				});
				context.waitTicks(5);
				this.check(server.computeOnServer(s -> mob.isInSittingPose() && mob.onGround()), "Studio: sitting prevents hops for " + spec.id());
			}
		} finally {
			server.runOnServer(s -> mob.discard());
		}
	}

	private void checkFamily(ClientGameTestContext context, TestServerContext server, BlockPos root, EntityType<? extends WildlifeAnimal> type) {
		var parent = server.computeOnServer(s -> {
			var level = s.overworld();
			for (int y = 0; y <= 5; y++) level.setBlockAndUpdate(root.above(y), Blocks.JUNGLE_LOG.defaultBlockState());
			level.setBlockAndUpdate(root.above(5).east(), Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
			return spawn(level, type, Vec3.atBottomCenterOf(root.west(4)));
		});
		var child = server.computeOnServer(s -> {
			var level = s.overworld();
			var mate = type.create(level, EntitySpawnReason.COMMAND);
			var baby = (WildlifeAnimal)parent.getBreedOffspring(level, mate);
			baby.setBaby(true);
			baby.snapTo(parent.position().add(0, 0, .7));
			level.addFreshEntity(baby);
			return baby;
		});
		try {
			context.waitTicks(20);
			this.check(server.computeOnServer(s -> child.getVehicle() == parent && parent.getPassengers().size() == 1), "Baby rides its actual parent: " + type);
			server.runOnServer(s -> parent.setLastHurtByMob(player(s)));
			for (int i = 0; i < 25 && !server.computeOnServer(s -> parent.treeStep() == TreeSequence.Step.REST); i++) context.waitTicks(5);
			this.log(server.computeOnServer(s -> "Family at " + parent.position() + " step " + parent.treeStep() + " root " + root));
			this.check(server.computeOnServer(s -> parent.treeStep() == TreeSequence.Step.REST && parent.getY() > root.getY() + 3
				&& child.getVehicle() == parent && child.getY() > parent.getY()), "Parent seeks a tree and carries baby into canopy: " + type);
			server.runOnServer(s -> child.setAge(-11999));
			context.waitTicks(5);
			this.check(server.computeOnServer(s -> child.getVehicle() == parent), "No release in midair: " + type);
			server.runOnServer(s -> parent.setOrderedToSit(true));
			context.waitTicks(55);
			this.check(server.computeOnServer(s -> parent.onGround() && child.onGround() && !child.isPassenger() && child.isAlive()
				&& child.getHealth() == child.getMaxHealth()), "Interrupted climb descends and releases safely: " + type);
		} finally {
			server.runOnServer(s -> {
				child.discard();
				parent.discard();
				for (int y = 0; y <= 5; y++) s.overworld().removeBlock(root.above(y), false);
				s.overworld().removeBlock(root.above(5).east(), false);
			});
		}
	}

	private void flatWorldTests(final ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set 6000");
			server.runCommand("weather clear");
			server.runCommand("gamerule advance_time false");
			server.runCommand("difficulty easy");
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);
			hideHud(context);

			this.checkSounds(context);
			this.checkCreativeTab(context);

			BlockPos origin = server.computeOnServer(s -> player(s).blockPosition());
			this.log("flat world origin " + origin.toShortString());
			checkFamily(context, server, origin.offset(-18, 0, 0), ModEntities.LONG_NOSE_MONKEY);
			for (var entry : StudioMob.TYPES.entrySet()) {
				var engine = entry.getValue().engine();
				if (engine.trees() && engine.behavior().carries() && !engine.behavior().treeSeeking().equals("idle"))
					checkFamily(context, server, origin.offset(-18, 0, 0), entry.getKey());
			}
			server.runOnServer(s -> buildJungleBackdrop(s.overworld(), origin));

			for (var entry : StudioMob.TYPES.entrySet()) {
				var spec = entry.getValue();
				var egg = BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath("studio", spec.id() + "_spawn_egg"));
				this.check(context.computeOnClient(mc -> {
					var stack = new ItemStack(egg);
					return BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(CreativeModeTabs.SPAWN_EGGS).contains(stack)
						&& stack.getHoverName().getString().equals(spec.name() + " Spawn Egg");
				}), "Studio: Creative tab contains named egg for " + spec.name());
				server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(egg)));
				teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 55.0F);
				context.waitTicks(6);
				context.getInput().pressKey(options -> options.keyUse);
				context.waitTicks(10);
				this.check(server.computeOnServer(s -> {
					var mobs = s.overworld().getEntitiesOfClass(StudioMob.class, player(s).getBoundingBox().inflate(8));
					boolean correct = mobs.size() == 1 && mobs.getFirst().getType() == entry.getKey();
					mobs.forEach(StudioMob::discard);
					return correct;
				}), "Studio: right-click spawns " + spec.name());
				if (spec.id().equals("frostbun") && spec.engine().directed()) this.checkFrostbun(context, server, entry.getKey(), origin);
				else if (spec.engine().spatial()) {
					if (List.of("glider", "sentinel", "minnow", "skipper", "gecko").contains(spec.id()))
						this.checkSpatial(context, server, entry.getKey(), origin);
				} else if (spec.engine().movement() != null) this.checkHopper(context, server, entry.getKey(), origin);
			}

			// ------------------------------------------------------------------ spawn egg (real right-click)
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.LONG_NOSE_MONKEY_SPAWN_EGG, 2)));
			teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 55.0F);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			List<UUID> fromEgg = server.computeOnServer(s -> monkeysNear(s.overworld(), Vec3.atCenterOf(origin), 8).stream().map(LongNoseMonkey::getUUID).toList());
			int eggsLeft = server.computeOnServer(s -> player(s).getMainHandItem().getCount());
			com.longnosemonkey.StudioMob.TYPES.forEach((type, spec) -> {
				this.check(server.computeOnServer(s -> {
					var mob = type.create(s.overworld(), EntitySpawnReason.COMMAND);
					return mob != null && mob.getMaxHealth() == spec.health()
						&& mob.getBreedOffspring(s.overworld(), mob).getType() == type;
				}), "Studio: construct " + spec.id() + " with configured health and same-species offspring");
				this.check(server.computeOnServer(s -> {
					var mob = type.create(s.overworld(), EntitySpawnReason.COMMAND);
					if (mob == null) return false;
					for (float scale : new float[]{1, .55f, 1}) {
						mob.setBaby(scale < 1);
						var box = mob.getBoundingBox();
						if (Math.abs(box.getXsize() - spec.worldWidth() * scale) > .0001
							|| Math.abs(box.getZsize() - spec.worldWidth() * scale) > .0001
							|| Math.abs(box.getYsize() - spec.worldHeight() * scale) > .0001) return false;
					}
					var physics = spec.engine().physics();
					return physics == null || physics.stepHeight() == null || Math.abs(mob.getAttributeValue(
						net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT) - physics.stepHeight()) < .0001;
				}), "Studio: native adult/baby collision and step height for " + spec.id());
				if (!spec.animations().isEmpty()) {
					this.check(com.longnosemonkey.client.StudioPoseCheck.matches(spec),
						"Studio: adult and baby model keyframes for " + spec.id() + " (" + spec.animations().size() + " clips)");
				}
			});
			this.check(fromEgg.size() == 1, "right-clicking the ground with the spawn egg spawns exactly one Long-Nose Monkey (found " + fromEgg.size() + ")");
			this.check(eggsLeft == 1, "survival: the used spawn egg is consumed (2 -> " + eggsLeft + ")");
			if (fromEgg.isEmpty()) {
				return;
			}
			UUID adult = fromEgg.getFirst();
			this.check(server.computeOnServer(s -> {
				LongNoseMonkey m = monkey(s, adult);
				return !m.isBaby() && !m.isTame() && m.getMaxHealth() == (float) LongNoseMonkey.WILD_MAX_HEALTH;
			}), "egg-spawned monkey is a wild adult with 10 HP");

			// ------------------------------------------------------------------ adult screenshots
			Vec3 stage = Vec3.atBottomCenterOf(origin.offset(0, 0, 5));
			poseAndShoot(server, context, adult, stage, 2.7, 35.0F, 0.5, "01_adult_wild_three_quarter");
			poseAndShoot(server, context, adult, stage, 2.6, 90.0F, 0.5, "02_adult_wild_profile_long_nose");
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));

			// ------------------------------------------------------------------ wild behaviour: skittish
			this.skittishTest(server, context, adult, origin);

			// ------------------------------------------------------------------ taming with apples
			server.runOnServer(s -> {
				LongNoseMonkey m = monkey(s, adult);
				m.setNoAi(false);
				m.snapTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 2.5, 180.0F, 0.0F);
				player(s).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 64));
			});
			int[] tameResult = server.computeOnServer(s -> {
				ServerPlayer p = player(s);
				LongNoseMonkey m = monkey(s, adult);
				int attempts = 0;
				while (!m.isTame() && attempts < 40) {
					m.mobInteract(p, InteractionHand.MAIN_HAND);
					attempts++;
				}
				return new int[] {attempts, 64 - p.getMainHandItem().getCount()};
			});
			context.waitTicks(10);
			this.check(server.computeOnServer(s -> monkey(s, adult).isTame() && monkey(s, adult).isOwnedBy(player(s))),
				"feeding apples tames the monkey for the feeding player (took " + tameResult[0] + " apple(s), 1-in-3 chance each)");
			this.check(tameResult[1] == tameResult[0], "every taming attempt consumes one apple (" + tameResult[1] + " eaten)");
			this.check(server.computeOnServer(s -> monkey(s, adult).getMaxHealth() == (float) LongNoseMonkey.TAME_MAX_HEALTH),
				"a tamed monkey has 30 max HP");
			this.check(server.computeOnServer(s -> monkey(s, adult).isOrderedToSit() && monkey(s, adult).isInSittingPose()),
				"a freshly tamed monkey sits down");

			// ------------------------------------------------------------------ sit / stand toggle
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
			boolean stood = server.computeOnServer(s -> {
				monkey(s, adult).mobInteract(player(s), InteractionHand.MAIN_HAND);
				return !monkey(s, adult).isOrderedToSit();
			});
			context.waitTicks(3);
			boolean satAgain = server.computeOnServer(s -> {
				monkey(s, adult).mobInteract(player(s), InteractionHand.MAIN_HAND);
				return monkey(s, adult).isOrderedToSit();
			});
			context.waitTicks(5);
			this.check(stood && satAgain, "owner right-click toggles stand / sit");

			// ------------------------------------------------------------------ tamed + collar screenshots
			this.check(server.computeOnServer(s -> monkey(s, adult).getCollarColor() == DyeColor.RED), "default collar colour is red");
			poseAndShoot(server, context, adult, stage, 2.5, 30.0F, 0.55, "04_tamed_sitting_red_collar");
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DYE.pick(DyeColor.BLUE), 3)));
			int dyeLeft = server.computeOnServer(s -> {
				monkey(s, adult).mobInteract(player(s), InteractionHand.MAIN_HAND);
				return player(s).getMainHandItem().getCount();
			});
			this.check(server.computeOnServer(s -> monkey(s, adult).getCollarColor() == DyeColor.BLUE) && dyeLeft == 2,
				"owner can dye the collar (red -> blue, one dye consumed)");
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
			poseAndShoot(server, context, adult, stage, 2.5, -30.0F, 0.55, "05_tamed_sitting_blue_collar_after_dye");

			// ------------------------------------------------------------------ healing
			float[] health = server.computeOnServer(s -> {
				ServerLevel level = s.overworld();
				ServerPlayer p = player(s);
				LongNoseMonkey m = monkey(s, adult);
				m.setNoAi(false);
				m.hurtServer(level, level.damageSources().generic(), 12.0F);
				float hurt = m.getHealth();
				p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 1));
				m.mobInteract(p, InteractionHand.MAIN_HAND);
				float afterApple = m.getHealth();
				p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.MELON_SLICE, 1));
				m.mobInteract(p, InteractionHand.MAIN_HAND);
				return new float[] {hurt, afterApple, m.getHealth(), p.getMainHandItem().getCount()};
			});
			this.check(health[1] > health[0] && health[2] > health[1] && health[3] == 0,
				String.format(Locale.ROOT, "owner heals the monkey with an apple and a melon slice (%.0f -> %.0f -> %.0f HP)", health[0], health[1], health[2]));
			server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));

			// ------------------------------------------------------------------ follow + teleport
			this.followTest(server, context, adult, origin);

			// ------------------------------------------------------------------ defend owner
			this.defendTests(server, context, adult);

			// ------------------------------------------------------------------ breeding
			UUID wildBaby = this.breedTest(server, context, origin.offset(-12, 0, 6), false);
			UUID tameBaby = this.breedTest(server, context, origin.offset(12, 0, 6), true);

			if (wildBaby != null) {
				// baby next to an adult, for scale
				UUID parent = server.computeOnServer(s -> monkeysNear(s.overworld(), Vec3.atCenterOf(origin.offset(-12, 0, 6)), 10).stream()
					.filter(m -> !m.isBaby()).map(LongNoseMonkey::getUUID).findFirst().orElse(null));
				// tamed monkeys follow the camera-player around; clear everyone except the two models
				server.runOnServer(s -> monkeysNear(s.overworld(), Vec3.atCenterOf(origin), 96).stream()
					.filter(m -> !m.getUUID().equals(wildBaby) && !m.getUUID().equals(parent))
					.forEach(LongNoseMonkey::discard));
				if (parent != null) {
					server.runOnServer(s -> {
						pose(monkey(s, parent), stage.add(1.05, 0, 0.35), 160.0F);
						monkey(s, parent).setNoAi(true);
					});
				}
				poseAndShoot(server, context, wildBaby, stage.add(-0.45, 0, 0), 2.6, 35.0F, 0.4, "03_baby_next_to_adult");
				if (parent != null) {
					server.runOnServer(s -> pose(monkey(s, parent), stage.add(6.0, 0, 4.0), 180.0F));
				}
				poseAndShoot(server, context, wildBaby, stage.add(-0.45, 0, 0), 1.35, 25.0F, 0.3, "03b_baby_closeup");
				// babies grow up
				boolean grew = server.computeOnServer(s -> {
					LongNoseMonkey b = monkey(s, wildBaby);
					boolean wasBaby = b.isBaby() && b.getAge() < 0;
					b.setNoAi(false);
					b.setAge(-20);
					return wasBaby;
				});
				context.waitTicks(40);
				this.check(grew && server.computeOnServer(s -> !monkey(s, wildBaby).isBaby()), "a baby grows into an adult when its age reaches 0");
			}
			if (tameBaby == null) {
				this.log("no tame baby produced");
			}
		}
	}

	private void skittishTest(final TestServerContext server, final ClientGameTestContext context, final UUID id, final BlockPos origin) {
		Vec3 start = Vec3.atBottomCenterOf(origin.offset(0, 0, 5));
		server.runOnServer(s -> {
			LongNoseMonkey m = monkey(s, id);
			m.setNoAi(false);
			m.snapTo(start.x, start.y, start.z, 180.0F, 0.0F);
			player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		});
		teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 10.0F);
		boolean frightened = server.computeOnServer(s -> {
			player(s).setSprinting(true);
			return monkey(s, id).isFrightenedBy(player(s));
		});
		double before = distanceToPlayer(server, id);
		for (int i = 0; i < 60; i++) {
			server.runOnServer(s -> player(s).setSprinting(true));
			context.waitTick();
		}
		double after = distanceToPlayer(server, id);
		server.runOnServer(s -> player(s).setSprinting(false));
		this.check(frightened && after > before + 2.0,
			String.format(Locale.ROOT, "wild monkey flees from a player rushing at it without food (%.1f -> %.1f blocks)", before, after));

		// now hold its food: not frightened, and it comes closer (tempt). Like an ocelot, a tempted monkey is
		// scared off by sudden head movements, so the player stands still with a level gaze, 8 blocks away.
		teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
		server.runOnServer(s -> {
			LongNoseMonkey m = monkey(s, id);
			m.snapTo(start.x, start.y, start.z + 3.0, 180.0F, 0.0F);
			m.getNavigation().stop();
			player(s).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.MELON_SLICE, 1));
		});
		boolean calm = server.computeOnServer(s -> {
			player(s).setSprinting(true);
			boolean f = monkey(s, id).isFrightenedBy(player(s));
			player(s).setSprinting(false);
			return !f;
		});
		double foodBefore = distanceToPlayer(server, id);
		context.waitTicks(160);
		double foodAfter = distanceToPlayer(server, id);
		this.check(calm && foodAfter < foodBefore - 1.5,
			String.format(Locale.ROOT, "holding melon/apple calms it and tempts it closer (%.1f -> %.1f blocks)", foodBefore, foodAfter));
		server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
	}

	private void followTest(final TestServerContext server, final ClientGameTestContext context, final UUID id, final BlockPos origin) {
		server.runOnServer(s -> {
			LongNoseMonkey m = monkey(s, id);
			m.setNoAi(false);
			m.setOrderedToSit(false);
			m.setInSittingPose(false);
			m.snapTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 2.5, 0.0F, 0.0F);
		});
		// walk-follow: owner 9 blocks away (below the 12-block teleport threshold)
		teleport(server, context, origin.getX() + 9.5, origin.getY(), origin.getZ() + 2.5, 90.0F, 10.0F);
		double walkStart = distanceToPlayer(server, id);
		int walkTicks = this.waitUntil(server, context, s -> monkey(s, id).distanceTo(player(s)) < 3.5F, 200, id);
		this.check(walkStart > 8.0 && walkTicks >= 0, String.format(Locale.ROOT, "tamed monkey walks after its owner (%.1f blocks -> <3.5 in %d ticks)", walkStart, walkTicks));
		// teleport-follow: owner 30 blocks away
		teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() - 28.5, 180.0F, 10.0F);
		double tpStart = distanceToPlayer(server, id);
		int tpTicks = this.waitUntil(server, context, s -> monkey(s, id).distanceTo(player(s)) < 4.0F, 200, id);
		this.check(tpStart > 25.0 && tpTicks >= 0, String.format(Locale.ROOT, "tamed monkey teleports to a far-away owner (%.1f blocks -> <4 in %d ticks)", tpStart, tpTicks));
		teleport(server, context, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 10.0F);
		this.waitUntil(server, context, s -> monkey(s, id).distanceTo(player(s)) < 4.0F, 200, id);
	}

	private void defendTests(final TestServerContext server, final ClientGameTestContext context, final UUID id) {
		// 1) the owner attacks a mob -> the monkey joins in
		UUID pig = server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			Mob mob = spawn(s.overworld(), EntityTypes.PIG, p.position().add(2.5, 0, 0));
			mob.setNoAi(true);
			p.attack(mob);
			return mob.getUUID();
		});
		int targetTicks = this.waitUntil(server, context, s -> monkey(s, id).getTarget() != null && pig.equals(monkey(s, id).getTarget().getUUID()), 60, id);
		int hitTicks = this.waitUntil(server, context, s -> {
			Mob target = (Mob) s.overworld().getEntity(pig);
			return target == null || !target.isAlive() || target.getLastHurtByMob() instanceof LongNoseMonkey;
		}, 300, id);
		this.check(targetTicks >= 0 && hitTicks >= 0, "owner attacks a pig -> monkey targets it in " + targetTicks + " ticks and bites it within " + hitTicks + " ticks");
		server.runOnServer(s -> {
			if (s.overworld().getEntity(pig) != null) {
				s.overworld().getEntity(pig).discard();
			}
			monkey(s, id).setTarget(null);
		});
		context.waitTicks(20);

		// 2) a hostile mob hurts the owner -> the monkey defends
		UUID husk = server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			Mob mob = spawn(s.overworld(), EntityTypes.HUSK, p.position().add(-3.0, 0, 0));
			mob.setNoAi(true);
			p.hurtServer(s.overworld(), s.overworld().damageSources().mobAttack(mob), 1.0F);
			return mob.getUUID();
		});
		int huskTarget = this.waitUntil(server, context, s -> monkey(s, id).getTarget() != null && husk.equals(monkey(s, id).getTarget().getUUID()), 60, id);
		int huskHit = this.waitUntil(server, context, s -> {
			Mob target = (Mob) s.overworld().getEntity(husk);
			return target == null || !target.isAlive() || target.getLastHurtByMob() instanceof LongNoseMonkey;
		}, 300, id);
		this.check(huskTarget >= 0 && huskHit >= 0, "husk hurts the owner -> monkey targets it in " + huskTarget + " ticks and attacks it within " + huskHit + " ticks");
		server.runOnServer(s -> {
			if (s.overworld().getEntity(husk) != null) {
				s.overworld().getEntity(husk).discard();
			}
			monkey(s, id).setTarget(null);
		});
	}

	/** Breeds two monkeys with melon slices; returns the baby's UUID. */
	private UUID breedTest(final TestServerContext server, final ClientGameTestContext context, final BlockPos at, final boolean tameParents) {
		String kind = tameParents ? "two tamed" : "two wild";
		UUID[] parents = server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			ServerPlayer p = player(s);
			LongNoseMonkey a = spawnMonkey(level, Vec3.atBottomCenterOf(at));
			LongNoseMonkey b = spawnMonkey(level, Vec3.atBottomCenterOf(at.offset(2, 0, 0)));
			if (tameParents) {
				a.tameBy(p);
				b.tameBy(p);
				a.setCollarColor(DyeColor.YELLOW);
				b.setCollarColor(DyeColor.RED);
				a.setOrderedToSit(false);
				b.setOrderedToSit(false);
			}
			return new UUID[] {a.getUUID(), b.getUUID()};
		});
		teleport(server, context, at.getX() + 1.5, at.getY(), at.getZ() - 2.5, 0.0F, 20.0F);
		context.waitTicks(5);
		boolean inLove = server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.MELON_SLICE, 2));
			monkey(s, parents[0]).mobInteract(p, InteractionHand.MAIN_HAND);
			monkey(s, parents[1]).mobInteract(p, InteractionHand.MAIN_HAND);
			return monkey(s, parents[0]).isInLove() && monkey(s, parents[1]).isInLove() && p.getMainHandItem().isEmpty();
		});
		int ticks = this.waitUntil(server, context, s -> babiesNear(s.overworld(), Vec3.atCenterOf(at), 10).size() > 0, 600, parents[0]);
		UUID baby = server.computeOnServer(s -> babiesNear(s.overworld(), Vec3.atCenterOf(at), 10).stream().map(LongNoseMonkey::getUUID).findFirst().orElse(null));
		this.check(inLove && baby != null, "feeding melon slices to " + kind + " monkeys makes them breed (baby after " + ticks + " ticks)");
		if (baby == null) {
			return null;
		}
		if (tameParents) {
			this.check(server.computeOnServer(s -> monkey(s, baby).isTame() && monkey(s, baby).isOwnedBy(player(s))),
				"a baby of two tamed parents is born tamed to the feeding owner (collar " + server.computeOnServer(s -> monkey(s, baby).getCollarColor()) + ")");
		} else {
			this.check(server.computeOnServer(s -> !monkey(s, baby).isTame()), "a baby of two wild parents is born wild");
		}
		server.runOnServer(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
		return baby;
	}

	// =================================================================================== sounds / creative tab

	private void checkSounds(final ClientGameTestContext context) {
		context.runOnClient(mc -> {
			for (String name : SOUND_FILES) {
				Identifier file = LongNoseMonkeyMod.id("sounds/entity/long_nose_monkey/" + name + ".ogg");
				try (InputStream in = mc.getResourceManager().open(file); JOrbisAudioStream stream = new JOrbisAudioStream(in)) {
					AudioFormat format = stream.getFormat();
					long[] samples = {0};
					float[] peak = {0.0F};
					while (stream.readChunk(v -> {
						samples[0]++;
						peak[0] = Math.max(peak[0], Math.abs(v));
					})) {
						// decode everything
					}
					this.check(format.getChannels() == 1 && samples[0] > 1000 && peak[0] > 0.1F,
						String.format(Locale.ROOT, "Minecraft's own Ogg decoder (JOrbis) plays %s.ogg: %d channel, %.0f Hz, %d samples, peak %.2f",
							name, format.getChannels(), format.getSampleRate(), samples[0], peak[0]));
				} catch (IOException e) {
					this.check(false, "could not decode " + file + ": " + e);
				}
			}
			for (var event : List.of(ModSounds.MONKEY_AMBIENT, ModSounds.MONKEY_HURT, ModSounds.MONKEY_DEATH, ModSounds.MONKEY_EAT)) {
				this.check(mc.getSoundManager().getSoundEvent(event.location()) != null, "sounds.json defines " + event.location());
			}
		});
	}

	private void checkCreativeTab(final ClientGameTestContext context) {
		boolean inTab = context.computeOnClient(mc -> {
			CreativeModeTabs.tryRebuildTabContents(mc.player.connection.enabledFeatures(), true, mc.level.registryAccess());
			CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(CreativeModeTabs.SPAWN_EGGS);
			return tab.contains(new ItemStack(ModItems.LONG_NOSE_MONKEY_SPAWN_EGG));
		});
		this.check(inTab, "the spawn egg is listed in the Spawn Eggs creative tab");
	}

	// =================================================================================== natural spawning

	private void naturalSpawnTests(final ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder()
			.setUseConsistentSettings(false)
			.adjustSettings(settings -> {
				settings.setSeed(NATURAL_SPAWN_SEED);
				settings.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
				settings.setAllowCommands(true);
			})
			.create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set 6000");
			server.runCommand("weather clear");
			server.runCommand("gamerule advance_time false");
			hideHud(context);

			// the biome definitions themselves (as modified by Fabric's BiomeModifications) must list the monkey
			List<ResourceKey<Biome>> homes = List.of(Biomes.JUNGLE, Biomes.SPARSE_JUNGLE, Biomes.BAMBOO_JUNGLE, Biomes.MANGROVE_SWAMP);
			for (ResourceKey<Biome> biome : homes) {
				int weight = server.computeOnServer(s -> monkeySpawnWeight(s, biome));
				this.check(weight > 0, biome.identifier() + " creature spawn list contains the monkey (weight " + weight + ")");
			}
			int plainsWeight = server.computeOnServer(s -> monkeySpawnWeight(s, Biomes.PLAINS));
			this.check(plainsWeight == 0, "the monkey does not spawn in plains");

			// Visit jungle-type biomes (searched from the fixed world origin, so the seed gives the same places every run)
			// and let the world generator populate fresh chunks around the player.
			List<UUID> natural = List.of();
			String via = "world generation";
			for (ResourceKey<Biome> biome : homes) {
				BlockPos home = server.computeOnServer(s -> {
					Pair<BlockPos, Holder<Biome>> found = s.overworld().findClosestBiome3d(h -> h.is(biome), new BlockPos(0, 64, 0), 6400, 32, 64);
					return found == null ? null : found.getFirst();
				});
				if (home == null) {
					continue;
				}
				server.runCommand(String.format(Locale.ROOT, "tp @a %d 200 %d", home.getX(), home.getZ()));
				server.runOnServer(s -> {
					ServerPlayer p = player(s);
					p.getAbilities().flying = true;
					p.onUpdateAbilities();
				});
				context.waitTicks(400); // chunk generation + entity loading around the player
				natural = server.computeOnServer(s -> monkeysNear(s.overworld(), player(s).position(), 160).stream()
					.sorted(Comparator.comparingDouble(m -> m.distanceToSqr(player(s)))).map(LongNoseMonkey::getUUID).toList());
				this.log("monkeys generated naturally within 160 blocks of " + biome.identifier() + " " + home.toShortString() + ": " + natural.size());
				if (!natural.isEmpty()) {
					break;
				}
			}
			if (natural.isEmpty()) {
				// drive vanilla's chunk-generation spawner over every loaded jungle-type chunk (same code path, more rolls)
				via = "vanilla NaturalSpawner.spawnMobsForChunkGeneration over loaded chunks of the monkey's biomes";
				server.runOnServer(s -> {
					ServerLevel level = s.overworld();
					RandomSource random = RandomSource.create(42L);
					ChunkPos center = ChunkPos.containing(player(s).blockPosition());
					for (int round = 0; round < 4; round++) {
						for (int dx = -8; dx <= 8; dx++) {
							for (int dz = -8; dz <= 8; dz++) {
								ChunkPos c = new ChunkPos(center.x() + dx, center.z() + dz);
								if (!level.hasChunk(c.x(), c.z())) {
									continue;
								}
								BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, c.getMiddleBlockPosition(0));
								if (homes.stream().anyMatch(b -> level.getBiome(surface).is(b))) {
									NaturalSpawner.spawnMobsForChunkGeneration(level, surface, c, random);
								}
							}
						}
					}
				});
				context.waitTicks(20);
				natural = server.computeOnServer(s -> monkeysNear(s.overworld(), player(s).position(), 160).stream()
					.sorted(Comparator.comparingDouble(m -> m.distanceToSqr(player(s)))).map(LongNoseMonkey::getUUID).toList());
			}
			this.check(!natural.isEmpty(), "Long-Nose Monkeys spawn naturally in a jungle (" + natural.size() + " found, via " + via + ")");
			if (natural.isEmpty()) {
				return;
			}
			// pick a monkey (and a hovering camera spot) with a clear view: plants and leaves count as obstacles
			final List<UUID> candidates = natural;
			Object[] shot = server.computeOnServer(s -> {
				ServerLevel level = s.overworld();
				// monkeys standing under open sky first (no canopy shadow)
				List<UUID> ordered = candidates.stream()
					.sorted(Comparator.comparing((UUID u) -> !level.canSeeSky(monkey(s, u).blockPosition().above())))
					.toList();
				for (UUID candidate : ordered) {
					LongNoseMonkey m = monkey(s, candidate);
					Vec3 target = m.position().add(0, 0.5, 0);
					for (double dist : new double[] {3.0, 3.8, 4.6}) {
						for (double up : new double[] {1.5, 2.5, 0.5, 3.5}) {
							for (int a = 0; a < 16; a++) {
								double ang = a * Math.PI / 8;
								Vec3 feet = new Vec3(m.getX() + Math.cos(ang) * dist, m.getY() + up, m.getZ() + Math.sin(ang) * dist);
								BlockPos fp = BlockPos.containing(feet);
								if (!level.getBlockState(fp).isAir() || !level.getBlockState(fp.above()).isAir()) {
									continue;
								}
								Vec3 eye = feet.add(0, EYE, 0);
								boolean clear = true;
								for (double dy : new double[] {-0.3, 0.0, 0.4}) { // body, middle, head
									if (level.clip(new ClipContext(eye, target.add(0, dy, 0), ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, m)).getType() != HitResult.Type.MISS) {
										clear = false;
									}
								}
								if (clear) {
									return new Object[] {candidate, feet};
								}
							}
						}
					}
				}
				LongNoseMonkey m = monkey(s, candidates.getFirst());
				return new Object[] {candidates.getFirst(), m.position().add(3.0, 2.0, 0)};
			});
			UUID wild = (UUID) shot[0];
			Vec3 camera = (Vec3) shot[1];
			String where = server.computeOnServer(s -> {
				LongNoseMonkey m = monkey(s, wild);
				m.setNoAi(true);
				return m.blockPosition().toShortString() + " on " + BuiltInRegistries.BLOCK.getKey(s.overworld().getBlockState(m.blockPosition().below()).getBlock())
					+ " in " + s.overworld().getBiome(m.blockPosition()).unwrapKey().map(k -> k.identifier().toString()).orElse("?");
			});
			this.log("photographing naturally spawned monkey at " + where + " from " + String.format(Locale.ROOT, "%.1f %.1f %.1f", camera.x, camera.y, camera.z));
			server.runOnServer(s -> {
				ServerPlayer p = player(s);
				p.getAbilities().flying = true; // hover at the chosen vantage point
				p.onUpdateAbilities();
				LongNoseMonkey m = monkey(s, wild);
				float face = yawTowards(m.position(), camera) + 30.0F;
				m.setYRot(face);
				m.setYBodyRot(face);
				m.setYHeadRot(face);
			});
			Vec3 target = server.computeOnServer(s -> monkey(s, wild).position().add(0, 0.5, 0));
			lookFrom(server, context, camera, target);
			context.waitTicks(30);
			this.screenshot(context, "06_natural_spawn_in_jungle");
		}
	}

	// =================================================================================== helpers

	private void poseAndShoot(
		final TestServerContext server, final ClientGameTestContext context, final UUID id, final Vec3 at, final double distance,
		final float sideAngle, final double aimHeight, final String name
	) {
		// camera stands `distance` blocks in front of the stage (towards -Z), the monkey turns `sideAngle` degrees away
		Vec3 camera = at.add(0, 0, -distance);
		server.runOnServer(s -> pose(monkey(s, id), at, yawTowards(at, camera) + sideAngle));
		lookFrom(server, context, camera, at.add(0, aimHeight, 0));
		context.waitTicks(25);
		this.screenshot(context, name);
	}

	/** Polls once per tick; returns the ticks waited, or -1 (after logging the monkey's state) on timeout. */
	private int waitUntil(
		final TestServerContext server, final ClientGameTestContext context, final java.util.function.Predicate<MinecraftServer> condition,
		final int maxTicks, final UUID monkeyForDiagnostics
	) {
		for (int tick = 0; tick <= maxTicks; tick++) {
			if (server.computeOnServer(condition::test)) {
				return tick;
			}
			context.waitTick();
		}
		this.log("timeout diagnostics: " + server.computeOnServer(s -> {
			LongNoseMonkey m = monkey(s, monkeyForDiagnostics);
			ServerPlayer p = player(s);
			return String.format(Locale.ROOT,
				"monkey=%s player=%s dist=%.1f orderedToSit=%s sitting=%s noAi=%s tame=%s ownerOnline=%s navDone=%s target=%s lastDamage=%s inLove=%s leashed=%s",
				m.position(), p.position(), m.distanceTo(p), m.isOrderedToSit(), m.isInSittingPose(), m.isNoAi(), m.isTame(), m.getOwner() != null,
				m.getNavigation().isDone(), m.getTarget(), m.getLastDamageSource() == null ? null : m.getLastDamageSource().getMsgId(), m.isInLove(),
				m.isLeashed());
		}));
		return -1;
	}

	private static void pose(final LongNoseMonkey m, final Vec3 at, final float yaw) {
		m.setNoAi(true);
		m.setDeltaMovement(Vec3.ZERO);
		m.snapTo(at.x, at.y, at.z, yaw, 0.0F);
		m.setYBodyRot(yaw);
		m.setYHeadRot(yaw);
	}

	private static float yawTowards(final Vec3 from, final Vec3 to) {
		return (float) (Mth.atan2(to.z - from.z, to.x - from.x) * Mth.RAD_TO_DEG) - 90.0F;
	}

	private static void lookFrom(final TestServerContext server, final ClientGameTestContext context, final Vec3 feet, final Vec3 target) {
		Vec3 eye = feet.add(0, EYE, 0);
		double dx = target.x - eye.x;
		double dy = target.y - eye.y;
		double dz = target.z - eye.z;
		float yaw = yawTowards(eye, target);
		float pitch = (float) (-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG));
		teleport(server, context, feet.x, feet.y, feet.z, yaw, pitch);
		context.getInput().lookAt(yaw, pitch);
	}

	private static void teleport(final TestServerContext server, final ClientGameTestContext context, final double x, final double y, final double z, final float yaw, final float pitch) {
		server.runCommand(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.2f %.2f", x, y, z, yaw, pitch));
		context.waitTicks(3);
		context.getInput().lookAt(yaw, pitch);
	}

	private static void hideHud(final ClientGameTestContext context) {
		context.runOnClient(mc -> {
			if (!mc.gui.hud.isHidden()) {
				mc.gui.hud.toggle(); // same as pressing F1
			}
		});
	}

	private static void buildJungleBackdrop(final ServerLevel level, final BlockPos origin) {
		var leaves = Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
		for (int x = -4; x <= 4; x++) {
			for (int y = 0; y < 4; y++) {
				level.setBlockAndUpdate(origin.offset(x, y, 9), (x == -3 || x == 2) && y < 3 ? Blocks.JUNGLE_LOG.defaultBlockState() : leaves);
			}
			level.setBlockAndUpdate(origin.offset(x, -1, 8), Blocks.MOSS_BLOCK.defaultBlockState());
		}
	}

	private static int monkeySpawnWeight(final MinecraftServer server, final ResourceKey<Biome> biome) {
		Biome value = server.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(biome).value();
		MobSpawnSettings spawns = value.getAttributes()
			.applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, EnvironmentAttributes.NATURAL_MOB_SPAWNS.defaultValue());
		return spawns.getMobsToSpawn(MobCategory.CREATURE).unwrap().stream()
			.filter(w -> w.value().type() == ModEntities.LONG_NOSE_MONKEY)
			.mapToInt(Weighted::weight)
			.sum();
	}

	private static ServerPlayer player(final MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static LongNoseMonkey monkey(final MinecraftServer server, final UUID id) {
		if (server.overworld().getEntity(id) instanceof LongNoseMonkey monkey) {
			return monkey;
		}
		throw new AssertionError("monkey " + id + " is gone");
	}

	private static double distanceToPlayer(final TestServerContext server, final UUID id) {
		return server.computeOnServer(s -> (double) monkey(s, id).distanceTo(player(s)));
	}

	private static List<LongNoseMonkey> monkeysNear(final ServerLevel level, final Vec3 center, final double radius) {
		return level.getEntities(ModEntities.LONG_NOSE_MONKEY, new AABB(center, center).inflate(radius), e -> true);
	}

	private static List<LongNoseMonkey> babiesNear(final ServerLevel level, final Vec3 center, final double radius) {
		return level.getEntities(ModEntities.LONG_NOSE_MONKEY, new AABB(center, center).inflate(radius), LongNoseMonkey::isBaby);
	}

	private static LongNoseMonkey spawnMonkey(final ServerLevel level, final Vec3 at) {
		LongNoseMonkey monkey = spawn(level, ModEntities.LONG_NOSE_MONKEY, at);
		monkey.setAge(0);
		return monkey;
	}

	private static <T extends Mob> T spawn(final ServerLevel level, final EntityType<T> type, final Vec3 at) {
		T mob = type.create(level, EntitySpawnReason.COMMAND);
		if (mob == null) {
			throw new AssertionError("could not create " + type);
		}
		mob.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
		mob.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(at)), EntitySpawnReason.COMMAND, null);
		level.addFreshEntity(mob);
		return mob;
	}

	private void screenshot(final ClientGameTestContext context, final String name) {
		Path path = context.takeScreenshot(name);
		this.log("screenshot " + name + " -> " + path);
	}

	private void check(final boolean ok, final String what) {
		String line = (ok ? "PASS  " : "FAIL  ") + what;
		if (!ok) {
			this.failures++;
		}
		this.report.add(line);
		LOGGER.info(line);
	}

	private void log(final String message) {
		String line = "INFO  " + message;
		this.report.add(line);
		LOGGER.info(line);
	}

	private void writeReport() {
		Path file = FabricLoader.getInstance().getGameDir().resolve("longnosemonkey-test-report.txt");
		try {
			Files.write(file, this.report);
			LOGGER.info("Wrote {}", file);
		} catch (IOException e) {
			LOGGER.error("Could not write {}", file, e);
		}
	}
}
