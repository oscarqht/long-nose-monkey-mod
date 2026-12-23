package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StudioPackTest {
    @TempDir Path directory;

    @Test void javaDisplayKeepsSnoutForwardAndPreservesAnimatedPivot() {
        var pose = new org.joml.Matrix4f().scale(4).translate(0.05f, 0, -0.1f).rotateY(0.2f);
        var original = new org.joml.Matrix4f(pose);
        var snout = new org.joml.Vector3f(0, 4, 15).div(64);
        var tail = new org.joml.Vector3f(-2, 7, -27).div(64);
        var rendered = StudioPose.displayMatrix(pose).rotateY((float) Math.PI);
        assertEquals(original, pose);
        assertEquals(0, original.transformPosition(new org.joml.Vector3f(snout))
            .distance(rendered.transformPosition(snout)), 1e-5);
        assertTrue(snout.z > rendered.transformPosition(tail).z);
    }

    @Test void missingPackIsOptional() {
        assertTrue(CreaturePack.load(directory.resolve("creatures.json")).isEmpty());
    }

    @Test void validatesBeforeRegistration() throws Exception {
        Path file = directory.resolve("creatures.json");
        String spec = """
            {"id":"fox","name":"Fox","health":18,"speed":0.3,"width":1,"height":1,
             "tempo":1,"swing":30,"tame":"apple","breed":"none","drop":"feather",
             "temperament":"Neutral","habitat":"forest",
             "parts":[{"id":"body","parent":null,"at":[0,4,0],"size":[8,8,8],"color":0,"motion":"fixed"}]}
            """;
        String pack = "{\"version\":1,\"creatures\":[" + spec + "," + spec.replace("fox", "kit") + "]}";
        Files.writeString(file, pack);
        assertEquals(2, CreaturePack.load(file).size());
        assertEquals(1f, CreaturePack.load(file).getFirst().modelScale());
        for (String item : List.of("cookie", "bread", "honey_bottle", "cooked_cod", "bone", "wheat", "none")) {
            Files.writeString(file, pack.replace("apple", item));
            assertEquals(item, CreaturePack.load(file).getFirst().tame());
        }
        Files.writeString(file, pack.replace("none", "cookie"));
        assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        Files.writeString(file, pack.replace("\"width\":1", "\"width\":1,\"scale\":60"));
        assertEquals(60f, CreaturePack.load(file).getFirst().worldHeight());
        for (String invalid : new String[]{pack.replace("kit", "fox"), pack.replace("\"width\":1", "\"width\":1,\"scale\":0"), pack.replace("null", "\"body\""),
                pack.replace("18", "800"), pack.replace("fox", "../fox"), pack.replace("apple", "unknown")}) {
            Files.writeString(file, invalid);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
    }

    @Test void selectsAndValidatesBabyGeometryWithoutChangingGameplaySpec() throws Exception {
        Path file = directory.resolve("creatures.json");
        String json = """
            {"version":1,"creatures":[{"id":"fox","name":"Fox","health":18,"speed":0.3,"width":1,"height":1,
             "tempo":1,"swing":30,"tame":"apple","breed":"apple","drop":"none",
             "temperament":"Neutral","habitat":"forest",
             "parts":[{"id":"body","parent":null,"at":[0,4,0],"size":[8,8,8],"color":0,"motion":"fixed"}],
             "babyParts":[{"id":"kit_body","parent":null,"at":[0,3,0],"size":[5,6,5],"color":0,"motion":"fixed"}]}]}
            """;
        Files.writeString(file, json);
        var spec = CreaturePack.load(file).getFirst();
        var baby = spec.modelForAge(true);
        assertEquals("kit_body", baby.parts().getFirst().id());
        assertEquals("body", spec.parts().getFirst().id());
        assertEquals(spec.id(), baby.id());
        assertEquals(spec.worldHeight(), baby.worldHeight());
        assertSame(spec, spec.modelForAge(false));
        assertFalse(spec.hasCollar(), "legacy packs have no collar");
        Files.writeString(file, json.replace("\"kit_body\",\"parent\"", "\"kit_body\",\"collar\":true,\"parent\""));
        var collared = CreaturePack.load(file).getFirst();
        assertTrue(collared.hasCollar());
        assertEquals(0, collared.parts().getFirst().textureRow());
        assertEquals(6, collared.modelForAge(true).parts().getFirst().textureRow());
        Files.writeString(file, json.replace("[5,6,5]", "[0,6,5]"));
        assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
    }

    @Test void customPoseRotatesAboutCenterAndCarriesChildren() throws Exception {
        Path file = directory.resolve("creatures.json");
        String json = """
            {"version":1,"creatures":[{"id":"fox","name":"Fox","health":18,"speed":0.3,"width":1,"height":1,
             "tempo":1,"swing":30,"tame":"apple","breed":"none","drop":"feather",
             "temperament":"Neutral","habitat":"forest",
             "parts":[{"id":"body","parent":null,"at":[0,4,0],"size":[8,8,8],"color":0,"motion":"fixed"},
                      {"id":"nose","parent":"body","at":[4,4,0],"size":[2,2,2],"color":0,"motion":"fixed"}],
             "animations":[{"name":"Roll","trigger":"idle","seconds":2,
               "tracks":[{"part":"body","frames":[[0,0,0],[0,0,90]]}]}]}]}
            """;
        Files.writeString(file, json);
        var spec = CreaturePack.load(file).getFirst();
        assertNull(spec.clip(false, true));
        assertNull(spec.clip(true, false));
        var clip = spec.clip(false, false);
        assertEquals(Math.PI/4, clip.track("body").radians(.75f, 2), .0001);
        var poses = StudioPose.transforms(spec, new CreatureRig(spec), clip, 20, 1, false, 0);
        assertSame(poses.get("body"), poses.get("nose"));
        var nose = poses.get("nose").transformPosition(new org.joml.Vector3f(4f/64, 4f/64, 0));
        assertEquals(0, nose.x, .0001);
        assertEquals(.5, nose.y, .0001);
        assertEquals(0, clip.lift(.5f));
        String hop = json.replace("\"seconds\":2", "\"seconds\":2,\"hopHeight\":32");
        Files.writeString(file, hop);
        var hopping = CreaturePack.load(file).getFirst();
        var jump = hopping.clip(false, false);
        assertEquals(0, jump.lift(1));
        var airborne = StudioPose.transforms(hopping, new CreatureRig(hopping), jump, 20, 1, false, 0);
        assertSame(airborne.get("body"), airborne.get("nose"));
        assertEquals(2.5, airborne.get("nose").transformPosition(new org.joml.Vector3f(4f/64, 4f/64, 0)).y, .0001);
        for (String bad : new String[]{hop.replace("32", "65"), json.replace("90", "181"), json.replace("idle", "unknown"),
                json.replace("body", "other").replace("part\":\"other", "part\":\"missing")}) {
            Files.writeString(file, bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
    }

    @Test void jointsStayTogetherAcrossStatesAndCustomCycles() throws Exception {
        Path file = directory.resolve("creatures.json");
        Files.writeString(file, """
            {"version":1,"creatures":[{"id":"bun","name":"Bun","health":18,"speed":0.3,"width":1,"height":1,
             "tempo":1,"swing":80,"tame":"apple","breed":"none","drop":"feather",
             "temperament":"Neutral","habitat":"forest",
             "parts":[{"id":"body","parent":null,"at":[0,10,0],"size":[8,8,8],"color":0,"motion":"fixed"},
                      {"id":"leg","parent":"body","at":[2,4,0],"size":[2,4,2],"color":0,"motion":"leg"},
                      {"id":"paw","parent":"leg","at":[2,1,0],"size":[2,2,2],"color":0,"motion":"fixed"}],
             "animations":[{"name":"Curl","trigger":"idle","seconds":2,
               "tracks":[{"part":"body","frames":[[0,0,45]]},{"part":"leg","frames":[[-180,0,0],[180,0,0]]},
                         {"part":"paw","frames":[[0,60,0],[0,-60,0]]}]}]}]}
            """);
        var spec = CreaturePack.load(file).getFirst();
        var rig = new CreatureRig(spec);
        assertEquals(6.125f, rig.pivot("leg")[1]);
        assertEquals(2.125f, rig.pivot("paw")[1]);
        assertTrue(rig.gait(4, 32, true, 1).height() < 0);
        assertTrue(rig.gait(4, 32, false, 1).swing() > rig.gait(4, 32, false, .5f).swing());
        for (int tick = 0; tick <= 160; tick++) {
            boolean sitting = tick >= 80 && tick < 120;
            float speed = tick < 40 ? .5f : tick < 120 ? 1 : 0;
            var poses = StudioPose.transforms(spec, rig, spec.clip(sitting, speed > 0), tick, .55f, sitting, speed);
            for (var part : spec.parts()) {
                if (part.parent() == null) continue;
                var at = new org.joml.Vector3f(rig.pivot(part.id())).div(64);
                var parent = poses.get(part.parent()).transformPosition(new org.joml.Vector3f(at));
                assertEquals(0, parent.distance(poses.get(part.id()).transformPosition(at)), .00001);
            }
        }
    }
}
