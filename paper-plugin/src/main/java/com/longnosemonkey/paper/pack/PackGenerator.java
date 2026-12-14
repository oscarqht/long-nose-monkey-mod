package com.longnosemonkey.paper.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.longnosemonkey.paper.model.MonkeyModel;
import com.longnosemonkey.paper.model.MonkeyModel.Part;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * Build-time generator for both client packs (run by the {@code generatePacks} Gradle task).
 *
 * <ul>
 *   <li>Java resource pack: one item model per model part (box UVs converted to per-face UVs), a
 *       collar variant of the body tinted through custom model data, sounds, subtitles, spawn egg.</li>
 *   <li>Bedrock resource pack for Geyser: client entity {@code longnosemonkey:long_nose_monkey},
 *       geometry converted from the same part table, idle/walk/sit/baby animations, a render
 *       controller that picks the collar colour from the {@code longnosemonkey:collar} entity
 *       property, sounds and the entity name.</li>
 * </ul>
 */
public final class PackGenerator {
	public static final String JAVA_PACK = "longnosemonkey-java.zip";
	public static final String BEDROCK_PACK = "longnosemonkey-bedrock.mcpack";
	public static final int JAVA_PACK_FORMAT = 97; // Minecraft 26.3 resource pack format (97.1)
	public static final String BEDROCK_ENTITY = "longnosemonkey:long_nose_monkey";
	public static final String BEDROCK_COLLAR_PROPERTY = "longnosemonkey:collar";
	/** Fixed so Geyser/Bedrock clients cache the pack across restarts; bump the version to update it. */
	static final String BEDROCK_HEADER_UUID = "6f0b8a3e-2b9c-4c55-9a7d-1d6e4b2f7a10";
	static final String BEDROCK_MODULE_UUID = "a2c4e6f8-1b3d-4f5a-8c7e-9d0b2a4c6e81";
	/** Java DyeColor texture diffuse colours, indexed by dye id (white .. black). */
	public static final int[] DYE_RGB = {
		0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
		0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21
	};
	public static final String[] SOUND_EVENTS = {"ambient", "hurt", "death", "eat"};
	private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private final Path assets;
	private final String version;

	private PackGenerator(final Path assets, final String version) {
		this.assets = assets;
		this.version = version;
	}

	public static void main(final String[] args) throws Exception {
		Path assets = Path.of(args[0]);
		Path out = Path.of(args[1]);
		String version = args.length > 2 ? args[2] : "1.0.0";
		PackGenerator gen = new PackGenerator(assets, version);
		Files.createDirectories(out);
		byte[] javaZip = zip(gen.javaPack());
		Files.write(out.resolve(JAVA_PACK), javaZip);
		Files.writeString(out.resolve(JAVA_PACK + ".sha1"), sha1(javaZip) + "\n");
		Files.write(out.resolve(BEDROCK_PACK), zip(gen.bedrockPack()));
		System.out.println("Generated " + JAVA_PACK + " (sha1 " + sha1(javaZip) + ") and " + BEDROCK_PACK + " in " + out);
	}

	// ------------------------------------------------------------------ Java pack

