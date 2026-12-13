package top.luotiany1.mcqq.crossplay;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/** Server-owned identities over spawnable Bukkit carriers. No client SDK required. */
public final class GalEntities implements Listener {
    private static final String PREFIX = "mastergal.entity.";
    private final Map<String, Definition> definitions = new LinkedHashMap<>();

    private static final class Definition {
        final Plugin owner;
        final EntityType carrier;
        final Consumer<Entity> init;

        Definition(Plugin owner, EntityType carrier, Consumer<Entity> init) {
            this.owner = owner;
            this.carrier = carrier;
            this.init = init;
        }
    }

    public void register(Plugin owner, String id, EntityType carrier, Consumer<Entity> init) {
        if (!Bukkit.isPrimaryThread() || !GalPacket.validAction(id)
                || !id.startsWith(owner.getName().toLowerCase(Locale.ROOT) + ":")
                || !carrier.isSpawnable() || definitions.containsKey(id)) {
            throw new IllegalArgumentException("Invalid or duplicate entity " + id);
        }
        definitions.put(id, new Definition(owner, carrier, Objects.requireNonNull(init)));
    }

    public Entity spawn(String id, Location where) {
        Definition def = definitions.get(id);
        if (!Bukkit.isPrimaryThread() || def == null || !def.owner.isEnabled() || where.getWorld() == null)
            throw new IllegalStateException("Entity unavailable: " + id);
        Entity entity = where.getWorld().spawnEntity(where, def.carrier);
        try {
            if (!entity.isValid() || !entity.addScoreboardTag(PREFIX + id))
                throw new IllegalStateException("Spawn cancelled or entity tag rejected");
            def.init.accept(entity);
            return entity;
        } catch (RuntimeException | Error failure) {
            entity.remove();
            throw failure;
        }
    }

    public Optional<String> identify(Entity entity) {
        for (String tag : entity.getScoreboardTags()) if (tag.startsWith(PREFIX)) {
            String id = tag.substring(PREFIX.length());
            Definition def = definitions.get(id);
            if (def != null && def.carrier == entity.getType()) return Optional.of(id);
        }
        return Optional.empty();
    }

    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        definitions.values().removeIf(def -> def.owner == event.getPlugin());
    }
}
