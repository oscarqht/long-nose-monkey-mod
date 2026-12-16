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
        for (String invalid : new String[]{pack.replace("kit", "fox"), pack.replace("null", "\"body\""),
                pack.replace("18", "800"), pack.replace("fox", "../fox"), pack.replace("apple", "unknown")}) {
            Files.writeString(file, invalid);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
    }
}