	Map<String, byte[]> javaPack() throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		String ns = "assets/longnosemonkey/";
		files.put("pack.mcmeta", json(Map.of("pack", ordered(
			"description", "Long-Nose Monkey " + this.version + " (Paper plugin)",
			"min_format", JAVA_PACK_FORMAT,
			"max_format", JAVA_PACK_FORMAT))));
		files.put("pack.png", read("icon.png"));
		files.put(ns + "textures/item/monkey/skin.png", read("textures/entity/long_nose_monkey.png"));
		files.put(ns + "textures/item/monkey/collar.png", read("textures/entity/long_nose_monkey_collar.png"));
		files.put(ns + "textures/item/long_nose_monkey_spawn_egg.png", read("textures/item/long_nose_monkey_spawn_egg.png"));
		files.put(ns + "items/long_nose_monkey_spawn_egg.json", read("items/long_nose_monkey_spawn_egg.json"));
		files.put(ns + "models/item/long_nose_monkey_spawn_egg.json", read("models/item/long_nose_monkey_spawn_egg.json"));
		files.put(ns + "sounds.json", read("sounds.json"));
		files.put(ns + "lang/en_us.json", read("lang/en_us.json"));
		try (var stream = Files.list(this.assets.resolve("sounds/entity/long_nose_monkey"))) {
			for (Path ogg : stream.sorted().toList()) {
				files.put(ns + "sounds/entity/long_nose_monkey/" + ogg.getFileName(), Files.readAllBytes(ogg));
			}
		}
		for (Part part : MonkeyModel.PARTS) {
			files.put(ns + "models/item/monkey/" + part.id + ".json", json(itemModel(part, false)));
			files.put(ns + "items/monkey/" + part.id + ".json", json(itemDefinition(part.id, false)));
		}
		files.put(ns + "models/item/monkey/body_collar.json", json(itemModel(Part.BODY, true)));
		files.put(ns + "items/monkey/body_collar.json", json(itemDefinition("body_collar", true)));
		return files;
	}

	static Map<String, Object> itemDefinition(final String model, final boolean tinted) {
		Map<String, Object> m = ordered("type", "minecraft:model", "model", "longnosemonkey:item/monkey/" + model);
		if (tinted) {
			m.put("tints", List.of(ordered("type", "minecraft:custom_model_data", "index", 0, "default", 0xFF000000 | DYE_RGB[14])));
		}
		return Map.of("model", m);
	}

	/**
	 * One element per part, with the part pivot at (8, 8, 8) so the rig can pose it with a single
	 * display transformation. Item-model space equals Java model space here (y down, face -z).
	 */
	static Map<String, Object> itemModel(final Part part, final boolean collar) {
		Map<String, Object> textures = ordered("skin", "longnosemonkey:item/monkey/skin", "particle", "longnosemonkey:item/monkey/skin");
		List<Object> elements = new ArrayList<>();
		elements.add(element(part, "#skin", 0.0F, -1));
		if (collar) {
			textures.put("collar", "longnosemonkey:item/monkey/collar");
			elements.add(element(part, "#collar", 0.05F, 0));
		}
		return ordered("textures", textures, "elements", elements);
	}

	private static Map<String, Object> element(final Part p, final String texture, final float inflate, final int tintIndex) {
		float x0 = p.bx + 8 - inflate, y0 = p.by + 8 - inflate, z0 = p.bz + 8 - inflate;
		float x1 = p.bx + p.w + 8 + inflate, y1 = p.by + p.h + 8 + inflate, z1 = p.bz + p.d + 8 + inflate;
		Map<String, Object> faces = new LinkedHashMap<>();
		for (Map.Entry<String, float[]> e : faceUvs(p).entrySet()) {
			Map<String, Object> face = ordered("uv", e.getValue(), "texture", texture);
			if (tintIndex >= 0) {
				face.put("tintindex", tintIndex);
			}
			faces.put(e.getKey(), face);
		}
		return ordered("from", new float[] {x0, y0, z0}, "to", new float[] {x1, y1, z1}, "faces", faces);
	}

	/**
	 * Converts the ModelPart box-UV unwrap into block-model face UVs (0..16 units). The ModelPart
	 * polygons assign UVs per vertex; FaceBakery maps (u0, v0) to a fixed corner per face, so each
	 * face picks the box-UV coordinate found at that corner (flipping as needed). Mirrored boxes
	 * swap the roles of min-x and max-x, exactly like {@code ModelPart.Cube}.
	 */
	static Map<String, float[]> faceUvs(final Part p) {
		float u = p.u, v = p.v, w = p.w, h = p.h, d = p.d;
		float f4 = u, f5 = u + d, f6 = u + d + w, f7 = u + d + w + w, f8 = u + d + w + d, f9 = u + d + w + d + w;
		float f10 = v, f11 = v + d, f12 = v + d + h;
		Map<String, float[]> m = new LinkedHashMap<>();
		if (!p.mirror) {
			m.put("north", uv(f6, f12, f5, f11));
			m.put("south", uv(f9, f12, f8, f11));
			m.put("west", uv(f5, f12, f4, f11));
			m.put("east", uv(f8, f12, f6, f11));
			m.put("up", uv(f6, f11, f7, f10));
			m.put("down", uv(f5, f10, f6, f11));
		} else {
			m.put("north", uv(f5, f12, f6, f11));
			m.put("south", uv(f8, f12, f9, f11));
			m.put("west", uv(f6, f12, f8, f11));
			m.put("east", uv(f4, f12, f5, f11));
			m.put("up", uv(f7, f11, f6, f10));
			m.put("down", uv(f6, f10, f5, f11));
		}
		return m;
	}

	private static float[] uv(final float u0, final float v0, final float u1, final float v1) {
		float s = 16.0F / MonkeyModel.TEXTURE_SIZE;
		return new float[] {u0 * s, v0 * s, u1 * s, v1 * s};
	}

	// ------------------------------------------------------------------ Bedrock pack

	Map<String, byte[]> bedrockPack() throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		int[] ver = semver(this.version);
		files.put("manifest.json", json(ordered(
			"format_version", 2,
			"header", ordered("name", "Long-Nose Monkey", "description", "Long-Nose Monkey for Geyser (Paper plugin " + this.version + ")",
				"uuid", BEDROCK_HEADER_UUID, "version", ver, "min_engine_version", new int[] {1, 21, 0}),
			"modules", List.of(ordered("type", "resources", "uuid", BEDROCK_MODULE_UUID, "version", ver)))));
		files.put("pack_icon.png", read("icon.png"));
		files.put("entity/long_nose_monkey.entity.json", json(clientEntity()));
		files.put("models/entity/long_nose_monkey.geo.json", json(geometry()));
		files.put("animations/long_nose_monkey.animation.json", json(animations()));
		files.put("render_controllers/long_nose_monkey.render_controllers.json", json(renderController()));

		BufferedImage skin = ImageIO.read(this.assets.resolve("textures/entity/long_nose_monkey.png").toFile());
		BufferedImage collar = ImageIO.read(this.assets.resolve("textures/entity/long_nose_monkey_collar.png").toFile());
		files.put("textures/entity/longnosemonkey/long_nose_monkey.png", png(skin));
		for (int i = 0; i < DYE_RGB.length; i++) {
			files.put("textures/entity/longnosemonkey/long_nose_monkey_collar_" + i + ".png", png(withCollar(skin, collar, DYE_RGB[i])));
		}

		Map<String, Object> defs = new LinkedHashMap<>();
		Map<String, List<String>> soundFiles = soundFiles();
		for (String event : SOUND_EVENTS) {
			List<Object> sounds = new ArrayList<>();
			for (String file : soundFiles.get(event)) {
				sounds.add(ordered("name", "sounds/longnosemonkey/" + file, "volume", 1.0));
			}
			Map<String, Object> def = ordered("category", "neutral", "sounds", sounds);
			// Geyser forwards unknown Java sounds by their minimal key ("namespace:path").
			defs.put("longnosemonkey:entity.long_nose_monkey." + event, def);
			defs.put("entity.long_nose_monkey." + event, def);
		}
		files.put("sounds/sound_definitions.json", json(ordered("format_version", "1.20.20", "sound_definitions", defs)));
		try (var stream = Files.list(this.assets.resolve("sounds/entity/long_nose_monkey"))) {
			for (Path ogg : stream.sorted().toList()) {
				files.put("sounds/longnosemonkey/" + ogg.getFileName(), Files.readAllBytes(ogg));
			}
		}
		files.put("texts/en_US.lang", ("entity." + BEDROCK_ENTITY + ".name=Long-Nose Monkey\n").getBytes(StandardCharsets.UTF_8));
		files.put("texts/languages.json", json(List.of("en_US")));
		return files;
	}

	private Map<String, List<String>> soundFiles() throws IOException {
		Map<String, List<String>> out = new LinkedHashMap<>();
		for (String event : SOUND_EVENTS) {
			out.put(event, new ArrayList<>());
		}
		try (var stream = Files.list(this.assets.resolve("sounds/entity/long_nose_monkey"))) {
			for (Path ogg : stream.sorted().toList()) {
				String name = ogg.getFileName().toString().replace(".ogg", "");
				out.get(name.replaceAll("[0-9]+$", "")).add(name);
			}
		}
		return out;
	}

	static Map<String, Object> clientEntity() {
		Map<String, Object> textures = ordered("wild", "textures/entity/longnosemonkey/long_nose_monkey");
		for (int i = 0; i < DYE_RGB.length; i++) {
			textures.put("collar_" + i, "textures/entity/longnosemonkey/long_nose_monkey_collar_" + i);
		}
		Map<String, Object> description = ordered(
			"identifier", BEDROCK_ENTITY,
			"materials", ordered("default", "entity_alphatest"),
			"textures", textures,
			"geometry", ordered("default", "geometry.longnosemonkey.long_nose_monkey"),
			"animations", ordered(
				"idle", "animation.longnosemonkey.long_nose_monkey.idle",
				"walk", "animation.longnosemonkey.long_nose_monkey.walk",
				"sit", "animation.longnosemonkey.long_nose_monkey.sit",
				"baby", "animation.longnosemonkey.long_nose_monkey.baby"),
			"scripts", ordered("animate", List.of(
				"idle",
				ordered("walk", "!query.is_sitting"),
				ordered("sit", "query.is_sitting"),
				ordered("baby", "query.is_baby"))),
			"render_controllers", List.of("controller.render.longnosemonkey.long_nose_monkey"));
		return ordered("format_version", "1.10.0", "minecraft:client_entity", Map.of("description", description));
	}

	/**
	 * Java model space to Bedrock, following Mojang's own conversions (e.g. the vanilla wolf): x and z
	 * unchanged, y measured up from the feet (24 px). Rotations keep the Java values (in degrees).
	 */
	static Map<String, Object> geometry() {
		List<Object> bones = new ArrayList<>();
		for (Part part : MonkeyModel.PARTS) {
			float[] pivot = part.absolutePivot();
			float minX = pivot[0] + part.bx, minY = pivot[1] + part.by, minZ = pivot[2] + part.bz;
			Map<String, Object> cube = ordered(
				"origin", new float[] {minX, 24.0F - (minY + part.h), minZ},
				"size", new int[] {part.w, part.h, part.d},
				"uv", new int[] {part.u, part.v});
			if (part.mirror) {
				cube.put("mirror", true);
			}
			Map<String, Object> bone = ordered("name", part.id);
			if (part.parent != null) {
				bone.put("parent", part.parent.id);
			}
			bone.put("pivot", new float[] {pivot[0], 24.0F - pivot[1], pivot[2]});
			if (part.restXRot != 0.0F) {
				bone.put("rotation", new float[] {round(part.restXRot * RAD_TO_DEG), 0.0F, 0.0F});
			}
			bone.put("cubes", List.of(cube));
			bones.add(bone);
		}
		Map<String, Object> description = ordered(
			"identifier", "geometry.longnosemonkey.long_nose_monkey",
			"texture_width", MonkeyModel.TEXTURE_SIZE,
			"texture_height", MonkeyModel.TEXTURE_SIZE,
			"visible_bounds_width", 2,
			"visible_bounds_height", 2,
			"visible_bounds_offset", new float[] {0.0F, 0.75F, 0.0F});
		return ordered("format_version", "1.12.0", "minecraft:geometry", List.of(ordered("description", description, "bones", bones)));
	}

	/** Java radians-per-tick expressions as Molang (degrees): sin(t * k + phase) * amplitude. */
	private static String sinT(final double k, final double phase, final double amplitudeRad) {
		return "math.sin(query.life_time * " + fmt(20.0 * k * RAD_TO_DEG) + (phase != 0 ? " + " + fmt(phase * RAD_TO_DEG) : "") + ") * " + fmt(amplitudeRad * RAD_TO_DEG);
	}

	private static String cosStride(final double mult, final double phaseRad, final double amplitudeRad) {
		return "math.cos(query.modified_distance_moved * " + fmt(0.6662 * mult * RAD_TO_DEG) + (phaseRad != 0 ? " + " + fmt(phaseRad * RAD_TO_DEG) : "")
			+ ") * " + fmt(amplitudeRad * RAD_TO_DEG) + " * query.modified_move_speed";
	}

	/**
	 * Bedrock animations are additive to the rest pose and use degrees with the same signs as the Java
	 * model (vanilla wolf: Java body xRot = pi/2 is Bedrock 90; leg swing is +cos in both).
	 * Positions: Java (x, y, z) offsets become (x, -y, z) because Bedrock's y points up.
	 */
	static Map<String, Object> animations() {
		String notSitting = "(1.0 - query.is_sitting)";
		Map<String, Object> idle = ordered(
			"head", rot("query.target_x_rotation", "query.target_y_rotation", sinT(0.045, 0, 0.05)),
			"nose", rot(sinT(0.09, 0, 0.06), "0", sinT(0.067, 0, 0.07)),
			"nose_tip", rot(sinT(0.09, 0.8, 0.12) + " + " + cosStride(2, 0, 0.25), "0", sinT(0.067, 0.5, 0.1)),
			"tail", rot(sinT(0.06, 0, 0.08) + " * " + notSitting, "0", sinT(0.08, 0, 0.12) + " + " + cosStride(1, 0, 0.45)),
			"tail_tip", rot(sinT(0.06, 1.0, 0.15) + " * " + notSitting, "0", "0"));
		Map<String, Object> walk = ordered(
			"right_arm", rot(cosStride(1, 0, 1.1), "0", "0"),
			"left_arm", rot(cosStride(1, Math.PI, 1.1), "0", "0"),
			"right_leg", rot(cosStride(1, Math.PI, 1.2), "0", "0"),
			"left_leg", rot(cosStride(1, 0, 1.2), "0", "0"),
			"body", rot(sinT(0.1, 0, 0.015), "0", "0"));
		Map<String, Object> sit = ordered(
			"body", rotPos((-1.1F - MonkeyModel.BODY_PITCH) * RAD_TO_DEG, 0, 0, 0, -4.0F, 0.5F),
			"head", rotPos(0, 0, 0, 0, -0.5F, 3.0F),
			"right_arm", rotPos(-0.15F * RAD_TO_DEG, 0, 0.08F * RAD_TO_DEG, 0, 0, 1.5F),
			"left_arm", rotPos(-0.15F * RAD_TO_DEG, 0, -0.08F * RAD_TO_DEG, 0, 0, 1.5F),
			"right_leg", rotPos(-90.0F, 0.15F * RAD_TO_DEG, 0, 0, -5.5F, -2.5F),
			"left_leg", rotPos(-90.0F, -0.15F * RAD_TO_DEG, 0, 0, -5.5F, -2.5F),
			"tail", rotPos((1.35F - MonkeyModel.TAIL_PITCH) * RAD_TO_DEG, 0, 0, 0, -9.0F, -1.3F),
			"tail_tip", rotPos((-0.2F - MonkeyModel.TAIL_TIP_PITCH) * RAD_TO_DEG, 0, 0, 0, 0, 0));
		// Geyser renders baby wolves at 0.5 scale; the Java baby head is 0.75, i.e. 1.5x relative.
		Map<String, Object> baby = ordered("head", ordered("scale", 1.5));
		String prefix = "animation.longnosemonkey.long_nose_monkey.";
		return ordered("format_version", "1.8.0", "animations", ordered(
			prefix + "idle", ordered("loop", true, "bones", idle),
			prefix + "walk", ordered("loop", true, "bones", walk),
			prefix + "sit", ordered("loop", true, "bones", sit),
			prefix + "baby", ordered("loop", true, "bones", baby)));
	}

	private static Map<String, Object> rot(final String x, final String y, final String z) {
		return ordered("rotation", List.of(x, y, z));
	}

	private static Map<String, Object> rotPos(final float rx, final float ry, final float rz, final float x, final float y, final float z) {
		Map<String, Object> m = new LinkedHashMap<>();
		if (rx != 0 || ry != 0 || rz != 0) {
			m.put("rotation", new float[] {round(rx), round(ry), round(rz)});
		}
		if (x != 0 || y != 0 || z != 0) {
			m.put("position", new float[] {x, y, z});
		}
		return m;
	}

	static Map<String, Object> renderController() {
		List<String> skins = new ArrayList<>();
		skins.add("Texture.wild");
		for (int i = 0; i < DYE_RGB.length; i++) {
			skins.add("Texture.collar_" + i);
		}
		// Property value: 0 = wild (no collar), 1..16 = tamed with dye id (value - 1).
		Map<String, Object> controller = ordered(
			"arrays", Map.of("textures", Map.of("Array.skins", skins)),
			"geometry", "Geometry.default",
			"materials", List.of(Map.of("*", "Material.default")),
			"textures", List.of("Array.skins[math.clamp(query.property('" + BEDROCK_COLLAR_PROPERTY + "'), 0, 16)]"));
		return ordered("format_version", "1.8.0", "render_controllers", Map.of("controller.render.longnosemonkey.long_nose_monkey", controller));
	}

	/** Skin with the white collar overlay multiplied by the dye colour (same as the Fabric collar layer). */
	static BufferedImage withCollar(final BufferedImage skin, final BufferedImage collar, final int rgb) {
		BufferedImage out = new BufferedImage(skin.getWidth(), skin.getHeight(), BufferedImage.TYPE_INT_ARGB);
		float tr = ((rgb >> 16) & 0xFF) / 255.0F, tg = ((rgb >> 8) & 0xFF) / 255.0F, tb = (rgb & 0xFF) / 255.0F;
		for (int y = 0; y < skin.getHeight(); y++) {
			for (int x = 0; x < skin.getWidth(); x++) {
				int s = skin.getRGB(x, y);
				int c = collar.getRGB(x, y);
				float a = ((c >>> 24) & 0xFF) / 255.0F;
				if (a <= 0.0F) {
					out.setRGB(x, y, s);
					continue;
				}
				int r = blend((s >> 16) & 0xFF, ((c >> 16) & 0xFF) * tr, a);
				int g = blend((s >> 8) & 0xFF, ((c >> 8) & 0xFF) * tg, a);
				int b = blend(s & 0xFF, (c & 0xFF) * tb, a);
				int sa = Math.max((s >>> 24) & 0xFF, Math.round(a * 255));
				out.setRGB(x, y, (sa << 24) | (r << 16) | (g << 8) | b);
			}
		}
		return out;
	}

	private static int blend(final int base, final float over, final float alpha) {
		return Math.min(255, Math.round(base * (1.0F - alpha) + over * alpha));
	}

	// ------------------------------------------------------------------ helpers

	private byte[] read(final String path) throws IOException {
		return Files.readAllBytes(this.assets.resolve(path));
	}

	static Map<String, Object> ordered(final Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}

	private static byte[] json(final Object o) {
		return (GSON.toJson(o) + "\n").getBytes(StandardCharsets.UTF_8);
	}

	private static float round(final float f) {
		return Math.round(f * 1000.0F) / 1000.0F;
	}

	private static String fmt(final double d) {
		return String.format(java.util.Locale.ROOT, "%.4f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
	}

	private static int[] semver(final String version) {
		String[] parts = version.split("[.-]");
		int[] out = new int[3];
		for (int i = 0; i < 3 && i < parts.length; i++) {
			try {
				out[i] = Integer.parseInt(parts[i]);
			} catch (NumberFormatException ignored) {
				out[i] = 0;
			}
		}
		return out;
	}

	private static byte[] png(final BufferedImage img) throws IOException {
		ByteArrayOutputStream bos = new ByteArrayOutputStream();
		ImageIO.write(img, "png", bos);
		return bos.toByteArray();
	}

	/** Deterministic zip: sorted entries and a fixed timestamp, so the SHA-1 only changes with content. */
	static byte[] zip(final Map<String, byte[]> files) throws IOException {
		ByteArrayOutputStream bos = new ByteArrayOutputStream();
		try (ZipOutputStream zos = new ZipOutputStream(bos)) {
			for (Map.Entry<String, byte[]> e : new TreeMap<>(files).entrySet()) {
				ZipEntry entry = new ZipEntry(e.getKey());
				entry.setTimeLocal(LocalDateTime.of(2026, 1, 1, 0, 0));
				zos.putNextEntry(entry);
				zos.write(e.getValue());
				zos.closeEntry();
			}
		}
		return bos.toByteArray();
	}

	public static String sha1(final byte[] data) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	static void write(final OutputStream out, final byte[] data) throws IOException {
		out.write(data);
	}
}
