package com.longnosemonkey.paper;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StudioPacksTest {
    private static final Path WOODLAND = Path.of("../outputs/Paper.zip");
    private static final Path FROST = Path.of("../outputs/frostbun/Frostbun-Paper.zip");
    @TempDir Path root;

    private StudioPacks load() {
        return new StudioPacks(root, Logger.getAnonymousLogger());
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(bytes)) {
            for (var file : files.entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Map<String, byte[]> unpack(Path path) throws IOException {
        var files = new HashMap<String, byte[]>();
        try (var in = new ZipInputStream(Files.newInputStream(path))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null;) files.put(e.getName(), in.readAllBytes());
        }
        return files;
    }

    @Test void mergesResourcesAndForgetsRemovedUploads() throws IOException {
        Path dir = Files.createDirectory(root.resolve("packs"));
        Files.copy(FROST, dir.resolve("z.ZIP"));
        Files.copy(WOODLAND, dir.resolve("b.zip"));
        var first = unpack(WOODLAND);
        first.put("creatures.json", new String(first.get("creatures.json")).replace("Mosswing", "First").getBytes());
        Files.write(dir.resolve("a.zip"), zip(first));
        try (var packs = load()) {
            assertEquals("First", packs.specs.get("mosswing").name());
            assertTrue(packs.specs.containsKey("frostbun"));
            assertEquals(2, packs.bedrock.size());
            var monkey = zip(Map.of("pack.mcmeta", new byte[]{1}));
            var assets = unpack(Files.write(root.resolve("merged.zip"), packs.javaPack(new ByteArrayInputStream(monkey))));
            assertArrayEquals(new byte[]{1}, assets.get("pack.mcmeta"));
            assertTrue(assets.containsKey("assets/studio/items/mosswing.json"));
            assertTrue(assets.containsKey("assets/studio/items/frostbun.json"));
        }
        Files.delete(dir.resolve("z.ZIP"));
        try (var packs = load()) {
            assertFalse(packs.specs.containsKey("frostbun"));
            assertEquals(1, packs.bedrock.size());
        }
    }

    @Test void legacyPairAndNewUploadCoexist() throws IOException {
        var files = unpack(WOODLAND);
        for (String name : List.of("creatures.json", "studio-geyser.zip")) Files.write(root.resolve(name), files.get(name));
        Files.copy(FROST, Files.createDirectory(root.resolve("packs")).resolve("new.zip"));
        try (var packs = load()) {
            assertTrue(packs.specs.keySet().containsAll(List.of("mosswing", "frostbun")));
            assertEquals(2, packs.bedrock.size());
        }
    }

    @Test void brokenUploadsAreAtomicAndDoNotBlockLaterFiles() throws IOException {
        Path dir = Files.createDirectory(root.resolve("packs"));
        Files.writeString(dir.resolve("a.zip"), "not a zip");
        var files = unpack(WOODLAND);
        files.put("../escaped", new byte[1]);
        Files.write(dir.resolve("b.zip"), zip(files));
        files.remove("../escaped");
        var java = unpack(Files.write(root.resolve("java.zip"), files.get("studio-java.zip")));
        for (String key : List.of("../escaped", "huge")) {
            java.put(key, new byte[key.equals("huge") ? 5 * 1024 * 1024 : 1]);
            files.put("studio-java.zip", zip(java));
            Files.write(dir.resolve(key.equals("huge") ? "c.zip" : "d.zip"), zip(files));
            java.remove(key);
        }
        files.put("studio-java.zip", new byte[10]);
        Files.write(dir.resolve("e.zip"), zip(files));
        Files.copy(FROST, dir.resolve("z.zip"));
        try (var packs = load()) {
            assertEquals(Set.of("frostbun"), packs.specs.keySet());
            assertEquals(1, packs.bedrock.size());
            assertFalse(Files.exists(root.resolve("escaped")));
        }
    }
}
