package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Controller;
import com.longnosemonkey.CreatureEvents.Sample;
import com.longnosemonkey.MovementController;
import com.longnosemonkey.MovementController.Velocity;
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

    private static final Path ONLY = FIXTURE.resolveSibling("hop-only.json");
    private static final MovementController.Path ROUTE = new MovementController.Path(1, 0, 10, false);
    private static final Velocity REST = new Velocity(0, 0, 0);

    @Test void physicalHopsRespectNavigationGroundAndCooldown() {
        var motion = new Controller(spec).motion;
        var walking = new Velocity(.12, 0, -.04);
        assertNull(motion.step(0, true, false, null, walking));
        assertNull(motion.step(1, false, false, ROUTE, walking));
        assertNull(motion.step(2, true, true, ROUTE, walking));
        var up = motion.step(3, true, false, ROUTE, walking);
        assertEquals(walking.x(), up.x());
        assertEquals(walking.z(), up.z());
        double y = 0;
        for (double v = up.y(); v > 0; v = (v - .08) * .98) y += v;
        assertEquals(2.5, y, .00001);
        assertNull(motion.step(18, true, false, ROUTE, walking));
        assertNull(motion.step(19, false, false, ROUTE, walking));
        assertEquals(up, motion.step(20, true, false, ROUTE, walking));
        assertEquals(up, new Controller(spec).motion.step(3, true, false, ROUTE, walking));
    }

    @Test void exclusiveHopsPrepareLandBrakeAndRecover() {
        var c = new Controller(CreaturePack.load(ONLY).getFirst());
        var route = MovementController.route(0, 4, i -> new MovementController.Point(i - 1, 0), false);
        assertEquals(1, route.x()); // walking cursor is behind the previous landing
        assertNull(c.motion.step(0, true, false, new MovementController.Path(1, 0, 5, true), REST));
        assertNull(c.playback(0, false, false, true, true).clip());
        for (int t = 1; t < 5; t++) assertNull(c.motion.step(t, true, false, route, REST));
        assertEquals("prepare", c.playback(4, false, false, true, true).clip().trigger());
        var launch = c.motion.step(5, true, false, route, REST);
        assertTrue(launch.y() > .6 && launch.x() > .3 && launch.z() == 0);
        c.events.fire("takeoff", 6);
        assertEquals("airborne", c.playback(6, false, true, true, false).clip().trigger());
        assertNull(c.motion.step(6, false, false, null, launch));
        assertEquals(REST, c.motion.step(23, true, false, route, new Velocity(.04, 0, .01)));
        for (int t = 24; t < 33; t++) assertNull(c.motion.step(t, true, false, route, REST));
        assertEquals(launch, c.motion.step(33, true, false, route, REST));
    }

    @Test void edgesAndNamedSequencesAreBoundedAndPerEntity() {
        var c = new Controller(CreaturePack.load(ONLY).getFirst());
        var effects = new java.util.ArrayList<String>();
        var air = new Sample(false, false, false, 1, false, false, false, false, 0, .3);
        var ground = new Sample(true, false, false, .2, false, false, false, false, 0, 0);
        c.events.observe(0, air);
        for (int t = 1; t <= 12; t++) {
            c.events.observe(t, ground);
            if (t == 2) c.events.fire("landing", t); // cooldown
            c.events.drain(t, a -> effects.add(a.value()));
            assertEquals(t < 11, c.events.paused(t));
            assertEquals(t < 3 ? java.util.List.of("snow") : java.util.List.of("snow", "chime"), effects);
        }
        assertFalse(new Controller(spec).events.paused(1));
        c.events.fire("landing", 14);
        c.events.drain(14, a -> effects.add(a.value()));
        c.events.fire("death", 15);
        c.events.drain(16, a -> effects.add(a.value()));
        assertEquals(java.util.List.of("snow", "chime", "snow"), effects);
    }

    @Test void snapshotPreservesClipOrderRestartAndElapsedTime() {
        var only = CreaturePack.load(ONLY).getFirst();
        var c = new Controller(only);
        c.events.fire("attack", 1);
        c.events.fire("attack", 4);
        var state = c.state(6, false, true, 1, .2);
        assertEquals(6, state.action());
        assertEquals(2, state.sequence());
        assertEquals(2, state.elapsed());
        assertEquals(4, state.movement());
        assertEquals(2, state.phase());
        var late = new Controller(only);
        late.sync(state.action(), state.elapsed(), 100);
        assertEquals(c.playback(6, false, true, true, true), late.playback(100, false, true, true, true));
        c.events.fire("hurt", 7);
        c.events.fire("custom_bounce", 8);
        assertEquals(7, c.state(8, false, false, 1, 1).action());
        assertEquals(0, c.state(15, false, false, 1, 1).action());
    }

    @Test void requestedHopsWaitForPreparationPauseAndRecovery(@TempDir Path dir) throws Exception {
        String json = Files.readString(ONLY).replace("\"events\":[", """
            "events":[{"on":"fed","actions":[{"type":"hop"}]},
                      {"on":"prepare","actions":[{"type":"pause","ticks":6}]},
            """);
        var c = new Controller(CreaturePack.load(Files.writeString(dir.resolve("request.json"), json)).getFirst());
        c.events.fire("fed", 1);
        c.events.drain(1, a -> fail());
        assertNull(c.motion.step(1, true, false, null, REST));
        assertTrue(c.motion.beganPreparation(1));
        c.events.drain(1, a -> fail());
        for (int t = 2; t < 7; t++) assertNull(c.motion.step(t, true, false, null, REST));
        var launch = c.motion.step(7, true, false, null, REST);
        assertTrue(launch.y() > .6 && launch.x() == 0);
        c.events.fire("fed", 8);
        c.events.drain(8, a -> fail());
        assertNull(c.motion.step(8, false, false, null, launch));
        assertEquals(REST, c.motion.step(25, true, false, null, REST));
        for (int t = 26; t < 31; t++) assertNull(c.motion.step(t, true, false, null, REST));
        assertNull(c.motion.step(31, true, false, null, REST));
        assertTrue(c.motion.beganPreparation(31));
        assertNull(c.motion.step(32, true, true, null, REST));
        assertFalse(c.events.hopRequested());
    }

    @Test void invalidActionsNeverReachTheRuntime(@TempDir Path dir) throws Exception {
        String json = Files.readString(ONLY);
        for (String bad : new String[]{json.replace("\"distance\":2", "\"distance\":8"),
                json.replace("\"delay\":2", "\"delay\":201"), json.replace("chime", "arbitrary"),
                json.replace("\"value\":\"custom_bounce\"", "\"value\":\"custom_missing\""),
                json.replace("\"landing\"", "\"custom_loop\""), json.replace("\"landing\"", "\"low_health\""),
                json.replace("\"sound\"", "\"animation\""), json.replace("\"ticks\":10", "\"ticks\":0"),
                json.replace("\"delay\":2", "\"command\":2"), json.replace("\"delay\":2", "\"delay\":\"2\"")}) {
            assertNotEquals(json, bad);
            var file = Files.writeString(dir.resolve("bad.json"), bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(file));
        }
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
