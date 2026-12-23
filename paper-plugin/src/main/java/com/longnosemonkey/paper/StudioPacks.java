package com.longnosemonkey.paper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.longnosemonkey.CreaturePack;
import com.longnosemonkey.CreaturePack.Spec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.zip.*;

/** One startup snapshot. Uploaded names are never used as extraction paths. */
final class StudioPacks implements AutoCloseable {
    private static final int MIB = 1024 * 1024;
    private static final String DATA = "creatures.json", JAVA = "studio-java.zip", BEDROCK = "studio-geyser.zip";
    final Map<String, Spec> specs = new LinkedHashMap<>();
    final List<Path> bedrock = new ArrayList<>();
    private final Map<String, byte[]> assets = new TreeMap<>();
    private final Map<String, String> owners = new HashMap<>();
    private final Logger log;
    private long remaining = 128L * MIB;

    StudioPacks(Path root, Logger log) {
        this.log = log;
        Path packs = root.resolve("packs");
        if (regular(root.resolve(DATA))) load(root, true);
        try {
            Files.createDirectories(packs);
            require(!Files.isSymbolicLink(packs), "packs directory is a symlink");
            try (var files = Files.list(packs)) {
                files.filter(StudioPacks::regular)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(p -> load(p, false));
            }
        } catch (IOException | RuntimeException e) {
            log.warning("Cannot list Studio packs: " + e);
        }
    }

