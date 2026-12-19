package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Controller;
import com.longnosemonkey.CreaturePack;
import com.longnosemonkey.CreatureRig;
import java.nio.file.Files;
import java.nio.file.Path;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StudioEngineTest {
    private static final Path FIXTURE = Path.of("../shared/test/hopper.json");
    private final CreaturePack.Spec spec = CreaturePack.load(FIXTURE).getFirst();

    @Test void physicalHopsRespectNavigationGroundAndCooldown() {
        var c = new Controller(spec);
        assertEquals(0, c.hop(0, true, false, false));
        assertEquals(0, c.hop(1, false, true, false));
        assertEquals(0, c.hop(2, true, true, true));
        double up = c.hop(3, true, true, false);
        double y = 0;
        for (double v = up; v > 0; v = (v - .08) * .98) y += v;
        assertEquals(2.5, y, .00001);
        assertEquals(0, c.hop(18, true, true, false));
        assertEquals(0, c.hop(19, false, true, false));
        assertEquals(up, c.hop(20, true, true, false));
        assertEquals(up, new Controller(spec).hop(3, true, true, false));
    }

    @Test void reactsOnceWithPriorityAndReturnsToLocomotion() {
        var c = new Controller(spec);
        assertEquals("run", c.playback(1, false, false, true, true).clip().trigger());
        assertEquals("airborne", c.playback(2, false, true, true, true).clip().trigger());
        assertNull(c.playback(3, true, true, true, true).clip());
        c.react("attack", 30);
        assertEquals(1, c.playback(31, false, false, true, false).ticks());
        assertEquals("attack", c.playback(32, false, false, true, false).clip().trigger());
        c.react("hurt", 33);
        c.react("attack", 34);
        assertEquals("hurt", c.playback(40, false, false, true, false).clip().trigger());
        assertEquals("walk", c.playback(41, false, false, true, false).clip().trigger());
    }

    @Test void phasesRecoverOnHealingAndDoNotChangeBehavior() {
        var e = spec.engine();
        assertFalse(e.follows());
        assertFalse(e.wanders());
        assertFalse(e.fallDamage());
        assertNull(e.phase(.6));
        assertEquals(7, e.phase(.3).damage());
        assertEquals(10, e.phase(.29).damage());
        assertEquals(.35, e.phase(.59).speed());
        assertNull(e.phase(1));
        assertEquals(5, e.combat().damage());
    }

    @Test void overlayRetainsGaitAndRootTransformsMoveTheWholeRig() {
        var rig = new CreatureRig(spec);
        var walk = StudioPose.transforms(spec, rig, spec.clip("walk"), 5, 1, false, .5f);
        var preset = StudioPose.transforms(spec, rig, null, 5, 1, false, .5f);
        assertEquals(preset.get("leg"), walk.get("leg"));
        assertNotEquals(walk.get("body"), walk.get("leg"));
        var step = spec.clip("airborne").track("leg");
        assertEquals(0, step.radians(.49f, 0));
        assertEquals(Math.toRadians(50), step.radians(.5f, 0), .00001);
        var run = spec.clip("run");
        assertEquals(Math.PI / 4, run.track("body").radians(.125f, 2), .00001);
        var pose = StudioPose.transforms(spec, rig, run, 5, 1, false, 1);
        assertSame(pose.get("body"), pose.get("leg"));
        var center = pose.get("body").transformPosition(new Vector3f(0, 8f/64, 0));
        assertEquals(1f/16, center.x, .00001);
        assertEquals(12f/16, center.y, .00001);
        assertEquals(2f/16, center.z, .00001);
        assertEquals(6, pose.get("body").getScale(new Vector3f()).x, .00001);
    }

    @Test void rejectsMalformedProfilesBeforeRegistration(@TempDir Path dir) throws Exception {
        String json = Files.readString(FIXTURE);
        for (String bad : new String[]{json.replace("2.5", "5"), json.replace("0.6", "0.2"),
                json.replace("0.25", "0"), json.replace("1.5", "0"), json.replace("step", "invalid"),
                json.replace("\"part\":\"body\"", "\"part\":\"leg\""),
                json.replace("\"overlay\":true", "\"hopHeight\":32")}) {
            assertNotEquals(json, bad);
            var file = Files.writeString(dir.resolve("bad.json"), bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
    }
}
