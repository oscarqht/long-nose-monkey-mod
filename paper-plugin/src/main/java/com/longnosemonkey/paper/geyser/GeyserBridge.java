package com.longnosemonkey.paper.geyser;

import com.longnosemonkey.paper.MonkeyRegistry;
import com.longnosemonkey.paper.pack.PackGenerator;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.connection.GeyserConnection;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.entity.property.type.GeyserIntEntityProperty;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntityPropertiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.Identifier;

/**
 * Geyser (Bedrock) integration. Only loaded when Geyser-Spigot is installed.
 *
 * <ul>
 *   <li>registers the custom Bedrock entity {@code longnosemonkey:long_nose_monkey} and its
 *       {@code longnosemonkey:collar} int property (0 = wild, 1..16 = tamed + dye);</li>
 *   <li>registers the Bedrock resource pack shipped inside the plugin jar;</li>
 *   <li>spawns monkey wolves as the custom entity for Bedrock players (other wolves untouched).</li>
 * </ul>
 * Needs {@code enable-custom-content: true} in Geyser's config.
 */
public final class GeyserBridge {
	private static final Identifier ENTITY = Identifier.of("longnosemonkey", "long_nose_monkey");
	private static final Identifier COLLAR = Identifier.of("longnosemonkey", "collar");
	private static final Identifier WOLF = Identifier.of("minecraft", "wolf");

	private final MonkeyRegistry registry;
	private final Logger logger;
	private volatile CustomEntityDefinition definition;
	private volatile GeyserIntEntityProperty collarProperty;
	private volatile boolean packRegistered;

	public GeyserBridge(final MonkeyRegistry registry, final Logger logger) {
		this.registry = registry;
		this.logger = logger;
	}

	/** Must run before Geyser starts (plugin onLoad); Geyser fires its define events at server load. */
	public void register(final Object owner, final Path bedrockPack) {
		var bus = GeyserApi.api().eventBus();
		EventRegistrar registrar = EventRegistrar.of(owner);
		bus.subscribe(registrar, GeyserDefineEntitiesEvent.class, event -> {
			CustomEntityDefinition def = CustomEntityDefinition.of(ENTITY);
			event.register(def);
			this.definition = def;
			this.logger.info("Registered Bedrock custom entity " + ENTITY);
		});
		bus.subscribe(registrar, GeyserDefineEntityPropertiesEvent.class, event -> {
			this.collarProperty = event.registerIntegerProperty(ENTITY, COLLAR, 0, 16, 0);
			this.logger.info("Registered Bedrock entity property " + COLLAR);
		});
		bus.subscribe(registrar, GeyserDefineResourcePacksEvent.class, event -> {
			event.register(ResourcePack.create(PackCodec.path(bedrockPack)));
			this.packRegistered = true;
			this.logger.info("Registered Bedrock resource pack " + bedrockPack.getFileName() + " (" + PackGenerator.BEDROCK_ENTITY + ")");
		});
		bus.subscribe(registrar, ServerSpawnEntityEvent.class, this::onSpawn);
	}

	private void onSpawn(final ServerSpawnEntityEvent event) {
		CustomEntityDefinition def = this.definition;
		if (def == null || !def.registered() || !event.entityType().is(WOLF) || !this.registry.contains(event.uuid())) {
			return;
		}
		event.definition(def);
		GeyserIntEntityProperty property = this.collarProperty;
		if (property != null) {
			int collar = this.registry.collarState(event.uuid());
			event.preSpawnConsumer(entity -> entity.updateProperty(property, collar));
		}
	}

	public boolean ready() {
		CustomEntityDefinition def = this.definition;
		return def != null && def.registered();
	}

	public boolean packRegistered() {
		return this.packRegistered;
	}

	public boolean isBedrockPlayer(final UUID uuid) {
		return GeyserApi.api().isBedrockPlayer(uuid);
	}

	/** Pushes a changed collar/tame state to every Bedrock player that currently sees the monkey. */
	@SuppressWarnings("removal") // async lookup runs on the Bedrock session's own thread
	public void pushCollar(final int javaEntityId, final int collarState) {
		GeyserIntEntityProperty property = this.collarProperty;
		if (property == null) {
			return;
		}
		for (GeyserConnection connection : GeyserApi.api().onlineConnections()) {
			connection.entities().entityByJavaId(javaEntityId).thenAccept(entity -> {
				if (entity != null && entity.definition() == this.definition) {
					entity.updateProperty(property, collarState);
				}
			});
		}
	}
}
