package com.longnosemonkey.paper;

import com.longnosemonkey.*;
import com.longnosemonkey.CreatureCombat.*;
import com.longnosemonkey.CreaturePack.Spec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StudioCombatTest {
    private static final Path FIXTURE = Path.of("../shared/test/frostbun.json");
    private final Spec spec = CreaturePack.load(FIXTURE).getFirst();
    private final CreatureBrain<String> brain = new CreatureBrain<>(spec);

    private String decide(int tick, double hp, String attacker, boolean approaching) {
        var player = new CreatureBrain.Contact<>("Alex", "player", 7, "carrot", approaching, 7);
        return brain.decide(tick, hp, false, null, 0, attacker, null, List.of(player)).action();
    }

    @Test void priorityInterruptsHeldRulesAndCooldownSurvivesInterruption() {
        assertEquals("approach", decide(1, 1, null, false));
        assertEquals("flee", decide(2, 1, null, true));
        assertEquals("flee", decide(4, 1, null, false));
        assertEquals("attack", decide(5, .3, "Alex", true));
        assertEquals("flee", decide(6, .29, "Alex", true));
        assertEquals("approach", decide(16, 1, null, true));
        assertEquals("flee", decide(26, 1, null, true));
    }

    @Test void personalityChangesActualDecisions() {
        assertEquals("play", brain.decide(5, 1, false, null, 0, null, null, List.of()).action());
        assertEquals("idle", brain.decide(55, 1, false, null, 0, null, null, List.of()).action());
        var guard = brain.decide(56, 1, true, "owner", 2, null, "enemy", List.of());
        assertEquals(new CreatureBrain.Decision<>("defend", "enemy"), guard);
    }

    private static final class Range extends CreatureDriver<String> {
        int world, draws;
        double distance = 8, lastDamage, targetZ;
        Vector3d lastDraw;
        CreatureEngine.Controller runtime() { return controller; }
        boolean wall, ally, gone;
        final List<String> hits = new ArrayList<>();
        Range(Spec spec) { super("self", spec, new CreatureEngine.Controller(spec)); }
        protected Object worldId() { return world; }
        protected Vector3d position(String t) { return new Vector3d(t.equals(self) ? 0 : distance, 0, 0); }
        protected boolean valid(String t) { return !gone; }
        protected boolean enemy(String t) { return !ally && (t.equals("dummy") || t.equals("second")); }
        protected boolean visible(String t) { return !wall; }
        protected String kind(String t) { return "other"; }
        protected String heldItem(String t) { return ""; }
        protected Collection<String> nearby(Vector3d point, double radius) { return List.of(self, "owner", "dummy", "second"); }
        protected void go(Vector3d to, double speed) { }
        protected void stop() { }
        protected void target(String t) { }
        protected boolean damage(String target, Attack a) { lastDamage = a.damage(); hits.add(a.id() + ":" + target); return true; }
        protected boolean clear(Vector3d from, Vector3d to) { return !wall; }
        public Vector3d aim(String t) { return valid(t) && enemy(t) ? position(t).add(0, 0, targetZ) : null; }
        public Vector3d launch(Projectile p) { return new Vector3d(); }
        public Contact<String> trace(Vector3d from, Vector3d to) {
            if (wall) return new Contact<>(from, null);
            return from.x < distance && to.x >= distance ? new Contact<>(to, "dummy") : null;
        }
        public void draw(Projectile p, Vector3d at, boolean impact) { draws++; lastDraw = new Vector3d(at); }
        void tick(int t, double hp) { step(t, hp, false, true, "owner", "dummy", null); }
    }

    @Test void legacyMeleeRestoresDamageOnHealing() {
        var hopper = CreaturePack.load(FIXTURE.resolveSibling("hopper.json")).getFirst();
        assertFalse(hopper.engine().directed());
        var r = new Range(hopper);
        r.distance = 1;
        r.tick(1, .2);
        assertEquals(10, r.lastDamage);
        r.tick(20, 1);
        assertEquals(1, r.hits.size());
        r.tick(21, 1);
        assertEquals(5, r.lastDamage);
        assertEquals(List.of("basic:dummy", "basic:dummy"), r.hits);
    }

    @Test void recoveryFiresOnceEvenWhenNextAttackStartsAtBoundary(@TempDir Path dir) throws Exception {
        var text = Files.readString(FIXTURE).replace("\"engine\":{", """
            "engine":{"events":[{"on":"recovery","actions":[{"type":"sound","value":"pop"}]}],
            """);
        var r = new Range(CreaturePack.load(Files.writeString(dir.resolve("events.json"), text)).getFirst());
        r.distance = 1;
        var effects = new ArrayList<String>();
        for (int t = 1; t <= 11; t++) {
            int tick = t;
            r.tick(t, .4);
            r.runtime().events.observe(t, new CreatureEvents.Sample(true, false, false, .4, true, false, false, false, 0, 0));
            r.runtime().events.drain(t, a -> effects.add(tick + ":" + a.value()));
        }
        assertEquals(List.of("4:pop", "11:pop"), effects);
        assertEquals(2, r.runtime().state(11, false, false, 0, .4).sequence());
    }

    @Test void launchOriginTracksParentPoseScaleAndYaw() {
        var rest = new CreatureEngine.Playback(null, 0);
        var run = new CreatureEngine.Playback(spec.clip("run"), 5);
        var base = CreaturePose.origin(spec, "body", rest, 0, 1, 0);
        assertEquals(.5, base.y, 1e-6);
        var moved = CreaturePose.origin(spec, "tail", run, 5, 1, 0);
        assertTrue(moved.distance(CreaturePose.origin(spec, "tail", rest, 5, 1, 0)) > .1);
        var small = CreaturePose.origin(spec, "tail", run, 5, .5f, 90);
        assertEquals(0, small.distance(moved.mul(.5).rotateY(-Math.PI / 2)), 1e-6);
    }

    @Test void ballisticArcAndHomingRedirection(@TempDir Path dir) throws Exception {
        for (String path : List.of("straight", "ballistic", "homing")) {
            var text = Files.readString(FIXTURE).replace("straight", path);
            var r = new Range(CreaturePack.load(Files.writeString(dir.resolve(path + ".json"), text)).getFirst());
            for (int t = 1; t <= 4; t++) r.tick(t, 1);
            assertEquals(path.equals("ballistic"), r.lastDraw.y > 0);
            r.targetZ = 4;
            r.tick(5, 1);
            assertEquals(path.equals("homing"), r.lastDraw.z > 0);
        }
    }

    @Test void selectionWindupRecoveryPhaseAndPerMoveCooldown() {
        var r = new Range(spec);
        r.distance = 1;
        r.tick(1, .4);
        assertTrue(r.hits.isEmpty());
        r.tick(2, .4);
        assertEquals(List.of("burst:dummy", "burst:second"), r.hits);
        for (int i = 3; i < 7; i++) r.tick(i, .4);
        assertEquals(2, r.hits.size());
        r.tick(7, .4);
        assertEquals("kick:dummy", r.hits.getLast());
        for (int i = 8; i < 24; i++) r.tick(i, .4);
        assertEquals(3, r.hits.size());
        var healed = new Range(spec);
        healed.distance = 1;
        healed.tick(1, .4);
        healed.tick(2, 1);
        assertTrue(healed.hits.isEmpty());
    }

    @Test void targetLossSittingRetreatAndRangeCancelWindup() {
        for (String reason : List.of("gone", "sit", "range", "retreat")) {
            var r = new Range(spec);
            r.distance = 1;
            r.tick(1, 1);
            r.gone = reason.equals("gone");
            if (reason.equals("range")) r.distance = 10;
            for (int t = 2; t <= 5; t++) r.step(t, reason.equals("retreat") ? .2 : 1,
                reason.equals("sit"), true, "owner", "dummy", null);
            assertTrue(r.hits.isEmpty(), reason);
        }
    }

    @Test void flightRequiresContactAndRechecksFriendlyFireAndWorld() {
        for (String mode : List.of("hit", "wall", "ally", "world", "expire")) {
            var r = new Range(spec);
            for (int t = 1; t <= 9; t++) r.tick(t, 1);
            assertEquals(6, r.draws);
            assertTrue(r.hits.isEmpty());
            switch (mode) {
                case "wall" -> r.wall = true;
                case "ally" -> r.ally = true;
                case "world" -> r.world++;
                case "expire" -> r.distance = 40;
            }
            // Stop before the next shot becomes ready at tick 31; expiration moves the target out of range.
            int end = mode.equals("expire") ? 35 : 30;
            for (int t = 10; t <= end; t++) r.tick(t, 1);
            assertEquals(mode.equals("hit") ? List.of("frostball:dummy") : List.of(), r.hits, mode);
            if (mode.equals("expire")) assertEquals(30, r.draws);
            if (mode.equals("world")) assertEquals(6, r.draws);
        }
    }

    @Test void strictFieldsReferencesAndPassiveGuard(@TempDir Path dir) throws Exception {
        var text = Files.readString(FIXTURE);
        var path = dir.resolve("test.json");
        for (String bad : List.of(text.replace("\"windup\":3", "\"windup\":\"3\""),
            text.replace("\"phase\":1", "\"phase\":3"), text.replace("\"id\":\"burst\"", "\"id\":\"kick\""),
            text.replace("\"origin\":\"body\"", "\"origin\":\"missing\""), text.replace("\"player_holds\"", "\"always\""),
            text.replace("\"curiosity\"", "\"unknown\""), text.replace("\"projectile\":\"ice\"", "\"projectile\":\"missing\""))) {
            Files.writeString(path, bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(path));
        }
        Files.writeString(path, text.replace("Neutral", "Passive"));
        var passive = new Range(CreaturePack.load(path).getFirst());
        for (int t = 0; t <= 40; t++) passive.tick(t, 1);
        assertTrue(passive.hits.isEmpty());
        assertEquals(0, passive.draws);
    }
}
