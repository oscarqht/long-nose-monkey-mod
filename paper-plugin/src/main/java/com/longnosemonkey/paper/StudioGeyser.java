package com.longnosemonkey.paper;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.entity.custom.CustomEntityDefinition;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.Identifier;
import java.util.*;
import org.bukkit.plugin.java.JavaPlugin;

final class StudioGeyser {
    static void register(JavaPlugin plugin, Set<String> ids, Map<UUID,String> species) {
        var bus = GeyserApi.api().eventBus();
        var registrar = EventRegistrar.of(plugin);
        var defs = new java.util.concurrent.ConcurrentHashMap<String,CustomEntityDefinition>();
        bus.subscribe(registrar, GeyserDefineEntitiesEvent.class, event -> ids.forEach(id -> {
            var def = CustomEntityDefinition.of(Identifier.of("studio", id));
            event.register(def);
            defs.put(id, def);
        }));
        bus.subscribe(registrar, GeyserDefineResourcePacksEvent.class, event -> event.register(
            ResourcePack.create(PackCodec.path(plugin.getDataFolder().toPath().resolve("studio-geyser.zip")))));
        bus.subscribe(registrar, ServerSpawnEntityEvent.class, event -> {
            String id = species.get(event.uuid());
            var def = id == null ? null : defs.get(id);
            if (def != null && def.registered()) event.definition(def);
        });
    }
}
