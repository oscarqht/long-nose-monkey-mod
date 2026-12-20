package com.longnosemonkey.paper;

import com.longnosemonkey.CreatureEngine.Behavior;
import com.longnosemonkey.CreatureFamily;
import com.longnosemonkey.CreatureFamily.Parent;
import com.longnosemonkey.CreaturePack;
import com.longnosemonkey.TreeSequence;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WildlifeTest implements CreatureFamily.Host, TreeSequence.Host {
    private final Body adult = new Body(.8, 1), baby = new Body(.4, .5);
    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    private final Map<UUID, Parent> adults = new HashMap<>();
    private final CreatureFamily family = new CreatureFamily();
    private final TreeSequence trees = new TreeSequence();
    private Point here = new Point(-4, 0, .5), route, released;
    private UUID mounted;
    private boolean leaves = true, floor = true, trunk = true, roof, protectedFall;
    private int reads;
    public Cell cell(int x, int y, int z) {
        reads++;
        if (y < 0) return floor ? Cell.FLOOR : Cell.BLOCKED;
        if (x == 0 && z == 0 && y <= 5) return trunk ? Cell.LOG : Cell.FLOOR;
        if (leaves && x == 1 && z == 0 && y == 5) return Cell.LEAVES;
        if (roof && y == 2) return Cell.BLOCKED;
        return Cell.AIR;
    }
    public void approach(Point target) { route = target; }
    public void grip(double x, double y, double z, float yaw) {
        here = new Point(here.x() + x, Math.max(0, here.y() + y), here.z() + z);
    }
    public Parent parent(UUID id) { return adults.get(id); }
    public boolean mount(UUID id) { mounted = id; return true; }
    public boolean release(Point target) { released = target; mounted = null; return true; }
    public void protectFall() { protectedFall = true; }
    private void tick(boolean interrupt) {
        trees.tick(this, Behavior.MONKEY, here, adult.withRider(baby), here.y() <= 0, true, interrupt, false);
    }
    @Test void seeksOnlyLeafyTrunksWithAFullPassengerCorridor() {
        assertNotNull(nearestTree(here, adult, 5));
        assertNull(nearestTree(here, adult, 4));
        leaves = false;
        assertNull(nearestTree(here, adult, 10));
        leaves = true; trunk = false;
        assertNull(nearestTree(here, adult, 10));
        trunk = true; roof = true;
        assertNull(nearestTree(here, adult.withRider(baby), 10));
        roof = false; floor = false;
        assertNull(nearestTree(here, adult, 10));
    }
    @Test void idleRequiresQuietAndDangerRequiresAThreat() {
        var idle = new Behavior(true, true, "idle", null, null, false);
        var danger = new Behavior(true, true, "danger", null, null, false);
        for (int i = 0; i < 110; i++) {
            trees.tick(this, idle, here, adult, true, true, false, false);
            trees.tick(this, danger, here, adult, true, false, false, false);
        }
        assertNull(route);
        for (int i = 0; i < 99; i++) trees.tick(this, idle, here, adult, true, false, false, false);
        assertNull(route);
        trees.tick(this, idle, here, adult, true, false, false, false);
        assertNotNull(route);
        trees.tick(this, idle, here, adult, true, true, false, false);
        assertEquals(TreeSequence.Step.FREE, trees.step());
    }
    @Test void alignsFromNativePathToleranceThenRestsDescendsAndCoolsDown() {
        tick(false);
        assertNotNull(route);
        here = new Point(route.x() - 1.35, 0, .5);
        for (int i = 0; i < 50; i++) tick(false);
        assertTrue(trees.resting());
        assertEquals(5, here.y(), .01);
        for (int i = 0; i < 200; i++) tick(false);
        assertEquals(0, here.y(), .02);
        assertFalse(trees.gripping());
        int before = reads;
        for (int i = 0; i < 25; i++) tick(false);
        assertEquals(before, reads);
    }
    @Test void losingTheCanopyEndsRestWithoutDroppingTheRider() {
        tick(false);
        here = route;
        for (int i = 0; i < 35; i++) tick(false);
        assertTrue(trees.resting());
        leaves = false;
        tick(false);
        assertEquals(TreeSequence.Step.DESCEND, trees.step());
        assertTrue(here.y() > 4.8 && here.y() < 5);
    }
    @Test void lostTrunkOrOwnerInterruptInitiatesDescent() {
        for (boolean owner : List.of(false, true)) {
            var seq = new TreeSequence();
            trunk = true;
            here = new Point(-.42, 0, .5);
            for (int i = 0; i < 10; i++) seq.tick(this, Behavior.MONKEY, here, adult, i == 0, true, false, false);
            assertTrue(seq.gripping());
            trunk = owner;
            seq.tick(this, Behavior.MONKEY, here, adult, false, false, owner, false);
            assertEquals(TreeSequence.Step.DESCEND, seq.step());
        }
    }
    private boolean child(int age) { return family.tick(this, true, age, here, baby, mounted, false, false); }
    @Test void remembersBothParentsAndCannotAdoptOrTakeAnOccupiedSeat() {
        adults.put(a, new Parent(a, here, adult, false, true));
        adults.put(b, new Parent(b, here.up(0), adult, true, true));
        assertFalse(child(-24000));
        family.born(a, b);
        var saved = family.save();
        family.load("bad,record");
        assertFalse(family.recognizes(a));
        family.load(saved);
        assertTrue(family.recognizes(a) && family.recognizes(b));
        assertTrue(child(-24000));
        assertEquals(b, mounted);
        mounted = UUID.randomUUID();
        assertFalse(child(0));
        assertNull(released);
    }
    @Test void waitsForSafeGroundThroughGrowthAndProtectsUnexpectedEjection() {
        family.born(a, b);
        mounted = a;
        adults.put(a, new Parent(a, here.up(6), adult, false, false));
        assertTrue(child(-12000));
        assertEquals(a, mounted);
        adults.put(a, new Parent(a, here, adult, false, true));
        floor = false;
        child(0);
        assertNull(released);
        floor = true;
        child(0);
        assertNotNull(released);
        assertTrue(supported(released, adult));
        assertNull(mounted);
        mounted = b;
        child(-20000);
        assertTrue(protectedFall);
        protectedFall = false;
        mounted = null;
        child(-20000);
        assertTrue(protectedFall);
    }
    @Test void strictBehaviorSettingsAndLegacyCompatibility(@TempDir Path dir) throws Exception {
        var source = Files.readString(Path.of("../shared/test/hopper.json"));
        var path = dir.resolve("tree.json");
        String base = source.substring(0, source.indexOf("\"engine\""));
        String json = base.replace("\"breed\":\"none\"", "\"breed\":\"apple\"")
            + "\"engine\":{\"behavior\":{\"treeSeeking\":\"both\",\"carryOffspring\":true}}}]}";
        Files.writeString(path, json);
        var engine = CreaturePack.load(path).getFirst().engine();
        assertEquals(16, engine.behavior().maxClimbHeight());
        assertTrue(engine.behavior().carries());
        for (String bad : List.of(json.replace("both", "all"), json.replace("true", "\"true\""),
            json.replace("true", "true,\"maxClimbHeight\":25"), json.replace("true", "true,\"canopyTicks\":2"),
            json.replace("true", "true,\"script\":true"), json.replace("apple", "none"))) {
            Files.writeString(path, bad);
            assertThrows(IllegalArgumentException.class, () -> CreaturePack.load(path));
        }
        Files.writeString(path, source);
        assertFalse(CreaturePack.load(path).getFirst().engine().trees());
    }
}
