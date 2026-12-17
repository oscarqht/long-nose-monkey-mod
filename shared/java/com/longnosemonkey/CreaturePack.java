package com.longnosemonkey;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public record CreaturePack(int version, List<Spec> creatures) {
    public record Part(String id, String parent, float[] at, int[] size, int color, String motion) { }
    public record Spec(String id, String name, List<Part> parts, int health, float speed, float width,
                       float height, float tempo, float swing, String tame, String breed, String drop,
                       String temperament, String habitat, List<Clip> animations, Float scale) {
        public float modelScale() { return scale == null ? 1f : scale; }
        public float worldWidth() { return Math.clamp(width * modelScale(), .05f, 128f); }
        public float worldHeight() { return Math.clamp(height * modelScale(), .05f, 128f); }
        public Spec {
            if (animations == null) animations = List.of(); // original v1 packs
        }
        public Clip clip(boolean sitting, boolean moving) {
            String state = sitting ? "sit" : moving ? "walk" : "idle";
            for (Clip clip : animations) if (clip.trigger.equals(state)) return clip;
            return null;
        }
    }
    public record Clip(String name, String trigger, float seconds, List<Track> tracks) {
        public Track track(String part) {
            for (Track track : tracks) if (track.part.equals(part)) return track;
            return null;
        }
    }
    public record Track(String part, int[][] frames) {
        public float radians(float phase, int axis) {
            float pos = (phase % 1) * frames.length;
            int i = (int) pos;
            int start = frames[i][axis], end = frames[(i+1) % frames.length][axis];
            return (float) Math.toRadians(start + (end-start)*(pos-i));
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Invalid Creature Studio pack");
    }

    public static List<Spec> load(Path path) {
        if (!Files.exists(path)) return List.of();
        try {
            check(Files.size(path) < 1_000_000);
            var pack = new Gson().fromJson(Files.readString(path), CreaturePack.class);
            check(pack.version == 1 && !pack.creatures.isEmpty() && pack.creatures.size() <= 16);
            var ids = new HashSet<String>();
            var foods = Set.of("none","apple","carrot","wheat","melon_slice","sweet_berries","bone");
            for (Spec s : pack.creatures) {
                check(ids.add(s.id) && s.id.matches("[a-z][a-z0-9_]{0,30}") && s.name.length() <= 36);
                check(s.health >= 1 && s.health <= 200 && s.speed >= .05f && s.speed <= .6f);
                check(s.modelScale() >= .005f && s.modelScale() <= 128f);
                check(s.width >= .2f && s.width <= 4 && s.height >= .2f && s.height <= 4);
                check(s.tempo >= .1f && s.tempo <= 4 && s.swing >= 0 && s.swing <= 80);
                check(foods.contains(s.tame) && foods.contains(s.breed));
                check(Set.of("none","feather","leather","emerald","bone","string","glowstone_dust").contains(s.drop));
                check(Set.of("Neutral","Passive","Hostile").contains(s.temperament));
                check(Set.of("forest","plains","jungle","manual").contains(s.habitat));
                check(!s.parts.isEmpty() && s.parts.size() <= 48);
                var seen = new HashSet<String>();
                for (Part p : s.parts) {
                    check(seen.isEmpty() ? p.parent == null : seen.contains(p.parent));
                    check(p.id.matches("[a-z][a-z0-9_]{0,30}") && seen.add(p.id));
                    check(p.color >= 0 && p.color < 6 && p.at.length == 3 && p.size.length == 3);
                    check(Set.of("head","wing","leg","tail","fixed").contains(p.motion));
                    for (float x : p.at) check(Math.abs(x) <= 48);
                    for (int d : p.size) check(d >= 1 && d <= 24);
                }
                Set<String> triggers = new HashSet<>();
                for (Clip clip : s.animations) {
                    check(Set.of("idle", "walk", "sit").contains(clip.trigger) && triggers.add(clip.trigger));
                    check(!clip.trigger.equals("sit") || !s.tame.equals("none"));
                    check(!clip.name.isBlank() && clip.name.length() <= 32 && clip.seconds >= .4f && clip.seconds <= 12);
                    check(!clip.tracks.isEmpty() && clip.tracks.size() <= 12);
                    Set<String> targets = new HashSet<>();
                    for (Track track : clip.tracks) {
                        check(seen.contains(track.part) && targets.add(track.part));
                        check(track.frames.length > 0 && track.frames.length <= 16);
                        for (int[] frame : track.frames) {
                            check(frame.length == 3);
                            for (int angle : frame) check(angle >= -180 && angle <= 180);
                        }
                    }
                }
            }
            return pack.creatures;
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot load " + path, e);
        }
    }
}
