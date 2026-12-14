package lnm.harness;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Photo session of a wild Long-Nose Monkey family in its habitat (-Dlnm.scenario=habitat).
 *
 * <p>For each -Dlnm.habitats entry ("x z label;...", label containing "mangrove" or "bamboo" selects
 * that biome, anything else the jungle family) it looks for a patch of forest floor with room for
 * two adults and two babies (open sky or a canopy high enough that /monkey spawn keeps them on the
 * ground), plenty of trees around and camera spots that see and frame every family member. It first
 * photographs each camera position empty (a "plate"), then spawns the family with the plugin's own
 * /monkey command, keeps it in place with a hidden slowness effect and takes the real photos from
 * the identical poses with the HUD hidden: family, parent-and-baby close-up and a wide shot. The
 * logged screen rectangles of the monkeys plus the plates let a script verify each photo.
 */
final class HabitatScenario {
	private static final int RADIUS = 56;
	private static final int MARGIN = 14;
	/** Family layout as block offsets from the scene centre: two adults, then two babies. */
	private static final int[][] FAMILY = {{0, 0}, {2, 1}, {1, -1}, {-1, 2}};
	private static final boolean[] BABY = {false, false, true, true};
	private static final Set<Block> GROUND = Set.of(Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.DIRT, Blocks.COARSE_DIRT,
		Blocks.MOSS_BLOCK, Blocks.ROOTED_DIRT, Blocks.MUD);
	private static final Set<Block> VEGETATION = Set.of(Blocks.JUNGLE_LOG, Blocks.JUNGLE_LEAVES, Blocks.VINE, Blocks.COCOA,
		Blocks.BAMBOO, Blocks.MELON, Blocks.OAK_LOG, Blocks.OAK_LEAVES, Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES,
		Blocks.MANGROVE_ROOTS, Blocks.MUDDY_MANGROVE_ROOTS);
	private static final Set<Block> FLAT_COVER = Set.of(Blocks.MOSS_CARPET, Blocks.LEAF_LITTER);
	/** Lowest vegetation above a spot must be at least this high for /monkey spawn to keep the exact spot. */
	private static final int HIGH_CANOPY = 8;

	private record Column(int ground, int cover, int vegetation, boolean natural) {
		static final Column NONE = new Column(Integer.MIN_VALUE, Integer.MAX_VALUE, 0, false);

		boolean standable() {
			return this.natural && (this.cover == Integer.MAX_VALUE || this.cover - this.ground >= HIGH_CANOPY);
		}
	}

	/** One planned photo: camera feet position, look target and vertical field of view. */
	private record Shot(String name, Vec3 feet, Vec3 look, int fov, int[] subjects, double score) {
	}

	private record Plan(Vec3 centre, Vec3[] spots, List<Shot> shots, double score) {
	}

	private final ClientGameTestContext ctx;
	private final Map<Long, Column> cache = new HashMap<>();

	HabitatScenario(final ClientGameTestContext ctx) {
		this.ctx = ctx;
	}

	void run() {
		this.ctx.getInput().resizeWindow(1600, 900);
		this.ctx.runOnClient(mc -> {
			mc.options.graphicsPreset().set(GraphicsPreset.FANCY);
			mc.options.renderDistance().set(12);
			mc.options.cutoutLeaves().set(true);
			mc.options.cloudStatus().set(CloudStatus.FANCY);
			mc.options.ambientOcclusion().set(true);
			mc.options.entityShadows().set(true);
			mc.options.biomeBlendRadius().set(5);
			mc.options.bobView().set(false);
			mc.options.gamma().set(1.0); // "Bright": lifts the canopy shade
			mc.options.fovEffectScale().set(0.0);
			mc.options.particles().set(ParticleStatus.MINIMAL); // no falling leaves between plate and photo
		});
		cmd("gamemode creative");
		cmd("time set 5000");
		cmd("weather clear");
		cmd("gamerule advance_time false");
		cmd("gamerule advance_weather false");
		this.ctx.getInput().pressKey(options -> options.keyToggleGui); // hide HUD and hand
		for (String entry : System.getProperty("lnm.habitats", "").split(";")) {
			String[] f = entry.trim().split("\\s+");
			if (f.length >= 2) {
				shoot(Integer.parseInt(f[0]), Integer.parseInt(f[1]), f.length > 2 ? f[2] : "jungle");
			}
		}
		this.ctx.runOnClient(Minecraft::disconnectWithProgressScreen);
		this.ctx.waitFor(mc -> mc.level == null, 20 * 30);
		this.ctx.setScreen(TitleScreen::new);
	}