    private static boolean regular(Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    private void load(Path source, boolean legacy) {
        String name = legacy ? DATA : source.getFileName().toString();
        try {
            Map<String, byte[]> files = new HashMap<>();
            if (legacy) {
                for (String key : List.of(DATA, JAVA, BEDROCK)) {
                    Path file = source.resolve(key);
                    if (regular(file)) {
                        require(Files.size(file) <= 32 * MIB, "oversized " + key);
                        files.put(key, Files.readAllBytes(file));
                    }
                }
            } else {
                files = readZip(source, 64 * MIB, 32 * MIB);
                require(files.keySet().containsAll(List.of(DATA, JAVA, BEDROCK)), "missing required export entries");
            }
            byte[] json = files.get(DATA);
            require(json.length < 1_000_000, "oversized definitions");
            List<Spec> definitions;
            Path temp = Files.createTempFile("studio-", ".json");
            try {
                definitions = CreaturePack.load(Files.write(temp, json));
            } finally {
                Files.deleteIfExists(temp);
            }
            var ids = new HashSet<String>();
            for (Spec spec : definitions) {
                String owner = owners.get(spec.id());
                if (owner == null) ids.add(spec.id());
                else log.warning("Duplicate Studio ID " + spec.id() + " in " + name + "; first wins: " + owner);
            }
            if (ids.isEmpty()) return;
            var java = resources(files.get(JAVA));
            var geyser = resources(files.get(BEDROCK));
            if (files.containsKey(JAVA)) {
                object(java, "pack.mcmeta").get("pack").getAsJsonObject();
                for (String id : ids) require(java.containsKey("assets/studio/items/" + id + ".json"), "missing Java model for " + id);
                java.keySet().removeIf(path -> !javaAsset(path, ids));
            }
            if (files.containsKey(BEDROCK)) {
                var manifest = object(geyser, "manifest.json");
                UUID.fromString(manifest.getAsJsonObject("header").get("uuid").getAsString());
                var module = manifest.getAsJsonArray("modules").get(0).getAsJsonObject();
                require(module.get("type").getAsString().equals("resources"), "not a resource pack");
                UUID.fromString(module.get("uuid").getAsString());
                for (String id : ids) require(geyser.containsKey("entity/" + id + ".entity.json"), "missing Bedrock entity for " + id);
                geyser.keySet().removeIf(path -> !bedrockAsset(path, ids));
            }
            long cost = json.length + size(java) + size(geyser);
            require(cost <= remaining, "128 MiB combined Studio resource limit exceeded");
            // Commit only after both resources and definitions passed validation.
            if (!geyser.isEmpty()) {
                Path pack = Files.createTempFile("studio-geyser-", ".zip");
                try {
                    writeZip(geyser, Files.newOutputStream(pack));
                    bedrock.add(pack);
                } catch (IOException e) {
                    Files.deleteIfExists(pack);
                    throw e;
                }
            }
            assets.putAll(java);
            remaining -= cost;
            for (Spec spec : definitions) if (ids.contains(spec.id())) {
                owners.put(spec.id(), name);
                specs.put(spec.id(), spec);
            }
            log.info("Loaded Studio pack " + name + ": " + ids);
        } catch (IOException | RuntimeException | StackOverflowError e) {
            log.warning("Skipping Studio pack " + name + ": " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static boolean javaAsset(String path, Set<String> ids) {
        for (String prefix : List.of("assets/studio/items/", "assets/studio/models/item/", "assets/studio/textures/item/")) {
            if (path.startsWith(prefix)) return ids.contains(path.substring(prefix.length()).split("[./]", 2)[0]);
        }
        return false;
    }

    private static boolean bedrockAsset(String path, Set<String> ids) {
        if (path.equals("manifest.json") || path.equals("texts/languages.json") || path.equals("texts/en_US.lang")) return true;
        int slash = path.lastIndexOf('/');
        return slash > 0 && Set.of("textures/entity", "models/entity", "entity", "render_controllers", "animations", "animation_controllers")
            .contains(path.substring(0, slash)) && ids.contains(path.substring(slash + 1).split("\\.", 2)[0]);
    }

    private static long size(Map<String, byte[]> files) {
        return files.values().stream().mapToLong(b -> b.length).sum();
    }

    private static JsonObject object(Map<String, byte[]> files, String key) throws IOException {
        require(files.containsKey(key), "missing " + key);
        return JsonParser.parseString(new String(files.get(key), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Map<String, byte[]> resources(byte[] bytes) throws IOException {
        if (bytes == null) return Map.of();
        Path file = Files.createTempFile("studio-", ".zip");
        try {
            var entries = readZip(Files.write(file, bytes), 48 * MIB, 4 * MIB);
            for (String key : entries.keySet()) if (key.endsWith(".json") && !key.equals("texts/languages.json")) object(entries, key);
            return entries;
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static Map<String, byte[]> readZip(Path file, int budget, int maxEntry) throws IOException {
        require(Files.size(file) <= 32 * MIB, "ZIP exceeds 32 MiB");
        var files = new TreeMap<String, byte[]>();
        try (var zip = new ZipFile(file.toFile())) {
            require(zip.size() <= 4096, "too many entries");
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String key = entry.getName();
                require(key.length() <= 256 && key.matches("[a-zA-Z0-9_./-]+") && !key.startsWith("/")
                    && !key.contains("..") && !key.contains("/./") && !key.contains("//"), "unsafe ZIP path");
                require(!files.containsKey(key), "duplicate entry " + key);
                int limit = Math.min(maxEntry, budget);
                require(entry.getSize() <= limit, "oversized entry " + key);
                try (var in = zip.getInputStream(entry)) {
                    byte[] data = in.readNBytes(limit + 1);
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    require(data.length <= limit && data.length == entry.getSize() && crc.getValue() == entry.getCrc(), "corrupt entry " + key);
                    files.put(key, data);
                    budget -= data.length;
                }
            }
        }
        return files;
    }

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    byte[] javaPack(InputStream monkey) throws IOException {
        try (monkey) {
            if (assets.isEmpty()) return monkey.readAllBytes();
            try (var zip = new ZipInputStream(monkey)) {
                for (ZipEntry e; (e = zip.getNextEntry()) != null;) assets.put(e.getName(), zip.readAllBytes());
            }
            var bytes = new ByteArrayOutputStream();
            writeZip(assets, bytes);
            assets.clear();
            return bytes.toByteArray();
        }
    }

    private static void writeZip(Map<String, byte[]> entries, OutputStream output) throws IOException {
        try (var zip = new ZipOutputStream(output)) {
            for (var entry : entries.entrySet()) {
                var key = new ZipEntry(entry.getKey());
                key.setTime(0);
                zip.putNextEntry(key);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }

    public void close() {
        for (Path file : bedrock) try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warning("Cannot clean up " + file + ": " + e);
        }
    }
}
