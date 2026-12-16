package com.longnosemonkey;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public record CreaturePack(int version, List<Spec> creatures) {
    public record Part(String id, String parent, float[] at, int[] size, int color, String motion) { }
    public record Spec(String id, String name, List<Part> parts, int health, float speed, float width,
                       float height, float tempo, float swing, String tame, String breed, String drop,
                       String temperament, String habitat) { }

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
            }
            return pack.creatures;
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot load " + path, e);
        }
    }
}
