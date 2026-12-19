package probe;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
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
                    .scale(t.getScale()).rotate(t.getRightRotation());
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
            done = true;
            getLogger().info("PROBE_PASS");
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
            viewer.getInventory().setItemInMainHand(new ItemStack(Material.CARROT));
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(viewer.equals(wolf.getOwner()), "tame via hitbox");
            viewer.getInventory().setItemInMainHand(new ItemStack(Material.WHEAT));
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(wolf.getLoveModeTicks() > 0, "feed via hitbox");
            viewer.getInventory().setItemInMainHand(null);
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, hit));
            check(wolf.isSitting(), "sit via hitbox");
            Bukkit.getPluginManager().callEvent(new PlayerInteractEntityEvent(viewer, wolf));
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
