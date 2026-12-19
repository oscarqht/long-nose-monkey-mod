package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Controller;
import com.longnosemonkey.CreaturePack;
import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.SpatialMotion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SpatialMotionTest {
    private static final Path PACK = Path.of("../shared/test/spatial.json");
    private final List<CreaturePack.Spec> specs = CreaturePack.load(PACK);
    private final Vector3d feet = new Vector3d();
    private double ceiling = 20, wall = 20, shore = -20, surface = -20;
    private final SpatialMotion.Terrain terrain = new SpatialMotion.Terrain() {
        public boolean clear(double x, double y, double z) {
            return feet.x + x <= wall && feet.y + y >= 0 && feet.y + y <= ceiling;
        }
        public boolean water(double x, double y, double z) {
            return feet.x + x <= shore && feet.y + y < surface;
        }
    };
    private SpatialMotion motion(int index) { return new Controller(specs.get(index)).spatial; }
    private Vector3d step(SpatialMotion motion) { return motion.steer(feet, .2, false, false, terrain); }

    @Test void cruiseUsesTerrainAndWaterNotPreviousDestination() {
        var m = motion(0);
        for (int i = 0; i < 30; i++) feet.add(step(m));
        assertEquals(3, feet.y, .001);
        assertTrue(m.suspended());
        assertEquals(0, step(m).length(), .001);
        shore = 5; surface = 2;
        for (int i = 0; i < 20; i++) feet.add(step(m));
        assertEquals(5, feet.y, .001);
        surface = -20;
        assertTrue(step(m).y < 0);
        feet.y = ceiling = 1; wall = 0;
        m.route(new Vector3d(6, 0, 0), 1);
        var slide = step(m);
        assertEquals(0, slide.x, .001);
        assertEquals(0, slide.y, .001);
        assertNotEquals(0, Math.abs(slide.z), .001);
        assertEquals(0, m.steer(feet, .2, false, true, terrain).length());
        m.interrupt();
        for (int i = 0; i < 3; i++) assertNull(step(m));
        assertNotNull(step(m));
        assertNull(m.steer(feet, .2, true, false, terrain));
        assertFalse(m.suspended());
    }

    @Test void combatHoverTakesOffApproachesAndHandsBackToWalking() {
        var m = motion(1);
        assertTrue(m.nativePath());
        assertNull(step(m));
        assertTrue(m.environment(false, true));
        assertEquals(.12, step(m).y, .001);
        feet.y = 3;
        m.route(new Vector3d(1, 0, 0), 1);
        assertTrue(step(m).y < 0);
        assertTrue(m.environment(false, false));
        assertNull(step(m));
        assertFalse(m.suspended());
        m.environment(false, true);
        assertEquals(0, step(m).x, .001); // stale target discarded
    }

    @Test void swimmerStaysInWaterAmphibianCanLeave() {
        shore = 0; surface = 3; feet.y = 1;
        for (int i : new int[]{2, 3}) {
            var m = motion(i);
            assertNull(step(m));
            assertEquals(i == 3, m.environment(true, false));
            m.route(new Vector3d(-4, .5, 0), 1);
            assertTrue(step(m).y < 0);
            assertEquals(6, m.pose());
            m.route(new Vector3d(4, 1, 0), 1);
            assertEquals(i == 3, step(m).x > 0);
            m.environment(false, false);
            assertNull(step(m));
            assertFalse(m.suspended());
            assertEquals(i == 3, m.nativePath());
        }
    }

    @Test void fittedBodySweepsBothAxesWithoutBlockingOrdinaryStepsOrEscape() {
        var body = new BoundingBox(0, 0, 0, 1, 1, 1);
        var step = new BoundingBox(1, 0, 0, 3, .5, 1);
        assertFalse(StudioController.blocked(body, 1, .5, 0, step::overlaps));
        assertFalse(StudioController.blocked(body.clone().shift(1, .5, 0), -1, -.5, 0, step::overlaps));
        assertTrue(StudioController.blocked(body, 4, 0, 0, step::overlaps));
        var roof = new BoundingBox(0, 1.25, 0, 1, 1.5, 1);
        assertTrue(StudioController.blocked(body, 1, .5, 0, roof::overlaps));
        assertTrue(StudioController.blocked(body, 0, 3, 0, roof::overlaps));
        assertTrue(StudioController.blocked(body.clone().shift(0, 3, 0), 0, -3, 0, roof::overlaps));
        assertFalse(StudioController.blocked(body.clone().shift(1, 0, 0), -1, 0, 0, step::overlaps));
        assertEquals(new BoundingBox(0, 0, 0, 1, 1, 1), body);
    }

    @Test void climberRequiresWallAndHeadroomAndCrossesLip() {
        var m = motion(4);
        m.route(new Vector3d(4, 1, 0), 1);
        assertNull(step(m));
        wall = ceiling = 0;
        assertNull(step(m));
        ceiling = 4;
        assertTrue(step(m).y > 0);
        assertEquals(7, m.pose());
        wall = 5;
        assertTrue(step(m).x > 0);
        assertNull(step(m));
    }

    @Test void spatialLoopsAndFallbacksSurviveOneShotsAndPoseSync() {
        for (int i = 0; i < specs.size(); i++) {
            var spec = specs.get(i);
            var c = new Controller(spec);
            int pose = new int[]{5,5,6,6,7}[i];
            c.spatial.sync(pose);
            assertEquals(pose, c.state(1, false, true, 1, 1).movement());
            assertEquals(3, c.state(1, true, true, 1, 1).movement());
            String loop = List.of("fly", "airborne", "swim", "walk", "climb").get(i);
            assertEquals(loop, c.playback(1, false, true, false, false).clip().trigger());
            c.react("hurt", 2);
            var hit = c.playback(3, false, true, true, true);
            assertEquals("hurt", hit.clip().trigger());
            assertEquals(pose, hit.pose());
            assertEquals(loop, c.playback(22, false, true, true, true).clip().trigger());
        }
        var spec = specs.getFirst();
        var rig = new CreatureRig(spec);
        var c = new Controller(spec);
        c.spatial.sync(5);
        var flying = StudioPose.transforms(spec, rig, 5, 1, false, 1, c.playback(5,false,true,true,true));
        assertNotEquals(flying.get("body"), flying.get("left"));
        assertEquals(0, SpatialMotion.gaitSpeed(5, 1));
    }

    @Test void profilesAndCollisionAreStrictAndLegacySafe(@TempDir Path dir) throws Exception {
        var flyer = specs.getFirst();
        assertTrue(flyer.engine().fitCollision());
        assertEquals(flyer.worldHeight() / .85, flyer.proxyScale(), .001);
        assertTrue(flyer.proxyScale() * .6 <= flyer.worldWidth());
        assertFalse(CreaturePack.load(PACK.resolveSibling("hopper.json")).getFirst().engine().fitCollision());
        var path = dir.resolve("invalid.json");
        String json = Files.readString(PACK);
        for (String invalid : List.of(json.replace("\"fly\"}", "\"fly\",\"distance\":1}"),
                json.replace("\"swim\"}", "\"swim\",\"altitude\":1}"),
                json.replace("\"altitude\":1.5", "\"altitude\":12.5"),
                json.replace("\"combatOnly\":true", "\"combatOnly\":\"true\""),
                json.replace("\"stepHeight\":0.75", "\"stepHeight\":2.1"),
                json.replace("\"fitCollision\":true", "\"fitCollision\":1"))) {
            assertNotEquals(json, invalid);
            Files.writeString(path, invalid);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(path));
        }
    }
}