	private static Set<ResourceKey<Biome>> biomes(final String label) {
		if (label.contains("mangrove")) {
			return Set.of(Biomes.MANGROVE_SWAMP);
		}
		if (label.contains("bamboo")) {
			return Set.of(Biomes.BAMBOO_JUNGLE);
		}
		return Set.of(Biomes.JUNGLE, Biomes.SPARSE_JUNGLE, Biomes.BAMBOO_JUNGLE);
	}

	private void shoot(final int x, final int z, final String label) {
		log("=== " + label + " near " + x + " " + z);
		this.cache.clear();
		tp(new Vec3(x + 0.5, 150, z + 0.5));
		for (int i = 0; i < 90 && !this.ctx.computeOnClient(mc -> mc.level.hasChunksAt(x - RADIUS - 16, z - RADIUS - 16, x + RADIUS + 16, z + RADIUS + 16)); i++) {
			this.ctx.waitTicks(20);
		}
		this.ctx.waitTicks(60);
		cmd(String.format(Locale.ROOT, "execute positioned %d 70 %d run kill @e[type=wolf,distance=..110]", x, z));
		long t0 = System.currentTimeMillis();
		Plan plan = this.ctx.computeOnClient(mc -> plan(mc.level, x, z, biomes(label)));
		if (plan == null) {
			log("no family spot with a clear view near " + label + "; skipped");
			return;
		}
		log(String.format(Locale.ROOT, "plan %s (%d ms): centre %.1f %.1f %.1f score %.0f", label, System.currentTimeMillis() - t0,
			plan.centre().x, plan.centre().y, plan.centre().z, plan.score()));

		// warm up every camera pose so nearby chunk meshes are final, then take the empty plates
		for (Shot s : plan.shots()) {
			pose(s);
			this.ctx.waitTicks(40);
		}
		for (Shot s : plan.shots()) {
			pose(s);
			capture("plate_" + label + "_" + s.name(), plan, s);
		}
		// the family: each monkey is spawned, held in place (hidden slowness) and turned roughly
		// towards the main camera (three-quarter views) within the same server tick
		Vec3 c = plan.centre();
		Shot main = plan.shots().get(0);
		Vec3 eye = main.feet().add(0, 1.62, 0);
		Vec3 toCam = eye.subtract(c).multiply(1, 0, 1).normalize();
		Vec3 perp = new Vec3(-toCam.z, 0, toCam.x);
		double[] offsets = {-2.2, 2.6, 1.5, -1.3};
		for (int k = 0; k < FAMILY.length; k++) {
			Vec3 p = plan.spots()[k];
			Vec3 face = eye.add(perp.scale(offsets[k]));
			String at = String.format(Locale.ROOT, "execute positioned %.2f %.2f %.2f as @e[type=wolf,distance=..0.9,sort=nearest,limit=1] at @s run ", p.x, p.y, p.z);
			send(String.format(Locale.ROOT, "monkey spawn %s 1 %.2f %.2f %.2f", BABY[k] ? "baby" : "wild", p.x, p.y, p.z));
			send(at + "effect give @s minecraft:slowness infinite 255 true");
			send(at + String.format(Locale.ROOT, "tp @s ~ ~ ~ facing %.2f %.2f %.2f", face.x, face.y, face.z));
			this.ctx.waitTicks(2);
		}
		this.ctx.waitTicks(30);
		for (Shot s : plan.shots()) {
			pose(s);
			this.ctx.waitTicks(15);
			capture(label + "_" + s.name(), plan, s);
		}
		cmd(String.format(Locale.ROOT, "execute positioned %.2f %.2f %.2f run effect clear @e[type=wolf,distance=..5] minecraft:slowness", c.x, c.y, c.z));
	}

	// ---- planning (client thread, loaded chunks only) ----

