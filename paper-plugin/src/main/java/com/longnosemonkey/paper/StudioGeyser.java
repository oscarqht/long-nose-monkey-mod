package com.longnosemonkey.paper;

import com.longnosemonkey.paper.StudioService.ViewState;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.entity.property.type.GeyserIntEntityProperty;
import org.geysermc.geyser.api.entity.type.GeyserEntity;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntityPropertiesEvent;
import java.util.concurrent.ConcurrentHashMap;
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
    private record Properties(GeyserIntEntityProperty action, GeyserIntEntityProperty sequence,
                              GeyserIntEntityProperty elapsed, GeyserIntEntityProperty movement,
                              GeyserIntEntityProperty phase, GeyserIntEntityProperty airborne,
                              GeyserIntEntityProperty baby, GeyserIntEntityProperty collar) {
        void apply(GeyserEntity entity, ViewState state) {
            if (state == null) return;
            entity.updateProperty(baby, state.baby() ? 1 : 0);
            entity.updateProperty(collar, state.collar());
            var s = state.playback();
            if (s == null) return;
            entity.updateProperty(action, s.action());
            entity.updateProperty(sequence, s.sequence());
            entity.updateProperty(elapsed, s.elapsed());
            entity.updateProperty(movement, s.movement());
            entity.updateProperty(phase, s.phase());
            entity.updateProperty(airborne, s.airborne() ? 1 : 0);
        }
    }

    @SuppressWarnings("removal") // Geyser runs asynchronous entity lookups on the viewer's session thread.
    static StudioService.Publisher register(JavaPlugin plugin, List<java.nio.file.Path> packs, Set<String> ids, Map<UUID,String> species, Map<UUID,ViewState> states) {
        var bus = GeyserApi.api().eventBus();
        var registrar = EventRegistrar.of(plugin);
        var defs = new ConcurrentHashMap<String, CustomEntityDefinition>();
        var properties = new ConcurrentHashMap<String, Properties>();
        bus.subscribe(registrar, GeyserDefineEntityPropertiesEvent.class, event -> ids.forEach(id -> {
            var type = Identifier.of("studio", id);
            properties.put(id, new Properties(
                event.registerIntegerProperty(type, Identifier.of("studio", "action"), 0, 32, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "action_sequence"), 0, 65535, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "action_ticks"), 0, 2400, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "movement_state"), 0, 7, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "health_phase"), 0, 4, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "airborne"), 0, 1, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "baby_model"), 0, 1, 0),
                event.registerIntegerProperty(type, Identifier.of("studio", "collar"), 0, 16, 0)));
        }));
        bus.subscribe(registrar, GeyserDefineEntitiesEvent.class, event -> ids.forEach(id -> {
            var def = CustomEntityDefinition.of(Identifier.of("studio", id));
            event.register(def);
            defs.put(id, def);
        }));
        bus.subscribe(registrar, GeyserDefineResourcePacksEvent.class, event -> {
            for (var path : packs) {
                try {
                    event.register(ResourcePack.create(PackCodec.path(path)));
                } catch (Exception e) {
                    plugin.getLogger().warning("Cannot register Studio resource pack " + path + ": " + e);
                }
            }
        });
        bus.subscribe(registrar, ServerSpawnEntityEvent.class, event -> {
            String id = species.get(event.uuid());
            var def = id == null ? null : defs.get(id);
            if (def == null || !def.registered()) return;
            event.definition(def);
            var props = properties.get(id);
            UUID uuid = event.uuid();
            if (props != null) event.preSpawnConsumer(entity -> props.apply(entity, states.get(uuid)));
        });
        return (uuid, javaId, next) -> {
            if (next.equals(states.put(uuid, next))) return;
            String id = species.get(uuid);
            if (id == null) return;
            var props = properties.get(id);
            var def = defs.get(id);
            if (props == null || def == null) return;
            for (var viewer : GeyserApi.api().onlineConnections()) {
                viewer.entities().entityByJavaId(javaId).thenAccept(entity -> {
                    // Read the latest immutable snapshot: a late callback cannot rewind or revive an action.
                    if (entity != null && entity.definition() == def) props.apply(entity, states.get(uuid));
                });
            }
        };
    }
}
