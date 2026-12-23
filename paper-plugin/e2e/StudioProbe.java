package probe;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Test-only plugin, never packaged with the loader. Run via studio-check.py in a fresh world. */
public final class StudioProbe extends JavaPlugin implements Listener {
    private World world;
    private Wolf wolf;
    private Cow dummy;
    private Location last;
    private Interaction trackedHit;
    private Player viewer;
    private int tick, landings, rest;
    private double apex, drift;
    private boolean done, tucked;

    private void checkHip(java.util.Collection<ItemDisplay> displays) {
        Matrix4f body = null, leg = null;
        for (var display : displays) {
            var t = display.getTransformation();
            var matrix = new Matrix4f().translation(t.getTranslation()).rotate(t.getLeftRotation())
                    .scale(t.getScale()).rotate(t.getRightRotation())
                    .rotateY((float) Math.PI); // Java client item rotation
            switch (display.getItemStack().getItemMeta().getItemModel().getKey()) {
                case "hopper/body" -> body = matrix;
                case "hopper/leg" -> leg = matrix;
            }
        }
        check(body != null && leg != null, "fixture joint models");
        // Fixture's shared hip in absolute, quarter-scale item coordinates.
        var hip = new Vector3f(2, 4.125f, 0).div(64);
        check(body.transformPosition(new Vector3f(hip)).distance(leg.transformPosition(hip)) < .001, "hip detached");
        if (!wolf.isOnGround() && Math.abs(leg.m12() - body.m12()) > 1) tucked = true;
    }

