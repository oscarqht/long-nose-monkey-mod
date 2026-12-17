package com.longnosemonkey.paper;

import com.longnosemonkey.CreaturePack;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StudioPackTest {
    @TempDir Path directory;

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
        Files.writeString(file, pack.replace("\"width\":1", "\"width\":1,\"scale\":60"));
        assertEquals(60f, CreaturePack.load(file).getFirst().worldHeight());
        for (String invalid : new String[]{pack.replace("kit", "fox"), pack.replace("\"width\":1", "\"width\":1,\"scale\":0"), pack.replace("null", "\"body\""),
                pack.replace("18", "800"), pack.replace("fox", "../fox"), pack.replace("apple", "unknown")}) {
            Files.writeString(file, invalid);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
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
        var poses = StudioPose.transforms(spec, clip, 20, 1);
        assertSame(poses.get("body"), poses.get("nose"));
        var nose = poses.get("nose").transformPosition(new org.joml.Vector3f(4f/64, 4f/64, 0));
        assertEquals(0, nose.x, .0001);
        assertEquals(.5, nose.y, .0001);
        for (String bad : new String[]{json.replace("90", "181"), json.replace("idle", "unknown"),
                json.replace("body", "other").replace("part\":\"other", "part\":\"missing")}) {
            Files.writeString(file, bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
    }
}
