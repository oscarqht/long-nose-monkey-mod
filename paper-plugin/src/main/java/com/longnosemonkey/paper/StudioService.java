package com.longnosemonkey.paper;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.longnosemonkey.CreatureEngine.State;
import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.CreaturePack.Spec;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import com.longnosemonkey.paper.pack.PackGenerator;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

final class StudioService implements Listener {
    private final JavaPlugin plugin;
    private final NamespacedKey key;
    final StudioPacks packs;
    private final Map<String, Spec> specs;
    private final Map<UUID, String> species = new ConcurrentHashMap<>();
    private final Map<UUID, Rig> rigs = new HashMap<>();
    private final Map<UUID, Wolf> targets = new HashMap<>();
    private Viewers viewers;
    interface Publisher { void push(UUID uuid, int id, ViewState state); }
    record ViewState(boolean baby, State playback, int collar) { }
    private Publisher publisher;
    private final Map<UUID, ViewState> states = new ConcurrentHashMap<>();
    private record Rig(Wolf wolf, Map<String, ItemDisplay> displays, Map<String, org.joml.Matrix4f> lastPose, Interaction hit, boolean customBaby, Spec model, CreatureRig joints, StudioController controller) { }

    StudioService(JavaPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "studio");
        packs = new StudioPacks(plugin.getDataFolder().toPath(), plugin.getLogger());
        specs = packs.specs;
    }
    void registerGeyser() {
        if (!specs.isEmpty()) publisher = StudioGeyser.register(plugin, packs.bedrock, specs.keySet(), species, states);
    }
    void enable(Viewers viewers) {
        this.viewers = viewers;
        var eggs = new StudioEggs(plugin, specs, (loc, spec) -> spawn(loc, spec, false));
        plugin.getCommand("creature").setExecutor(eggs);
        // Old eggs must still be intercepted when the last pack is removed.
        Bukkit.getPluginManager().registerEvents(eggs, plugin);
        if (specs.isEmpty()) return;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (World w : Bukkit.getWorlds()) w.getEntitiesByClass(Wolf.class).forEach(this::track);
    }
    private Spec spec(Wolf w) {
        String id = w.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null ? null : specs.get(id);
    }
    private Wolf spawn(Location loc, Spec s, boolean baby) {
        return loc.getWorld().spawn(loc, Wolf.class, w -> {
            w.getPersistentDataContainer().set(key, PersistentDataType.STRING, s.id());
            if (baby) w.setBaby();
            w.getAttribute(Attribute.MAX_HEALTH).setBaseValue(s.health());
            w.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(s.speed());
            w.setHealth(s.health());
            states.putIfAbsent(w.getUniqueId(), new ViewState(baby, null, collar(w, s)));
            species.put(w.getUniqueId(), s.id());
        });
    }
    @EventHandler public void natural(CreatureSpawnEvent e) {
        if (e.getSpawnReason()!=CreatureSpawnEvent.SpawnReason.NATURAL || !(e.getEntity() instanceof Animals || e.getEntity() instanceof Fish)) return;
        Location loc = e.getLocation();
        if (Math.random() > .08 || rigs.size() >= 64) return;
        var choices = specs.values().stream()
            .filter(s -> s.spawnsInWater() == (e.getEntity() instanceof Fish))
            .filter(s -> s.habitat().equals(loc.getBlock().getBiome().getKey().getKey())).toList();
        if (!choices.isEmpty()) Bukkit.getScheduler().runTask(plugin, () -> spawn(loc, choices.get(new Random().nextInt(choices.size())), false));
    }
    @EventHandler public void added(EntityAddToWorldEvent e) {
        if (e.getEntity() instanceof Wolf w && spec(w)!=null) {
            states.putIfAbsent(w.getUniqueId(), new ViewState(!w.isAdult(), null, collar(w, spec(w))));
            species.put(w.getUniqueId(), spec(w).id());
            Bukkit.getScheduler().runTask(plugin, () -> { if (w.isValid()) track(w); });
        }
    }
    private void track(Wolf w) {
        Spec s = spec(w);
        if (s == null || rigs.containsKey(w.getUniqueId())) return;
        boolean baby = !w.isAdult();
        states.putIfAbsent(w.getUniqueId(), new ViewState(baby, null, collar(w, s)));
        species.put(w.getUniqueId(), s.id());
        boolean customBaby = baby && s.babyParts() != null;
        var model = s.modelForAge(customBaby);
        var displays = displays(w, model, customBaby);
        var hit = w.getWorld().spawn(w.getLocation(), Interaction.class, h -> {
            h.setVisibleByDefault(false);
            h.setPersistent(false);
            h.setResponsive(true);
        });
        var rig = new Rig(w, displays, new HashMap<>(), hit, customBaby, model, new CreatureRig(model), new StudioController(s, w, key));
        rigs.put(w.getUniqueId(), rig);
        targets.put(hit.getUniqueId(), w);
        Bukkit.getOnlinePlayers().forEach(p -> show(p, rig));
    }
    // Geyser and Java item definitions both reserve 0 for a hidden collar.
    private static int collar(Wolf w, Spec s) {
        return w.isTamed() && s.hasCollar() ? w.getCollarColor().ordinal() + 1 : 0;
    }
    @SuppressWarnings("UnstableApiUsage")
    private static void setCollar(ItemStack item, int collar) {
        if (collar == 0) item.unsetData(DataComponentTypes.CUSTOM_MODEL_DATA);
        else item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData()
            .addFlag(true).addColor(Color.fromRGB(PackGenerator.DYE_RGB[collar - 1])).build());
    }
    private Map<String, ItemDisplay> displays(Wolf w, Spec s, boolean customBaby) {
        var displays = new LinkedHashMap<String, ItemDisplay>();
        int collar = collar(w, s);
        for (var part : s.parts()) {
            if (part.parent() != null && part.motion().equals("fixed") && s.animations().stream().noneMatch(c -> c.track(part.id()) != null)) continue;
            String model = s.id() + (customBaby ? "/baby/" : "/") + part.id();
            var display = w.getWorld().spawn(w.getLocation(), ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setTeleportDuration(s.engine().movement() == null ? 2 : 1);
                // World-space display interpolation cuts across the joint arc.
                d.setInterpolationDuration(0);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                ItemStack item = new ItemStack(Material.PAPER);
                item.editMeta(meta -> meta.setItemModel(new NamespacedKey("studio", model)));
                if (collar != 0) setCollar(item, collar);
                d.setItemStack(item);
            });
            displays.put(part.id(), display);
        }
        return displays;
    }
    private void show(Player p, Rig r) {
        if (viewers.isBedrock(p)) return;
        p.hideEntity(plugin, r.wolf);
        r.displays.values().forEach(d -> p.showEntity(plugin, d));
        p.showEntity(plugin, r.hit);
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        Bukkit.getScheduler().runTask(plugin, () -> rigs.values().forEach(r -> show(e.getPlayer(), r)));
    }
    private boolean fullTick;
    @EventHandler public void tick(ServerTickEndEvent event) {
        fullTick = !fullTick;
        for (Rig r : List.copyOf(rigs.values())) {
            Wolf w = r.wolf;
            // A previous creature's impact may have removed a rig from this tick's snapshot.
            if (!w.isValid() || rigs.get(w.getUniqueId()) != r) continue;
            Spec s = spec(w);
            boolean baby = !w.isAdult();
            boolean customBaby = baby && s.babyParts() != null;
            boolean changeModel = customBaby != r.customBaby;
            // Keep the legacy display cadence except for fast vertical hitbox changes.
            boolean hopping = s.engine().trees() || w.isInsideVehicle() || s.engine().directed() || s.engine().movement() != null || !s.engine().events().isEmpty() || !s.animations().isEmpty();
            int collar = collar(w, s);
            var previous = states.get(w.getUniqueId());
            boolean changeCollar = previous == null || previous.collar() != collar;
            if (!fullTick && !hopping && !changeModel && !changeCollar) {
                r.controller.update(w, w.isSitting(), 0);
                continue;
            }
            var loc = w.getLocation();
            loc.setPitch(0);
            var old = r.hit.getLocation();
            double dx = old.getX()-loc.getX(), dz = old.getZ()-loc.getZ();
            boolean moved = !old.equals(loc);
            if (moved) r.hit.teleport(loc);
            float age = baby ? .55f : 1;
            float scale = age * s.modelScale();
            if (r.hit.getInteractionHeight() != s.worldHeight()*age || r.hit.getInteractionWidth() != s.worldWidth()*age) {
                r.hit.setInteractionWidth(s.worldWidth()*age);
                r.hit.setInteractionHeight(s.worldHeight()*age);
            }
            float speed = (float)Math.hypot(dx, dz) * (hopping ? 4 : 2);
            if (s.engine().hopOnly() || w.isInsideVehicle()) speed = 0;
            var playback = r.controller.update(w, w.isSitting(), speed);
            if (!w.isValid() || rigs.get(w.getUniqueId()) != r) continue;
            var view = new ViewState(baby, r.controller.state(), collar);
            if (publisher != null) publisher.push(w.getUniqueId(), w.getEntityId(), view);
            else states.put(w.getUniqueId(), view);
            if (changeModel) {
                var model = s.modelForAge(customBaby);
                r.displays.values().forEach(Entity::remove);
                r = new Rig(w, displays(w, model, customBaby), new HashMap<>(), r.hit,
                    customBaby, model, new CreatureRig(model), r.controller);
                rigs.put(w.getUniqueId(), r);
            } else if (changeCollar) {
                for (ItemDisplay display : r.displays.values()) {
                    ItemStack item = display.getItemStack();
                    setCollar(item, collar);
                    display.setItemStack(item);
                }
            }
            var poses = StudioPose.transforms(r.model, r.joints, w.getTicksLived(), scale, w.isSitting(), speed, playback);
            for (var entry : r.displays.entrySet()) {
                ItemDisplay display = entry.getValue();
                if (moved) display.teleport(loc);
                var matrix = poses.get(entry.getKey());
                // The pose builder returns fresh matrices; avoid decomposing and
                // sending identical transforms while a joint holds its pose.
                if (!matrix.equals(r.lastPose.put(entry.getKey(), matrix)))
                    display.setTransformationMatrix(StudioPose.displayMatrix(matrix));
            }
            if (changeModel) {
                Rig visible = r;
                Bukkit.getOnlinePlayers().forEach(p -> show(p, visible));
            }

        }
    }
    @EventHandler(ignoreCancelled=true) public void move(io.papermc.paper.event.entity.EntityMoveEvent e) {
        if (!(e.getEntity() instanceof Wolf w) || !e.hasChangedPosition()) return;
        Rig r = rigs.get(w.getUniqueId());
        if (r != null && r.controller.obstructed(w, e.getFrom(), e.getTo())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void fall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Wolf w)) return;
        var s = spec(w);
        if (s != null && !s.engine().fallDamage()) e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true) public void damage(EntityDamageEvent e) {
        var victim = rigs.get(e.getEntity().getUniqueId());
        if (victim != null && e.getFinalDamage() > 0) victim.controller.react("hurt", victim.wolf.getTicksLived());
        if (e instanceof EntityDamageByEntityEvent hit) {
            var attacker = rigs.get(hit.getDamager().getUniqueId());
            if (e.getFinalDamage() > 0 && e.getDamageSource().getCausingEntity() instanceof LivingEntity source) {
                if (victim != null) victim.controller.driver.attacked(source, false);
                if (e.getEntity() instanceof Player player) for (Rig rig : rigs.values())
                    if (player.equals(rig.wolf.getOwner())) rig.controller.driver.attacked(source, true);
            }
            if (attacker != null && !attacker.controller.driver.applying) {
                attacker.controller.react("attack", attacker.wolf.getTicksLived());
                attacker.controller.react(e.getFinalDamage() > 0 ? "hit" : "miss", attacker.wolf.getTicksLived());
            }
        }
    }
    @EventHandler public void target(EntityTargetLivingEntityEvent e) {
        if (e.getEntity() instanceof Wolf w && spec(w)!=null && spec(w).temperament().equals("Passive") && e.getTarget()!=null) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void attack(PrePlayerAttackEntityEvent e) {
        Wolf w = targets.get(e.getAttacked().getUniqueId());
        if (w!=null) { e.setCancelled(true); e.getPlayer().attack(w); }
    }
    @EventHandler public void interact(PlayerInteractEntityEvent e) {
        Entity clicked = e.getRightClicked();
        Wolf w = clicked instanceof Wolf wolf ? wolf : targets.get(clicked.getUniqueId());
        // Paper 26.3 right-clicks carry a hit position; handle that event as well.
        if (w==null || spec(w)==null) return;
        e.setCancelled(true);
        if (e.getHand()!=EquipmentSlot.HAND) return;
        var player = e.getPlayer();
        var item = player.getInventory().getItemInMainHand();
        var s = spec(w);
        var rig = rigs.get(w.getUniqueId());
        int dye = MonkeyRules.dyeId(item.getType().getKey().getKey());
        if (dye >= 0 && w.isTamed() && s.hasCollar() && player.getUniqueId().equals(w.getOwnerUniqueId())) {
            if (dye != w.getCollarColor().ordinal()) {
                w.setCollarColor(DyeColor.values()[dye]);
                if (player.getGameMode() != GameMode.CREATIVE) item.subtract();
            }
            return;
        }
        if (!w.isTamed() && item.getType()==Material.matchMaterial(s.tame())) {
            w.setOwner(player);
            w.setTarget(null);
            w.getAttribute(Attribute.MAX_HEALTH).setBaseValue(s.health());
            w.setHealth(s.health());
            // Taming can reset native attributes even when the selected phase is unchanged.
            if (rig != null) {
                rig.controller.applyStats(w);
                rig.controller.react("tamed", w.getTicksLived());
            }
        } else if (w.getAge()==0 && item.getType()==Material.matchMaterial(s.breed())) {
            if (rig != null) rig.controller.react("fed", w.getTicksLived());
            for (Entity other : w.getNearbyEntities(5, 3, 5)) {
                if (other instanceof Wolf mate && spec(mate)==s && mate.getAge()==0 && mate.getLoveModeTicks()>0) {
                    PaperWildlife.born(spawn(w.getLocation(), s, true), w, mate);
                    w.setAge(6000);
                    mate.setAge(6000);
                    mate.setLoveModeTicks(0);
                    if (player.getGameMode()!=GameMode.CREATIVE) item.subtract();
                    return;
                }
            }
            w.setLoveModeTicks(600);
        } else {
            if (player.equals(w.getOwner()) && item.getType().isAir()) {
                boolean pet = player.isSneaking() && s.handles("petted");
                if (!pet) w.setSitting(!w.isSitting());
                if (rig != null) rig.controller.react(pet ? "petted" : "commanded", w.getTicksLived());
            }
            return;
        }
        if (player.getGameMode()!=GameMode.CREATIVE) item.subtract();
    }
    @EventHandler public void breed(EntityBreedEvent e) {
        if ((e.getMother() instanceof Wolf m && spec(m)!=null) || (e.getFather() instanceof Wolf f && spec(f)!=null)) e.setCancelled(true);
    }
    @EventHandler public void death(EntityDeathEvent e) {
        if (e.getEntity() instanceof Wolf w && spec(w)!=null) {
            Rig rig = rigs.get(w.getUniqueId());
            if (rig != null) {
                rig.controller.react("death", w.getTicksLived());
                rig.controller.effects(w);
            }
            e.getDrops().clear();
            if (!spec(w).drop().equals("none")) e.getDrops().add(new ItemStack(Material.matchMaterial(spec(w).drop())));
        }
    }
    @EventHandler public void removed(EntityRemoveFromWorldEvent e) {
        if (e.getEntity() instanceof Wolf w) remove(w.getUniqueId());
    }
    private void remove(UUID id) {
        species.remove(id);
        states.remove(id);
        Rig r = rigs.remove(id);
        if (r!=null) {
            r.controller.hold(r.wolf, false);
            r.wolf.setGravity(true);
            targets.remove(r.hit.getUniqueId());
            r.hit.remove();
            r.displays.values().forEach(ItemDisplay::remove);
            Bukkit.getOnlinePlayers().forEach(p -> p.showEntity(plugin, r.wolf));
        }
    }
    void close() {
        packs.close();
        List.copyOf(rigs.keySet()).forEach(this::remove);
    }
}
