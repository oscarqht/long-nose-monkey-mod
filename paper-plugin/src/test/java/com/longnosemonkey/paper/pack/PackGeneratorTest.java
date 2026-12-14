package com.longnosemonkey.paper.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.longnosemonkey.paper.model.MonkeyModel;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class PackGeneratorTest {
	private static final Path PACKS = Path.of(System.getProperty("lnm.packs", "build/generated/packs"));

	private static Map<String, byte[]> unzip(final byte[] zip) throws IOException {
		Map<String, byte[]> files = new HashMap<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
			for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
				files.put(e.getName(), in.readAllBytes());
			}
		}
		return files;
	}

	private static JsonObject json(final Map<String, byte[]> files, final String path) {
		assertNotNull(files.get(path), "missing " + path);
		return JsonParser.parseString(new String(files.get(path), StandardCharsets.UTF_8)).getAsJsonObject();
	}

	@Test
	void javaPackHasEveryPartModelWithValidUvs() throws IOException {
		Map<String, byte[]> files = unzip(Files.readAllBytes(PACKS.resolve(PackGenerator.JAVA_PACK)));
		assertEquals(97, json(files, "pack.mcmeta").getAsJsonObject("pack").get("min_format").getAsInt());
		for (MonkeyModel.Part part : MonkeyModel.PARTS) {
			JsonObject model = json(files, "assets/longnosemonkey/models/item/monkey/" + part.id + ".json");
			json(files, "assets/longnosemonkey/items/monkey/" + part.id + ".json");
			var element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
			for (var from : element.getAsJsonArray("from")) {
				assertTrue(from.getAsFloat() >= -16 && from.getAsFloat() <= 32);
			}
			for (var face : element.getAsJsonObject("faces").entrySet()) {
				for (var uv : face.getValue().getAsJsonObject().getAsJsonArray("uv")) {
					assertTrue(uv.getAsFloat() >= 0 && uv.getAsFloat() <= 16, part.id + " " + face.getKey());
				}
			}
		}
		JsonObject collar = json(files, "assets/longnosemonkey/items/monkey/body_collar.json");
		assertEquals("minecraft:custom_model_data", collar.getAsJsonObject("model").getAsJsonArray("tints").get(0).getAsJsonObject().get("type").getAsString());
		for (String tex : List.of("item/monkey/skin.png", "item/monkey/collar.png", "item/long_nose_monkey_spawn_egg.png")) {
			assertNotNull(files.get("assets/longnosemonkey/textures/" + tex), tex);
		}
		JsonObject sounds = json(files, "assets/longnosemonkey/sounds.json");
		for (String event : PackGenerator.SOUND_EVENTS) {
			for (var s : sounds.getAsJsonObject("entity.long_nose_monkey." + event).getAsJsonArray("sounds")) {
				String file = s.getAsString().replace("longnosemonkey:", "assets/longnosemonkey/sounds/") + ".ogg";
				assertNotNull(files.get(file), file);
			}
		}
		assertNotNull(files.get("assets/longnosemonkey/lang/en_us.json"));
	}

	@Test
	void mirroredLimbsUseMirroredUvs() {
		var right = PackGenerator.faceUvs(MonkeyModel.Part.RIGHT_ARM);
		var left = PackGenerator.faceUvs(MonkeyModel.Part.LEFT_ARM);
		assertArrayEquals(new float[] {right.get("north")[2], right.get("north")[1], right.get("north")[0], right.get("north")[3]}, left.get("north"));
		assertArrayEquals(right.get("west"), new float[] {left.get("east")[2], left.get("east")[1], left.get("east")[0], left.get("east")[3]});
	}

	@Test
	void bedrockPackDefinesTheCustomEntity() throws IOException {
		Map<String, byte[]> files = unzip(Files.readAllBytes(PACKS.resolve(PackGenerator.BEDROCK_PACK)));
		JsonObject manifest = json(files, "manifest.json");
		assertEquals(PackGenerator.BEDROCK_HEADER_UUID, manifest.getAsJsonObject("header").get("uuid").getAsString());
		JsonObject entity = json(files, "entity/long_nose_monkey.entity.json").getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
		assertEquals(PackGenerator.BEDROCK_ENTITY, entity.get("identifier").getAsString());
		for (var tex : entity.getAsJsonObject("textures").entrySet()) {
			assertNotNull(files.get(tex.getValue().getAsString() + ".png"), tex.getKey());
		}
		var bones = json(files, "models/entity/long_nose_monkey.geo.json").getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones");
		assertEquals(MonkeyModel.PARTS.length, bones.size());
		String controller = new String(files.get("render_controllers/long_nose_monkey.render_controllers.json"), StandardCharsets.UTF_8);
		assertTrue(controller.contains("query.property('longnosemonkey:collar')"));
		JsonObject anims = json(files, "animations/long_nose_monkey.animation.json").getAsJsonObject("animations");
		for (String a : List.of("idle", "walk", "sit", "baby")) {
			assertNotNull(anims.get("animation.longnosemonkey.long_nose_monkey." + a), a);
		}
		JsonObject defs = json(files, "sounds/sound_definitions.json").getAsJsonObject("sound_definitions");
		for (String event : PackGenerator.SOUND_EVENTS) {
			for (var s : defs.getAsJsonObject("longnosemonkey:entity.long_nose_monkey." + event).getAsJsonArray("sounds")) {
				assertNotNull(files.get(s.getAsJsonObject().get("name").getAsString() + ".ogg"));
			}
		}
		assertTrue(new String(files.get("texts/en_US.lang"), StandardCharsets.UTF_8).contains("entity.longnosemonkey:long_nose_monkey.name=Long-Nose Monkey"));
	}

	/** Mojang's own wolf: Java (-1, 13.5, -7) pivot is Bedrock [-1, 10.5, -7]; Java xRot pi/2 is Bedrock 90. */
	@Test
	void bedrockGeometryUsesVanillaAxisConventions() {
		var bones = new java.util.HashMap<String, Map<String, Object>>();
		@SuppressWarnings("unchecked")
		var geo = (List<Map<String, Object>>) PackGenerator.geometry().get("minecraft:geometry");
		@SuppressWarnings("unchecked")
		var list = (List<Map<String, Object>>) geo.get(0).get("bones");
		list.forEach(b -> bones.put((String) b.get("name"), b));
		assertArrayEquals(new float[] {-3.5F, 11.0F, -3.0F}, (float[]) bones.get("right_arm").get("pivot"));
		// the tail hangs backwards: same sign as the Java rest rotation (0.55 rad)
		assertEquals(31.513F, ((float[]) bones.get("tail").get("rotation"))[0], 0.01F);
		assertEquals(-11.459F, ((float[]) bones.get("body").get("rotation"))[0], 0.01F);
		String anims = com.google.gson.JsonParser.parseString(new com.google.gson.Gson().toJson(PackGenerator.animations())).toString();
		assertTrue(anims.contains("\"right_leg\":{\"rotation\":[-90.0,8.594,0.0]"), anims);
	}

	@Test
	void zipsAreDeterministic() throws IOException {
		Map<String, byte[]> files = Map.of("b.txt", "b".getBytes(), "a.txt", "a".getBytes());
		assertEquals(PackGenerator.sha1(PackGenerator.zip(files)), PackGenerator.sha1(PackGenerator.zip(new HashMap<>(files))));
		String recorded = Files.readString(PACKS.resolve(PackGenerator.JAVA_PACK + ".sha1")).trim();
		assertEquals(recorded, PackGenerator.sha1(Files.readAllBytes(PACKS.resolve(PackGenerator.JAVA_PACK))));
	}

	@Test
	void packServiceServesThePackWithItsSha1() throws Exception {
		byte[] pack = Files.readAllBytes(PACKS.resolve(PackGenerator.JAVA_PACK));
		int port;
		try (ServerSocket s = new ServerSocket(0)) {
			port = s.getLocalPort();
		}
		PackService service = new PackService(pack, Logger.getLogger("test"));
		try {
			assertEquals(List.of("127.0.0.1"), service.start(List.of("127.0.0.1"), port, "127.0.0.1"));
			HttpURLConnection c = (HttpURLConnection) URI.create(service.url()).toURL().openConnection();
			assertEquals(200, c.getResponseCode());
			byte[] body = c.getInputStream().readAllBytes();
			assertEquals(PackGenerator.sha1(pack), PackGenerator.sha1(body));
			assertEquals(service.sha1(), c.getHeaderField("X-Pack-SHA1"));
			HttpURLConnection missing = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/other.zip").toURL().openConnection();
			assertEquals(404, missing.getResponseCode());
		} finally {
			service.stop();
		}
		assertTrue(PackService.isTailscale(new byte[] {100, 99, 123, 84}));
		assertTrue(!PackService.isTailscale(new byte[] {100, (byte) 128, 0, 1}));
		assertTrue(!PackService.isTailscale(new byte[] {127, 0, 0, 1}));
	}
}
