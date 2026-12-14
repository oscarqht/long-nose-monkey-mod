package com.longnosemonkey.paper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * {@code /monkey spawn [wild|baby|tamed] [count] [here|spawn|x y z [world]]}, {@code /monkey egg [count]},
 * {@code /monkey pack}, {@code /monkey count}. Spawning: operators, Creative players and the console.
 */
final class MonkeyCommand implements TabExecutor {
	private final LongNoseMonkeyPlugin plugin;

	MonkeyCommand(final LongNoseMonkeyPlugin plugin) {
		this.plugin = plugin;
	}

	@Override
	public boolean onCommand(final CommandSender sender, final Command command, final String label, final String[] args) {
		String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "spawn" -> spawn(sender, args);
			case "egg" -> {
				if (!(sender instanceof Player player)) {
					sender.sendMessage("Players only.");
				} else if (!SpawnEggs.mayUse(player)) {
					deny(sender);
				} else {
					int n = args.length > 1 ? parse(args[1], 1) : 1;
					player.getInventory().addItem(this.plugin.eggs().create(n));
					sender.sendMessage(Component.text("Gave " + n + " Long-Nose Monkey Spawn Egg(s).", NamedTextColor.GREEN));
				}
			}
			case "pack" -> {
				if (sender instanceof Player player) {
					sender.sendMessage(Component.text(this.plugin.sendPack(player, true) ? "Resource pack sent." : "No pack for this client (Bedrock, or pack disabled).", NamedTextColor.YELLOW));
				}
			}
			case "count" -> {
				if (!sender.hasPermission("longnosemonkey.admin")) {
					deny(sender);
					return true;
				}
				sender.sendMessage(this.plugin.status());
			}
			default -> sender.sendMessage(Component.text("/" + label + " spawn [wild|baby|tamed] [count] [here|spawn|x y z [world]] | egg [count] | pack | count", NamedTextColor.GRAY));
		}
		return true;
	}

	private void spawn(final CommandSender sender, final String[] args) {
		if (!SpawnEggs.mayUse(sender)) {
			deny(sender);
			return;
		}
		String type = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "wild";
		int count = Math.max(1, Math.min(16, args.length > 2 ? parse(args[2], 1) : 1));
		Location at;
		if (args.length > 3 && args[3].equalsIgnoreCase("spawn")) {
			World world = sender instanceof Player p ? p.getWorld() : Bukkit.getWorlds().get(0);
			at = world.getSpawnLocation();
		} else if (args.length > 5) {
			World world = args.length > 6 ? Bukkit.getWorld(args[6]) : sender instanceof Player p ? p.getWorld() : Bukkit.getWorlds().get(0);
			if (world == null) {
				sender.sendMessage("Unknown world.");
				return;
			}
			at = new Location(world, Double.parseDouble(args[3]), Double.parseDouble(args[4]), Double.parseDouble(args[5]));
		} else if (sender instanceof Player p) {
			var hit = p.getTargetBlockExact(8);
			at = hit == null ? p.getLocation() : hit.getRelative(0, 1, 0).getLocation().add(0.5, 0, 0.5);
		} else {
			at = Bukkit.getWorlds().get(0).getSpawnLocation();
		}
		List<String> where = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			Location spot = at.clone().add(count > 1 ? (i % 2) * 1.5 - 0.75 : 0, 0, count > 1 ? (i / 2) * 1.5 : 0);
			spot = spot.getWorld().getHighestBlockAt(spot).getLocation().add(spot.getX() - spot.getBlockX(), 1, spot.getZ() - spot.getBlockZ());
			if (Math.abs(spot.getY() - at.getY()) > 6 && at.getBlock().isPassable()) {
				spot = at.clone();
			}
			Wolf wolf = this.plugin.service().spawn(spot, CreatureSpawnEvent.SpawnReason.COMMAND, type.equals("baby"), null);
			if (type.equals("tamed") && sender instanceof Player p) {
				this.plugin.service().tame(wolf, p);
			}
			where.add(String.format(Locale.ROOT, "%s %.1f %.1f %.1f (%s)", wolf.getUniqueId(), spot.getX(), spot.getY(), spot.getZ(), spot.getWorld().getName()));
		}
		sender.sendMessage(Component.text("Spawned " + count + " " + type + " Long-Nose Monkey(s):", NamedTextColor.GREEN));
		where.forEach(w -> sender.sendMessage(Component.text("  " + w, NamedTextColor.GRAY)));
		this.plugin.getLogger().info(sender.getName() + " spawned " + count + " " + type + " monkey(s): " + String.join("; ", where));
	}

	private static int parse(final String s, final int def) {
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static void deny(final CommandSender sender) {
		sender.sendMessage(Component.text("Only operators or Creative-mode players can do that.", NamedTextColor.RED));
	}

	@Override
	public List<String> onTabComplete(final CommandSender sender, final Command command, final String alias, final String[] args) {
		if (args.length == 1) {
			return List.of("spawn", "egg", "pack", "count");
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("spawn")) {
			return List.of("wild", "baby", "tamed");
		}
		if (args.length == 4 && args[0].equalsIgnoreCase("spawn")) {
			return List.of("here", "spawn");
		}
		return List.of();
	}
}
