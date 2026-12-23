package com.longnosemonkey.paper;

import com.longnosemonkey.CreaturePack.Spec;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

final class StudioEggs implements TabExecutor, Listener {
    private final NamespacedKey key;
    private final Map<String, Spec> specs;
    private final BiFunction<Location, Spec, Wolf> spawn;

    StudioEggs(Plugin plugin, Map<String, Spec> specs, BiFunction<Location, Spec, Wolf> spawn) {
        key = new NamespacedKey(plugin, "studio_egg");
        this.specs = specs;
        this.spawn = spawn;
    }

    // Paper checks longnosemonkey.spawn on the command, independently of Creative egg use.
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player p && args.length == 1 && specs.containsKey(args[0])) {
            spawn.apply(p.getLocation(), specs.get(args[0]));
        } else if (args.length >= 3 && args[0].equalsIgnoreCase("give")) {
            give(sender, args);
        } else {
            sender.sendMessage(command.getUsage() + " — loaded: " + String.join(", ", specs.keySet()));
        }
        return true;
    }

    private List<Spec> resolve(String query) {
        Spec exact = specs.get(query);
        if (exact != null) return List.of(exact);
        return specs.values().stream().filter(s -> s.name().equalsIgnoreCase(query)).toList();
    }

    private void give(CommandSender sender, String[] args) {
        Player player = Bukkit.getPlayerExact(args[1]);
        if (player == null) {
            sender.sendMessage("Player is not online: " + args[1]);
            return;
        }
        String query = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        var matches = resolve(query);
        int count = 1;
        // Try the whole display name first: its last word may itself be a number.
        if (matches.isEmpty() && args.length > 3) {
            String shorter = String.join(" ", Arrays.copyOfRange(args, 2, args.length - 1));
            matches = resolve(shorter);
            if (!matches.isEmpty()) {
                query = shorter;
                try {
                    count = Integer.parseInt(args[args.length - 1]);
                } catch (NumberFormatException invalid) {
                    count = 0;
                }
            }
        }
        if (count < 1 || count > 64) {
            sender.sendMessage("Count must be an integer from 1 to 64.");
            return;
        }
        if (matches.isEmpty()) {
            sender.sendMessage("Unknown species: " + query + ". Use a loaded ID or name and optional count (1–64).");
            return;
        }
        if (matches.size() > 1) {
            sender.sendMessage("Ambiguous species: " + query + ". Use an ID: " + matches.stream().map(Spec::id).toList());
            return;
        }
        Spec spec = matches.getFirst();
        ItemStack egg = egg(spec, count);
        var inventory = player.getInventory();
        int room = 0;
        for (ItemStack slot : inventory.getStorageContents()) {
            if (slot == null || slot.isEmpty()) room += egg.getMaxStackSize();
            else if (slot.isSimilar(egg)) room += egg.getMaxStackSize() - slot.getAmount();
        }
        if (room < count) {
            sender.sendMessage("Not enough inventory space for " + player.getName() + ". No eggs given.");
            return;
        }
        var leftover = inventory.addItem(egg);
        int given = count - leftover.values().stream().mapToInt(ItemStack::getAmount).sum();
        sender.sendMessage("Gave " + given + " x " + spec.name() + " Spawn Egg to " + player.getName()
            + (leftover.isEmpty() ? "." : "; insufficient space for the rest."));
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!command.testPermissionSilent(sender) || args.length == 0) return List.of();
        var options = new ArrayList<String>();
        if (args.length == 1) {
            options.add("give");
            options.addAll(specs.keySet());
        } else if (!args[0].equalsIgnoreCase("give")) return List.of();
        else if (args.length == 2) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!(sender instanceof Player viewer) || viewer.canSee(p)) options.add(p.getName());
            }
        } else {
            options.addAll(specs.keySet());
            specs.values().forEach(s -> options.add(s.name()));
        }
        String prefix = String.join(" ", Arrays.copyOfRange(args, Math.min(2, args.length - 1), args.length));
        int offset = prefix.length() - args[args.length - 1].length();
        return options.stream().filter(o -> o.regionMatches(true, 0, prefix, 0, prefix.length()))
            .map(o -> o.substring(offset)).distinct().sorted().toList();
    }

    private ItemStack egg(Spec spec, int count) {
        ItemStack item = new ItemStack(Material.WOLF_SPAWN_EGG, count);
        item.setData(DataComponentTypes.ITEM_NAME, Component.text(spec.name() + " Spawn Egg"));
        item.editPersistentDataContainer(data -> data.set(key, PersistentDataType.STRING, spec.id()));
        return item;
    }

    private String id(ItemStack item) {
        return item == null || item.getType() != Material.WOLF_SPAWN_EGG ? null
            : item.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler public void dispense(BlockDispenseEvent event) {
        if (id(event.getItem()) != null) event.setCancelled(true);
    }

    @EventHandler public void interact(PlayerInteractEntityEvent event) {
        if (id(event.getPlayer().getInventory().getItem(event.getHand())) != null) event.setCancelled(true);
    }

    @EventHandler public void use(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        String id = id(item);
        if (id == null || !event.getAction().isRightClick()) return;
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        event.setCancelled(true);
        var clicked = event.getClickedBlock();
        if (denied || event.getAction() != Action.RIGHT_CLICK_BLOCK || clicked == null
            || clicked.getType() == Material.SPAWNER || clicked.getType() == Material.TRIAL_SPAWNER) return;
        Player player = event.getPlayer();
        if (!SpawnEggs.mayUse(player)) {
            player.sendMessage("Using this egg requires spawn permission or Creative mode.");
            return;
        }
        Spec spec = specs.get(id);
        if (spec == null) {
            player.sendMessage("Species no longer loaded: " + id);
            return;
        }
        var target = clicked.isPassable() ? clicked : clicked.getRelative(event.getBlockFace());
        Wolf wolf = spawn.apply(target.getLocation().add(0.5, 0, 0.5), spec);
        if (wolf.isValid() && player.getGameMode() != GameMode.CREATIVE) {
            player.getInventory().setItem(event.getHand(), item.getAmount() == 1 ? null : item.asQuantity(item.getAmount() - 1));
        }
    }
}
