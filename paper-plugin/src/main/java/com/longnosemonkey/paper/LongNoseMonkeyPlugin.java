package com.longnosemonkey.paper;

import com.longnosemonkey.paper.geyser.GeyserBridge;
import com.longnosemonkey.paper.pack.PackGenerator;
import com.longnosemonkey.paper.pack.PackService;
import com.longnosemonkey.paper.rig.RigManager;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.logging.Level;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Long-Nose Monkey for Paper: entry point and wiring. */
public final class LongNoseMonkeyPlugin extends JavaPlugin implements Listener {
	private MonkeyRegistry registry;
	private GeyserBridge geyser;
	private StudioService studio;
	private Viewers viewers;
	private RigManager rigs;
	private SpawnEggs eggs;
	private MonkeyService service;
	private MonkeySpawner spawner;
	private PackService pack;
	private boolean packRequired;
	private boolean kickOnDecline;
	private boolean sendToLoopback;
	private Component prompt;

	@Override
	public void onLoad() {
		this.studio = new StudioService(this);
		this.registry = new MonkeyRegistry(getDataFolder().toPath().resolve("monkeys.txt"));
		try {
			this.registry.load();
		} catch (IOException e) {
			getLogger().log(Level.WARNING, "Could not read monkey index", e);
		}
		if (Bukkit.getPluginManager().getPlugin("Geyser-Spigot") != null) {
			try {
				Path bedrockPack = extract("packs/" + PackGenerator.BEDROCK_PACK, getDataFolder().toPath().resolve(PackGenerator.BEDROCK_PACK));
				this.geyser = new GeyserBridge(this.registry, getLogger());
				this.geyser.register(this, bedrockPack);
				this.studio.registerGeyser();
			} catch (IOException | RuntimeException | LinkageError e) {
				this.geyser = null;
				getLogger().log(Level.SEVERE, "Geyser integration failed; Bedrock players will see plain wolves", e);
			}
		} else {
			getLogger().info("Geyser-Spigot not installed; Bedrock support disabled.");
		}
	}

	private Path extract(final String resource, final Path target) throws IOException {
		Files.createDirectories(target.getParent());
		try (InputStream in = getResource(resource)) {
			if (in == null) {
				throw new IOException("Missing " + resource + " in plugin jar");
			}
			Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
		}
		return target;
	}

	@Override
	public void onEnable() {
		saveDefaultConfig();
		var config = getConfig();
		this.viewers = new Viewers(this, this.geyser);
		this.studio.enable(this.viewers);
		this.rigs = new RigManager(this.viewers, config.getInt("java-rig.animation-interval-ticks", 2), config.getDouble("java-rig.view-distance", 64));
		this.eggs = new SpawnEggs(this);
		this.service = new MonkeyService(this, this.registry, this.rigs, this.viewers, this.geyser, this.eggs, config.getBoolean("bedrock.feed-by-attack", true));
		this.eggs.setSpawner(loc -> this.service.spawn(loc, SpawnEggs.reason(), false, null));
		this.spawner = new MonkeySpawner(this, this.service, config.getConfigurationSection("natural-spawning"));

		var pm = getServer().getPluginManager();
		pm.registerEvents(this.service, this);
		pm.registerEvents(this.eggs, this);
		pm.registerEvents(this.spawner, this);
		pm.registerEvents(this, this);
		MonkeyCommand command = new MonkeyCommand(this);
		getCommand("monkey").setExecutor(command);
		getCommand("monkey").setTabCompleter(command);

		startPackServer();
		getServer().getScheduler().runTaskTimer(this, this.service::tick, 1L, 1L);
		getServer().getScheduler().runTaskTimer(this, this.spawner::periodicTick, this.spawner.interval, this.spawner.interval);
		getServer().getScheduler().runTaskTimerAsynchronously(this, this::saveIndex, 100L, 100L);

		// plugin reload / late enable: adopt monkeys that are already loaded
		for (World world : getServer().getWorlds()) {
			for (Wolf wolf : world.getEntitiesByClass(Wolf.class)) {
				if (MonkeyService.isMonkey(wolf)) {
					this.service.adopt(wolf);
				}
			}
		}
		for (Player player : getServer().getOnlinePlayers()) {
			sendPack(player, false);
		}
		getLogger().info("Long-Nose Monkey enabled: " + this.registry.size() + " known monkeys, Geyser bridge "
			+ (this.geyser != null ? "active" : "off") + ", Java pack " + (this.pack != null ? this.pack.url() + " sha1=" + this.pack.sha1() : "off"));
	}

