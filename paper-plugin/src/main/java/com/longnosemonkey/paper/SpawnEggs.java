package com.longnosemonkey.paper;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.function.Function;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.Directional;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Long-Nose Monkey spawn egg: a wolf spawn egg with the monkey egg model and name and a PDC tag
 * (Bedrock shows the wolf egg icon). Using it is allowed for operators and players in Creative.
 */
public final class SpawnEggs implements Listener {
	public static final String PERMISSION = "longnosemonkey.spawn";
	private final Plugin plugin;
	private Function<Location, ?> spawner;

	public SpawnEggs(final Plugin plugin) {
		this.plugin = plugin;
	}

	void setSpawner(final Function<Location, ?> spawner) {
		this.spawner = spawner;
	}

	public static boolean mayUse(final CommandSender sender) {
		if (!(sender instanceof Player player)) {
			return true;
		}
		return player.hasPermission(PERMISSION) || player.getGameMode() == GameMode.CREATIVE;
	}

	public ItemStack create(final int amount) {
		ItemStack egg = new ItemStack(Material.WOLF_SPAWN_EGG, Math.max(1, Math.min(64, amount)));
		egg.setData(DataComponentTypes.ITEM_MODEL, Key.key("longnosemonkey", "long_nose_monkey_spawn_egg"));
		egg.setData(DataComponentTypes.ITEM_NAME, Component.text("Long-Nose Monkey Spawn Egg"));
		egg.editPersistentDataContainer(pdc -> pdc.set(MonkeyKeys.SPAWN_EGG, PersistentDataType.BYTE, (byte) 1));
		return egg;
	}

	public boolean isEgg(final ItemStack item) {
		return item != null && item.getType() == Material.WOLF_SPAWN_EGG
			&& item.getPersistentDataContainer().has(MonkeyKeys.SPAWN_EGG, PersistentDataType.BYTE);
	}

	@EventHandler(priority = EventPriority.LOW)
	public void onUse(final PlayerInteractEvent event) {
		if (!isEgg(event.getItem())) {
			return;
		}
		event.setCancelled(true);
		if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
			return;
		}
		Player player = event.getPlayer();
		if (!mayUse(player)) {
			player.sendActionBar(Component.text("Only operators or Creative-mode players can spawn monkeys."));
			return;
		}
		Block clicked = event.getClickedBlock();
		if (clicked.getType() == Material.SPAWNER || clicked.getType() == Material.TRIAL_SPAWNER) {
			return;
		}
		Block target = clicked.isPassable() ? clicked : clicked.getRelative(event.getBlockFace());
		this.spawner.apply(target.getLocation().add(0.5, 0, 0.5));
		if (player.getGameMode() != GameMode.CREATIVE) {
			ItemStack item = event.getItem();
			item.setAmount(item.getAmount() - 1);
			player.getInventory().setItem(event.getHand(), item.getAmount() > 0 ? item : null);
		}
	}

	@EventHandler(ignoreCancelled = true)
	public void onDispense(final BlockDispenseEvent event) {
		if (!isEgg(event.getItem())) {
			return;
		}
		event.setCancelled(true);
		Block block = event.getBlock();
		Block front = block.getBlockData() instanceof Directional dir ? block.getRelative(dir.getFacing()) : block.getRelative(0, 1, 0);
		this.plugin.getServer().getScheduler().runTask(this.plugin, () -> {
			if (block.getState() instanceof Container container && container.getInventory().removeItem(this.create(1)).isEmpty()) {
				this.spawner.apply(front.getLocation().add(0.5, 0, 0.5));
			}
		});
	}

	static CreatureSpawnEvent.SpawnReason reason() {
		return CreatureSpawnEvent.SpawnReason.SPAWNER_EGG;
	}
}