	private Column column(final Level level, final int x, final int z) {
		return this.cache.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> level.hasChunkAt(x, z) ? scan(level, x, z) : Column.NONE);
	}

	private static Column scan(final Level level, final int x, final int z) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		int cover = Integer.MAX_VALUE;
		int veg = 0;
		for (int y = 175; y > 40; y--) {
			BlockState s = level.getBlockState(p.set(x, y, z));
			if (s.isAir()) {
				continue;
			}
			Block b = s.getBlock();
			if (VEGETATION.contains(b)) {
				veg++;
				cover = y;
				continue;
			}
			if (!s.getFluidState().isEmpty()) {
				return new Column(y, cover, veg, false);
			}
			if (GROUND.contains(b)) {
				return new Column(y, cover, veg, true);
			}
			if (FLAT_COVER.contains(b) || s.getCollisionShape(level, p).isEmpty()) {
				continue; // carpets, leaf litter, grass, ferns, flowers
			}
			return new Column(y, cover, veg, false);
		}
		return Column.NONE;
	}

	/** Room for a monkey above the ground; babies need bare floor so they are not hidden in grass. */
	private static boolean room(final Level level, final int x, final int ground, final int z, final boolean baby) {
		Block b1 = level.getBlockState(new BlockPos(x, ground + 1, z)).getBlock();
		boolean low = level.getBlockState(new BlockPos(x, ground + 1, z)).isAir() || FLAT_COVER.contains(b1)
			|| (!baby && (b1 == Blocks.SHORT_GRASS || b1 == Blocks.FERN));
		return low && level.getBlockState(new BlockPos(x, ground + 2, z)).isAir();
	}

	private double lushness(final Level level, final Vec3 at, final int r) {
		double sum = 0;
		int cx = (int) Math.floor(at.x), cz = (int) Math.floor(at.z);
		for (int dx = -r; dx <= r; dx += 2) {
			for (int dz = -r; dz <= r; dz += 2) {
				if (dx * dx + dz * dz <= r * r) {
					sum += Math.min(12, column(level, cx + dx, cz + dz).vegetation());
				}
			}
		}
		return sum;
	}

	private Plan plan(final Level level, final int cx, final int cz, final Set<ResourceKey<Biome>> biomes) {
		List<Plan> candidates = new ArrayList<>();
		for (int x0 = cx - RADIUS + MARGIN; x0 <= cx + RADIUS - MARGIN; x0++) {
			for (int z0 = cz - RADIUS + MARGIN; z0 <= cz + RADIUS - MARGIN; z0++) {
				Column c = column(level, x0, z0);
				if (!c.standable() || !level.getBiome(new BlockPos(x0, c.ground(), z0)).is(biomes::contains)) {
					continue;
				}
				Vec3[] spots = new Vec3[FAMILY.length];
				double light = 0;
				boolean ok = true;
				for (int k = 0; k < FAMILY.length && ok; k++) {
					int x = x0 + FAMILY[k][0], z = z0 + FAMILY[k][1];
					Column s = column(level, x, z);
					ok = s.standable() && Math.abs(s.ground() - c.ground()) <= 1 && room(level, x, s.ground(), z, BABY[k]);
					spots[k] = new Vec3(x + 0.5, s.ground() + 1, z + 0.5);
					light += level.getMaxLocalRawBrightness(new BlockPos(x, s.ground() + 1, z));
				}
				if (!ok) {
					continue;
				}
				double score = lushness(level, new Vec3(x0, 0, z0), 10) + 25.0 * light / FAMILY.length;
				candidates.add(new Plan(centroid(spots), spots, List.of(), score));
			}
		}
		candidates.sort(Comparator.comparingDouble(Plan::score).reversed());
		System.out.println("[lnm-harness] family spots: " + candidates.size());
		Plan best = null;
		int tried = 0;
		for (Plan p : candidates) {
			if (++tried > 120 || (best != null && tried > 40)) {
				break;
			}
			Vec3 centre = p.centre();
			int[] all = {0, 1, 2, 3};
			Shot family = camera(level, "1_family", p.spots(), all, new double[] {5.0, 5.6, 4.5, 6.2, 6.8}, 0, 1, 60, 0.30,
				dir -> lushness(level, centre.subtract(dir.scale(9)), 5));
			if (family == null) {
				continue;
			}
			Vec3 mainDir = horizontal(family.feet().subtract(centre));
			Vec3 axis = horizontal(p.spots()[2].subtract(p.spots()[0]));
			Shot close = camera(level, "2_parent_and_baby", p.spots(), new int[] {0, 2}, new double[] {2.6, 3.0, 3.4}, 0, 0, 50, 0.22,
				dir -> 15.0 * dir.dot(mainDir) - 40.0 * Math.abs(dir.dot(axis)));
			Shot wide = camera(level, "3_wide", p.spots(), all, new double[] {11.0, 9.5, 12.5}, 2, 5, 70, 0.0,
				dir -> lushness(level, centre.subtract(dir.scale(11)), 7) + 10.0 * dir.dot(mainDir));
			List<Shot> shots = new ArrayList<>(List.of(family));
			if (close != null) {
				shots.add(close);
			}
			if (wide != null) {
				shots.add(wide);
			}
			double score = p.score() + family.score() + (close != null ? 60 : 0) + (wide != null ? 60 : 0);
			if (best == null || score > best.score()) {
				best = new Plan(centre, p.spots(), shots, score);
			}
		}
		return best;
	}

	private static Vec3 horizontal(final Vec3 v) {
		return v.multiply(1, 0, 1).normalize();
	}

	private static double height(final int k) {
		return BABY[k] ? 0.55 : 1.0;
	}

	/** Look target: middle of the subjects' bounding volume. */
	private static Vec3 lookAt(final Vec3[] spots, final int[] subjects) {
		double x = 0, y = 0, z = 0;
		for (int k : subjects) {
			x += spots[k].x;
			y += spots[k].y + height(k) * 0.45;
			z += spots[k].z;
		}
		return new Vec3(x / subjects.length, y / subjects.length, z / subjects.length);
	}

	/**
	 * Best camera on rings around the subjects whose eye sees every subject and frames all of them
	 * inside the picture (with margins), each covering at least {@code minSpan} of its width.
	 */
	private Shot camera(final Level level, final String name, final Vec3[] spots, final int[] subjects, final double[] distances,
		final int minLift, final int maxLift, final int fov, final double minSpan, final ToDoubleFunction<Vec3> dirScore) {
		Vec3 look = lookAt(spots, subjects);
		Shot best = null;
		int baseY = (int) Math.floor(look.y - 0.3);
		for (int di = 0; di < distances.length; di++) {
			for (int a = 0; a < 360; a += 10) {
				double rad = Math.toRadians(a);
				Vec3 dir = new Vec3(Math.cos(rad), 0, Math.sin(rad));
				double fx = look.x + dir.x * distances[di], fz = look.z + dir.z * distances[di];
				int bx = (int) Math.floor(fx), bz = (int) Math.floor(fz);
				Column col = column(level, bx, bz);
				if (col.ground() == Integer.MIN_VALUE) {
					continue;
				}
				int feetBase = Math.max(baseY, col.ground() + 1);
				if (feetBase - baseY > 2 + maxLift) {
					continue;
				}
				for (int lift = minLift; lift <= maxLift; lift++) {
					int feetY = feetBase + lift;
					if (!free(level, bx, feetY, bz) || !free(level, bx, feetY + 1, bz)) {
						continue;
					}
					Vec3 feet = new Vec3(fx, feetY, fz);
					Vec3 eye = feet.add(0, 1.62, 0);
					if (!sees(level, eye, spots, subjects) || !frames(eye, look, fov, spots, subjects, minSpan)) {
						continue;
					}
					double score = dirScore.applyAsDouble(dir) - 4.0 * di - 1.5 * lift;
					if (best == null || score > best.score()) {
						best = new Shot(name, feet, look, fov, subjects, score);
					}
				}
			}
		}
		return best;
	}

	private static boolean sees(final Level level, final Vec3 eye, final Vec3[] spots, final int[] subjects) {
		for (int k : subjects) {
			double h = height(k);
			for (double fy : new double[] {0.3, 0.65, 0.95}) {
				if (!visible(level, eye, spots[k].add(0, h * fy, 0))) {
					return false;
				}
			}
		}
		return true;
	}

	private static boolean visible(final Level level, final Vec3 eye, final Vec3 target) {
		BlockHitResult hit = level.clip(new ClipContext(eye, target, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, CollisionContext.empty()));
		return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(target) < 0.25;
	}

	private static boolean free(final Level level, final int x, final int y, final int z) {
		BlockPos p = new BlockPos(x, y, z);
		BlockState s = level.getBlockState(p);
		return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty() && !VEGETATION.contains(s.getBlock());
	}

	// ---- projection ----

	/** Camera basis like the game's: forward, right, up for a look from {@code eye} to {@code look}. */
	private static Vec3[] basis(final Vec3 eye, final Vec3 look) {
		Vec3 d = look.subtract(eye);
		double yaw = Math.atan2(d.z, d.x) - Math.PI / 2;
		double pitch = -Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z));
		Vec3 f = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
		Vec3 r = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
		return new Vec3[] {f, r, r.cross(f)};
	}

	/** Screen rectangle (fractions of width/height) of a subject's bounding box, or null if behind. */
	private static double[] rect(final Vec3 eye, final Vec3[] b, final int fov, final Vec3 feet, final double h, final double aspect) {
		double tanV = Math.tan(Math.toRadians(fov) / 2), tanH = tanV * aspect;
		double x0 = 9, y0 = 9, x1 = -9, y1 = -9;
		double half = h > 0.8 ? 0.5 : 0.3;
		for (double dx : new double[] {-half, half}) {
			for (double dz : new double[] {-half, half}) {
				for (double dy : new double[] {0, h}) {
					Vec3 d = feet.add(dx, dy, dz).subtract(eye);
					double zc = d.dot(b[0]);
					if (zc < 0.2) {
						return null;
					}
					double sx = (1 + d.dot(b[1]) / (zc * tanH)) / 2, sy = (1 - d.dot(b[2]) / (zc * tanV)) / 2;
					x0 = Math.min(x0, sx);
					x1 = Math.max(x1, sx);
					y0 = Math.min(y0, sy);
					y1 = Math.max(y1, sy);
				}
			}
		}
		return new double[] {x0, y0, x1, y1};
	}

	private static boolean frames(final Vec3 eye, final Vec3 look, final int fov, final Vec3[] spots, final int[] subjects, final double minSpan) {
		Vec3[] b = basis(eye, look);
		double minX = 9, maxX = -9;
		for (int k : subjects) {
			double[] r = rect(eye, b, fov, spots[k], height(k), 16.0 / 9.0);
			if (r == null || r[0] < 0.06 || r[2] > 0.94 || r[1] < 0.08 || r[3] > 0.92) {
				return false;
			}
			minX = Math.min(minX, r[0]);
			maxX = Math.max(maxX, r[2]);
		}
		return maxX - minX >= minSpan;
	}

	// ---- client actions ----

	private void tp(final Vec3 feet) {
		cmd(String.format(Locale.ROOT, "tp @s %.3f %.3f %.3f", feet.x, feet.y, feet.z));
		this.ctx.runOnClient(mc -> {
			mc.player.getAbilities().flying = true;
			mc.player.onUpdateAbilities();
		});
	}

	private void pose(final Shot s) {
		tp(s.feet());
		this.ctx.runOnClient(mc -> mc.options.fov().set(s.fov()));
		this.ctx.waitTicks(10);
		this.ctx.runOnClient(mc -> {
			Vec3 eye = mc.player.getEyePosition();
			Vec3 d = s.look().subtract(eye);
			mc.player.setYRot((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0));
			mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
		});
		this.ctx.waitTicks(10);
		for (int i = 0; i < 60 && !this.ctx.computeOnClient(mc -> mc.levelRenderer.hasRenderedAllSections()); i++) {
			this.ctx.waitTicks(5);
		}
		this.ctx.waitTicks(5);
	}

	/** Screenshot plus each subject's screen rectangle in pixels (x0,y0,x1,y1), for the photo check. */
	private void capture(final String name, final Plan plan, final Shot s) {
		String rects = this.ctx.computeOnClient(mc -> {
			Vec3 eye = mc.player.getEyePosition();
			Vec3 look = eye.add(mc.player.getLookAngle());
			int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
			Vec3[] b = basis(eye, look);
			StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "size=%dx%d eye=%.2f,%.2f,%.2f", w, h, eye.x, eye.y, eye.z));
			for (int k : s.subjects()) {
				double[] r = rect(eye, b, s.fov(), plan.spots()[k], height(k), (double) w / h);
				sb.append(r == null ? " behind" : String.format(Locale.ROOT, " %s:%.0f,%.0f,%.0f,%.0f", BABY[k] ? "baby" : "adult",
					r[0] * w, r[1] * h, r[2] * w, r[3] * h));
			}
			return sb.toString();
		});
		log("screenshot " + name + " -> " + this.ctx.takeScreenshot("lnm_habitat_" + name) + " rects " + rects);
	}

	private void cmd(final String command) {
		send(command);
		this.ctx.waitTicks(4);
	}

	/** Sends a command without waiting; commands sent together are handled in the same server tick. */
	private void send(final String command) {
		this.ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
	}

	private static Vec3 centroid(final Vec3[] points) {
		double x = 0, y = 0, z = 0;
		for (Vec3 p : points) {
			x += p.x;
			y += p.y;
			z += p.z;
		}
		return new Vec3(x / points.length, y / points.length, z / points.length);
	}

	private static void log(final String message) {
		System.out.println("[lnm-harness] " + message);
	}
}