    @Override public void onEnable() {
        if (!Boolean.getBoolean("studio.sandbox")) return;
        world = Bukkit.getWorlds().getFirst();
        world.setChunkForceLoaded(0, 0, true);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 10; z++)
            world.getBlockAt(x, 99, z).setType(Material.STONE);
        world.setSpawnLocation(6, 100, 7);
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("PROBE_READY");
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        if (viewer == null) viewer = e.getPlayer();
        e.getPlayer().teleport(new Location(world, 6, 100, 7));
    }
    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what + " at tick " + tick);
    }
    @EventHandler(priority = EventPriority.MONITOR) public void end(ServerTickEndEvent event) {
        if (done || tick == 0 && Bukkit.getOnlinePlayers().size() < Integer.getInteger("studio.viewers", 0)) return;
        try { step(); }
        catch (Throwable e) { done = true; getLogger().severe("PROBE_FAIL " + e); }
    }
    private final Family studio = new Family(true, 6, -1), original = new Family(false, 9, 1);
    private final class Family {
        private final boolean custom;
        private final int x, side;
        private Wolf adult, mate, baby;
        private int rested;
        private boolean mounted, released;
        private double health;
        Family(boolean custom, int x, int side) { this.custom = custom; this.x = x; this.side = side; }
        private Wolf spawn(double offset, boolean child) {
            var at = new Location(world, x + .5 + side * offset, 100, 4.5);
            if (!custom) {
                // Use the real spawn path: it registers the monkey before Geyser sees the wolf.
                check(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "monkey spawn wild 1 " + at.getX() + " 100 4.5"), "spawn command");
                return world.getEntitiesByClass(Wolf.class).stream().filter(w -> w.getLocation().distanceSquared(at) < .01
                    && w.getPersistentDataContainer().has(NamespacedKey.fromString("longnosemonkey:monkey"), PersistentDataType.BYTE))
                    .findFirst().orElseThrow();
            }
            return world.spawn(at, Wolf.class, w -> {
                var data = w.getPersistentDataContainer();
                data.set(NamespacedKey.fromString("longnosemonkey:studio"), PersistentDataType.STRING, "climber");
                if (child) {
                    w.setBaby();
                    data.set(NamespacedKey.fromString("longnosemonkey:parents"), PersistentDataType.STRING,
                        adult.getUniqueId() + "," + java.util.UUID.randomUUID());
                }
            });
        }
        boolean advance(int time) {
            if (released) return true;
            String name = custom ? "Studio" : "Monkey";
            if (time == 1) {
                for (int y = 100; y <= 105; y++) world.getBlockAt(x, y, 4).setType(Material.JUNGLE_LOG);
                world.getBlockAt(x, 105, 5).setType(Material.JUNGLE_LEAVES);
                adult = spawn(3, false);
                // Without a viewer Studio has no feeding interaction. Exercise saved ancestry instead.
                if (custom && viewer == null) baby = spawn(4, true);
                else mate = spawn(4, false);
            }
            if (time == 4 && mate != null) {
                for (Wolf parent : java.util.List.of(mate, adult)) {
                    if (custom) {
                        viewer.getInventory().setItemInMainHand(new ItemStack(Material.SWEET_BERRIES));
                        Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, parent));
                        viewer.getInventory().setItemInMainHand(null);
                    } else parent.setLoveModeTicks(600);
                }
            }
            if (baby == null) {
                check(time < 150, name + " breeding did not produce a child with both parent UUIDs");
                for (Wolf child : world.getEntitiesByClass(Wolf.class)) {
                    if (child.isAdult()) continue;
                    String ids = child.getPersistentDataContainer().getOrDefault(NamespacedKey.fromString("longnosemonkey:parents"), PersistentDataType.STRING, "");
                    if (ids.equals(adult.getUniqueId() + "," + mate.getUniqueId()) || ids.equals(mate.getUniqueId() + "," + adult.getUniqueId())) {
                        baby = child;
                        getLogger().info("METRICS " + name + " birth recorded both parents");
                        break;
                    }
                }
                if (baby == null) return false;
            }
            if (!mounted) {
                check(time < 180, name + " failed to mount");
                if (baby.getVehicle() == null) return false;
                if (mate != null && baby.getVehicle() == mate) adult = mate;
                check(baby.getVehicle() == adult, name + " mounted unrelated adult");
                mounted = true;
                health = baby.getHealth();
                adult.damage(1);
            }
            check(time < 330, name + " failed to climb or return: " + adult.getLocation() + " rest=" + rested);
            if (rested < 10 || !adult.isOnGround()) {
                check(baby.getVehicle() == adult && adult.getPassengers().size() == 1, name + " lost rider");
                if (adult.getY() > 104.98 && rested < 10) {
                    check(baby.getY() > adult.getY() && baby.getAge() > -24000, name + " riding and aging");
                    if (++rested == 1) baby.setAge(-11999);
                    if (custom && rested == 5) for (Wolf proxy : java.util.List.of(adult, baby)) {
                        var at = proxy.getLocation();
                        check(world.getEntitiesByClass(Interaction.class).stream().anyMatch(h -> h.getLocation().distance(at) < .01), "climbing hitbox");
                        check(world.getEntitiesByClass(ItemDisplay.class).stream().anyMatch(d -> d.getLocation().distance(at) < .01), "climbing rig");
                    }
                    if (rested == 10) adult.setSitting(true);
                }
            } else if (!baby.isInsideVehicle() && baby.isOnGround()) {
                check(baby.isValid() && baby.getHealth() == health && baby.getAge() > -11999, name + " safe dismount");
                getLogger().info("METRICS " + name + " carried its growing baby up five blocks and released on ground");
                released = true;
            }
            return released;
        }
    }
    private void step() {
        tick++;
        if (tick == 15) {
            wolf = world.spawn(new Location(world, 2.5, 100, 4.5), Wolf.class, w -> {
                w.getPersistentDataContainer().set(new NamespacedKey("longnosemonkey", "studio"), PersistentDataType.STRING, "hopper");
                w.getAttribute(Attribute.MAX_HEALTH).setBaseValue(40);
                w.setHealth(40);
            });
        }
        if (tick < 20) return;
        // Give the late client time to connect during the six-second pet reaction.
        int combat = tick - (viewer == null ? 0 : 90);
        if (combat > 180) {
            boolean first = studio.advance(combat - 180);
            boolean second = original.advance(combat - 180);
            if (first && second) {
                done = true;
                getLogger().info("PROBE_PASS");
            }
            return;
        }
        if (combat > 161) {
            if (combat == 162) {
                check(!trackedHit.isValid() && world.getEntitiesByClass(ItemDisplay.class).isEmpty(), "despawn cleanup");
                wolf = world.spawn(new Location(world, 2.5, 100, 4.5), Wolf.class, w -> {
                    w.getPersistentDataContainer().set(new NamespacedKey("longnosemonkey", "studio"), PersistentDataType.STRING, "frostbun");
                    w.getAttribute(Attribute.MAX_HEALTH).setBaseValue(40);
                    w.setHealth(40);
                });
                dummy = world.spawn(new Location(world, 10.5, 100, 4.5), Cow.class, c -> c.setAI(false));
            }
            if (combat == 164) {
                check(wolf.isSilent(), "engine owns proxy");
                wolf.damage(1, dummy);
            }
            if (combat == 170) check(dummy.getHealth() == 10, "no hitscan damage");
            if (combat < 180) return;
            check(dummy.getHealth() == 4 && dummy.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS),
                  "single frostball impact, hp=" + dummy.getHealth());
            getLogger().info("METRICS Frostbun impact HP=" + dummy.getHealth());
            dummy.remove();
            wolf.remove();
            return;
        }
        var pos = wolf.getLocation();
        var hits = world.getEntitiesByClass(Interaction.class);
        check(hits.size() == 1, "interaction count " + hits.size());
        var hit = trackedHit = hits.iterator().next();
        check(hit.getLocation().distance(pos) < .001 && hit.getInteractionWidth() == .8f && hit.getInteractionHeight() == 1.2f, "hitbox follows proxy");
        var displays = world.getEntitiesByClass(ItemDisplay.class);
        check(displays.size() == 3 && displays.stream().allMatch(d -> d.getLocation().distance(pos) < .001), "rig follows proxy");
        checkHip(displays);
        if (tick == 20) check(wolf.getPathfinder().moveTo(new Location(world, 13.5, 100, 4.5)), "native path");
        if (tick <= 110) {
            if (wolf.isOnGround() && wolf.getVelocity().getY() > 0) {
                check(Math.abs(pos.getX() - (2.5 + landings * 2)) < .02 && Math.abs(pos.getZ() - 4.5) < .02,
                    "two blocks forward per hop, no lateral drift");
            }
            apex = Math.max(apex, pos.getY() - 100);
            if (last != null && pos.getY() == 100) {
                if (last.getY() > 100) landings++;
                else { rest++; drift = Math.max(drift, last.distance(pos)); }
            }
            last = pos;
        }
        if (tick == 110) {
            getLogger().info("METRICS apex=" + apex + " landings=" + landings + " rest=" + rest + " drift=" + drift + " x=" + pos.getX());
            check(Math.abs(apex - 3) < .08 && landings >= 2 && pos.getX() > 5.5, "physical hops");
            check(tucked, "airborne leg rotation");
            check(drift < .001 && rest >= 12 && wolf.getHealth() == 40, "no walking or fall damage");
            wolf.getPathfinder().stopPathfinding();
        }
        if (tick == 130 && viewer != null) {
            var mode = viewer.getGameMode();
            viewer.setGameMode(GameMode.SURVIVAL);
            viewer.getInventory().setItemInMainHand(new ItemStack(Material.COCOA_BEANS));
            Bukkit.getPluginManager().callEvent(new PlayerInteractAtEntityEvent(viewer, hit, new Vector(0, .5, 0)));
            check(!wolf.isTamed() && viewer.getInventory().getItemInMainHand().getAmount() == 1, "cocoa beans do not tame");
            viewer.getInventory().setItemInMainHand(new ItemStack(Material.COOKIE, 2));
            Bukkit.getPluginManager().callEvent(new PlayerInteractAtEntityEvent(viewer, hit, new Vector(0, .5, 0)));
            check(wolf.isTamed() && viewer.equals(wolf.getOwner()), "cookie click tames via hitbox");
            check(viewer.getInventory().getItemInMainHand().getAmount() == 1, "taming consumes exactly one cookie");
            viewer.setGameMode(mode);
            viewer.getInventory().setItemInMainHand(new ItemStack(Material.WHEAT));
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(wolf.getLoveModeTicks() > 0, "feed via hitbox");
            viewer.getInventory().setItemInMainHand(null);
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(wolf.isSitting(), "sit via hitbox");
            Bukkit.getPluginManager().callEvent(new PlayerInteractAtEntityEvent(viewer, wolf, new Vector(0, .5, 0)));
            check(!wolf.isSitting(), "stand via proxy");
            viewer.setSneaking(true);
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(!wolf.isSitting(), "pet does not toggle sitting");
            viewer.setSneaking(false);
            getLogger().info("INTERACTION_PASS");
        }
        if (combat == 135) wolf.setHealth(9);
        if (combat == 137 || combat == 141) {
            check(wolf.getAttribute(Attribute.ATTACK_DAMAGE).getValue() == 10, "low health damage");
            var target = world.spawn(pos.clone().add(0, 0, 2), Cow.class, c -> c.setAI(false));
            wolf.attack(target);
            check(target.isDead() || target.getHealth() == 0, "actual melee hit");
            target.remove();
        }
        if (combat == 142 && viewer != null) viewer.hideEntity(this, wolf);
        if (combat == 145 && viewer != null) viewer.showEntity(this, wolf);
        if (combat == 147) wolf.damage(1);
        if (combat == 159) wolf.setHealth(40);
        if (combat == 161) {
            check(wolf.getAttribute(Attribute.ATTACK_DAMAGE).getValue() == 5, "healing restored damage");
            wolf.remove();
        }
    }
}