	private void startPackServer() {
		var c = getConfig().getConfigurationSection("resource-pack");
		if (c == null || !c.getBoolean("enabled", true)) {
			return;
		}
		this.packRequired = c.getBoolean("required", true);
		this.kickOnDecline = c.getBoolean("kick-on-decline", true);
		this.sendToLoopback = c.getBoolean("send-to-loopback-players", false);
		this.prompt = Component.text(c.getString("prompt", "The Long-Nose Monkey needs a small resource pack."));
		try {
			this.pack = new PackService(this.studio.packs.javaPack(getResource("packs/" + PackGenerator.JAVA_PACK)), getLogger());
			List<String> bound = this.pack.start(c.getStringList("bind-addresses"), c.getInt("port", 25599), c.getString("public-host", "tailscale"));
			getLogger().info("Serving Java resource pack (" + this.pack.size() + " bytes) on " + bound + " port " + c.getInt("port", 25599) + " as " + this.pack.url());
		} catch (IOException e) {
			getLogger().log(Level.SEVERE, "Could not start the resource pack HTTP server; Java players will see plain wolves", e);
			if (this.pack != null) {
				this.pack.stop();
			}
			this.pack = null;
		}
	}

	private void saveIndex() {
		try {
			this.registry.saveIfDirty();
		} catch (IOException e) {
			getLogger().log(Level.WARNING, "Could not save monkey index", e);
		}
	}

	@Override
	public void onDisable() {
		if (this.studio != null) this.studio.close();
		if (this.rigs != null) {
			this.rigs.removeAll();
		}
		if (this.pack != null) {
			this.pack.stop();
		}
		saveIndex();
	}

	/** Sends the Java pack to a remote human Java player; false for Bedrock / loopback / disabled. */
	boolean sendPack(final Player player, final boolean force) {
		if (this.pack == null || this.viewers.isBedrock(player)) {
			return false;
		}
		var address = player.getAddress();
		boolean loopback = address != null && address.getAddress() != null && address.getAddress().isLoopbackAddress();
		if (loopback && !this.sendToLoopback && !force) {
			return false;
		}
		ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PackService.PACK_ID, this.pack.uri(), this.pack.sha1());
		player.sendResourcePacks(ResourcePackRequest.resourcePackRequest().packs(info).required(this.packRequired).replace(false).prompt(this.prompt).build());
		return true;
	}

	@EventHandler
	public void onJoin(final PlayerJoinEvent event) {
		sendPack(event.getPlayer(), false);
	}

	@EventHandler
	public void onQuit(final PlayerQuitEvent event) {
		this.viewers.removeRigViewer(event.getPlayer());
	}

	@EventHandler
	public void onPackStatus(final PlayerResourcePackStatusEvent event) {
		if (!PackService.PACK_ID.equals(event.getID())) {
			return;
		}
		Player player = event.getPlayer();
		switch (event.getStatus()) {
			case SUCCESSFULLY_LOADED -> {
				List<Entity> wolves = List.copyOf(this.rigs.wolves());
				this.viewers.addRigViewer(player, wolves, this.rigs.allRigEntities());
				getLogger().info(player.getName() + " loaded the monkey resource pack");
			}
			case DECLINED -> {
				getLogger().info(player.getName() + " declined the monkey resource pack");
				if (this.packRequired && this.kickOnDecline) {
					player.kick(Component.text("The Long-Nose Monkey resource pack is required on this server. Enable server resource packs and rejoin.", NamedTextColor.RED));
				}
			}
			case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
				getLogger().warning(player.getName() + ": monkey resource pack " + event.getStatus() + " (" + (this.pack != null ? this.pack.url() : "-") + ")");
				player.sendMessage(Component.text("The Long-Nose Monkey pack could not be loaded (" + event.getStatus() + "); you will see wolves instead. Try /monkey pack.", NamedTextColor.YELLOW));
			}
			default -> {
			}
		}
	}

	Component status() {
		return Component.text("Monkeys: " + this.service.loadedCount() + " loaded, " + this.registry.size() + " known; rigs: " + this.rigs.size()
			+ "; Geyser: " + (this.geyser == null ? "off" : this.geyser.ready() ? "custom entity registered" : "not registered")
			+ "; pack: " + (this.pack == null ? "off" : this.pack.url() + " sha1=" + this.pack.sha1()), NamedTextColor.AQUA);
	}

	MonkeyService service() {
		return this.service;
	}

	SpawnEggs eggs() {
		return this.eggs;
	}
}
