package com.longnosemonkey;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public record CreaturePack(int version, List<Spec> creatures) {
    public record Part(String id, String parent, float[] at, int[] size, int color, String motion, boolean collar) {
        public int textureRow() { return collar ? 6 : color; }
    }
    public record Spec(String id, String name, List<Part> parts, int health, float speed, float width,
                       float height, float tempo, float swing, String tame, String breed, String drop,
                       String temperament, String habitat, List<Clip> animations, Float scale, CreatureEngine engine, List<Part> babyParts) {
        // Rendering only: the gameplay spec remains attached to the original creature.
        public Spec modelForAge(boolean baby) {
            if (!baby || babyParts == null) return this;
            return new Spec(id, name, babyParts, health, speed, width, height, tempo, swing,
                tame, breed, drop, temperament, habitat, animations, scale, engine, null);
        }
        public boolean hasCollar() {
            return parts.stream().anyMatch(Part::collar) || babyParts != null && babyParts.stream().anyMatch(Part::collar);
        }
        public boolean spawnsInWater() {
            return engine.aquatic() && (engine.movement().type().equals("swim") || habitat.equals("river") || habitat.equals("ocean"));
        }
        public float modelScale() { return scale == null ? 1f : scale; }
        public float worldWidth() { return Math.clamp(width * modelScale(), .05f, 128f); }
        public float worldHeight() { return Math.clamp(height * modelScale(), .05f, 128f); }
        /** Largest uniformly scaled adult wolf fitting both authored axes, within vanilla limits. */
        public double proxyScale() { return Math.clamp(Math.min(worldWidth() / .6, worldHeight() / .85), .0625, 16); }
        public Spec {
            if (engine == null) engine = CreatureEngine.DEFAULT;
            if (animations == null) animations = List.of(); // original v1 packs
        }
        public boolean handles(String name) {
            return clip(name) != null || engine.events().stream().anyMatch(r -> r.on().equals(name));
        }
        public Clip clip(boolean sitting, boolean moving) {
            return clip(sitting ? "sit" : moving ? "walk" : "idle");
        }
        public Clip clip(String state) {
            for (Clip clip : animations) if (clip.trigger.equals(state)) return clip;
            return null;
        }
    }
    public record Clip(String name, String trigger, float seconds, List<Track> tracks, float hopHeight, boolean overlay) {
        public boolean usesGaitHeight(Spec spec) {
            var root = track(spec.parts.getFirst().id);
            return overlay && hopHeight == 0 && (root == null || root.offsets == null);
        }
        public float lift(float phase) {
            float t = phase % 1;
            return 4 * hopHeight * t * (1 - t);
        }
        public Track track(String part) {
            for (Track track : tracks) if (track.part.equals(part)) return track;
            return null;
        }
    }
    public record Track(String part, int[][] frames, float[] times, String interpolation, float[][] offsets, float[] scales) {
        public float time(int i) { return times == null ? (float)i / frames.length : times[i]; }
        private int index(float t) {
            if (times == null) return (int)(t * frames.length);
            int i = 0;
            while (i + 1 < times.length && times[i+1] <= t) i++;
            return i;
        }
        private float mix(float t, int i, float a, float b) {
            if ("step".equals(interpolation)) return a;
            float end = i + 1 == frames.length ? 1 : time(i+1);
            return a + (b-a) * ((t-time(i))/(end-time(i)));
        }
        public float radians(float phase, int axis) {
            int i = index(phase % 1);
            return (float)Math.toRadians(mix(phase % 1, i, frames[i][axis], frames[(i+1)%frames.length][axis]));
        }
        public float offset(float phase, int axis) {
            if (offsets == null) return 0;
            int i = index(phase % 1);
            return mix(phase % 1, i, offsets[i][axis], offsets[(i+1)%frames.length][axis]);
        }
        public float scale(float phase) {
            if (scales == null) return 1;
            int i = index(phase % 1);
            return mix(phase % 1, i, scales[i], scales[(i+1)%frames.length]);
        }
        void validate(boolean root, boolean hop) {
            check(frames.length > 0 && frames.length <= 16);
            check(interpolation == null || Set.of("linear", "step").contains(interpolation));
            if (times != null) {
                check(times.length == frames.length && times[0] == 0);
                for (int i = 1; i < times.length; i++) check(times[i] <= .999f && times[i]-times[i-1] >= .0009899f);
            }
            if (offsets != null) {
                check(root && !hop && offsets.length == frames.length);
                for (float[] v : offsets) {
                    check(v.length == 3);
                    for (float x : v) check(Math.abs(x) <= 64);
                }
            }
            if (scales != null) {
                check(root && scales.length == frames.length);
                for (float x : scales) check(x >= .25f && x <= 4);
            }
        }
    }

    static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Invalid Creature Studio pack");
    }

    // Gson otherwise silently accepts unknown steps, string booleans and numeric strings.
    // Keep the original v1 pack envelope permissive; check the new data-only fields here.
    private static void fields(JsonObject object, Class<?> schema, String... required) {
        for (String key : required) check(object.has(key));
        for (var entry : object.entrySet()) {
            var field = Arrays.stream(schema.getRecordComponents()).filter(f -> f.getName().equals(entry.getKey())).findFirst().orElseThrow();
            var value = entry.getValue().getAsJsonPrimitive();
            check(field.getType() == String.class ? value.isString() : field.getType() == Boolean.class ? value.isBoolean() : value.isNumber());
        }
    }
    private static void validateEngineFields(JsonObject engine) {
        if (engine.has("personality")) for (var v : engine.getAsJsonObject("personality").entrySet()) check(v.getValue().getAsJsonPrimitive().isNumber());
        if (engine.has("rules")) for (var r : engine.getAsJsonArray("rules")) fields(r.getAsJsonObject(), CreatureBrain.Rule.class, "when", "action");
        if (engine.has("attacks")) for (var a : engine.getAsJsonArray("attacks"))
            fields(a.getAsJsonObject(), CreatureCombat.Attack.class, "id", "range", "damage", "windup", "cooldown", "recovery");
        if (engine.has("projectiles")) for (var p : engine.getAsJsonArray("projectiles"))
            fields(p.getAsJsonObject(), CreatureCombat.Projectile.class, "id", "trajectory", "speed", "lifetime");
        if (engine.has("behavior")) fields(engine.getAsJsonObject("behavior"), CreatureEngine.Behavior.class);
        if (engine.has("physics")) fields(engine.getAsJsonObject("physics"), CreatureEngine.Physics.class, "fallDamage");
        if (engine.has("movement")) fields(engine.getAsJsonObject("movement"), CreatureEngine.Movement.class, "type");
        if (!engine.has("events")) return;
        for (var item : engine.getAsJsonArray("events")) {
            var rule = item.getAsJsonObject();
            check(Set.of("on", "actions", "cooldown").containsAll(rule.keySet()));
            if (rule.has("cooldown")) check(rule.getAsJsonPrimitive("cooldown").isNumber());
            for (var step : rule.getAsJsonArray("actions")) {
                var action = step.getAsJsonObject();
                var fields = switch (action.get("type").getAsString()) {
                    case "pause" -> Set.of("type", "delay", "ticks");
                    case "hop" -> Set.of("type", "delay");
                    default -> Set.of("type", "delay", "value");
                };
                check(fields.containsAll(action.keySet()));
                if (action.has("delay")) check(action.getAsJsonPrimitive("delay").isNumber());
                if (action.has("ticks")) check(action.getAsJsonPrimitive("ticks").isNumber());
            }
        }
    }

    private static Set<String> validateParts(List<Part> parts) {
        check(!parts.isEmpty() && parts.size() <= 48);
        var seen = new HashSet<String>();
        for (Part p : parts) {
            check(seen.isEmpty() ? p.parent == null : seen.contains(p.parent));
            check(p.id.matches("[a-z][a-z0-9_]{0,30}") && seen.add(p.id));
            check(p.color >= 0 && p.color < 6 && p.at.length == 3 && p.size.length == 3);
            check(Set.of("head","wing","leg","tail","fixed").contains(p.motion));
            for (float x : p.at) check(Math.abs(x) <= 48);
            for (int d : p.size) check(d >= 1 && d <= 24);
        }
        return seen;
    }

    private static final Set<String> TAMING_ITEMS = tamingItems();

    private static Set<String> tamingItems() {
        try (var stream = CreaturePack.class.getResourceAsStream("taming-items.json")) {
            if (stream == null) throw new IllegalStateException("Missing Studio taming item catalog");
            return Set.of(new Gson().fromJson(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), String[].class));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    public static List<Spec> load(Path path) {
        if (!Files.exists(path)) return List.of();
        try {
            check(Files.size(path) < 1_000_000);
            var data = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            for (var item : data.getAsJsonArray("creatures")) {
                var engine = item.getAsJsonObject().get("engine");
                if (engine != null && !engine.isJsonNull()) validateEngineFields(engine.getAsJsonObject());
            }
            var pack = new Gson().fromJson(data, CreaturePack.class);
            check(pack.version == 1 && !pack.creatures.isEmpty() && pack.creatures.size() <= 16);
            var ids = new HashSet<String>();
            var breedingItems = Set.of("none","apple","carrot","wheat","melon_slice","sweet_berries","bone");
            for (Spec s : pack.creatures) {
                check(ids.add(s.id) && s.id.matches("[a-z][a-z0-9_]{0,30}") && s.name.length() <= 36);
                check(s.health >= 1 && s.health <= 200 && s.speed >= .05f && s.speed <= .6f);
                check(s.modelScale() >= .005f && s.modelScale() <= 128f);
                check(s.width >= .2f && s.width <= 4 && s.height >= .2f && s.height <= 4);
                check(s.tempo >= .1f && s.tempo <= 4 && s.swing >= 0 && s.swing <= 80);
                check(!s.breed.equals("none") || s.engine.behavior() == null || !s.engine.behavior().carries());
                check(TAMING_ITEMS.contains(s.tame) && breedingItems.contains(s.breed));
                check(Set.of("none","feather","leather","emerald","bone","string","glowstone_dust").contains(s.drop));
                check(Set.of("Neutral","Passive","Hostile").contains(s.temperament));
                check(Set.of("forest","plains","jungle","river","ocean","manual").contains(s.habitat));
                var seen = validateParts(s.parts);
                if (s.babyParts != null) validateParts(s.babyParts);
                Set<String> triggers = new HashSet<>();
                check(s.animations.size() <= 32);
                for (Clip clip : s.animations) {
                    check((Set.of("idle", "walk", "sit", "run", "airborne", "fly", "swim", "climb").contains(clip.trigger)
                        || CreatureEvents.trigger(clip.trigger)) && triggers.add(clip.trigger));
                    check(!clip.trigger.equals("sit") || !s.tame.equals("none"));
                    check(!clip.name.isBlank() && clip.name.length() <= 32 && clip.seconds >= .4f && clip.seconds <= 12);
                    check(clip.hopHeight >= 0 && clip.hopHeight <= 64);
                    if (s.engine.movement() != null && Set.of("walk", "run", "airborne", "fly", "swim", "climb").contains(clip.trigger)) check(clip.hopHeight == 0);
                    check((!clip.tracks.isEmpty() || clip.hopHeight > 0) && clip.tracks.size() <= 12);
                    Set<String> targets = new HashSet<>();
                    for (Track track : clip.tracks) {
                        check(seen.contains(track.part) && targets.add(track.part));
                        track.validate(s.parts.getFirst().id.equals(track.part), clip.hopHeight > 0);
                        for (int[] frame : track.frames) {
                            check(frame.length == 3);
                            for (int angle : frame) check(angle >= -180 && angle <= 180);
                        }
                    }
                }
                CreatureEvents.validate(s.engine.events(), triggers);
                var projectiles = new HashSet<String>();
                for (var p : s.engine.projectiles()) check(projectiles.add(p.id()) && (p.origin() == null || seen.contains(p.origin())));
                var attacks = new HashSet<String>();
                for (var a : s.engine.attacks()) {
                    check(attacks.add(a.id()) && (a.projectile() == null || projectiles.contains(a.projectile())));
                    check(a.phase() == null || a.phase() >= 0 && a.phase() <= s.engine.phases().size());
                    check(a.animation() == null || CreatureEvents.trigger(a.animation()) && triggers.contains(a.animation()));
                }
            }
            return pack.creatures;
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot load " + path, e);
        }
    }
}
