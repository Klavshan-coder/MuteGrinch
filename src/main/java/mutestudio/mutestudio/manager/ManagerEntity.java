package mutestudio.mutestudio.manager;

import mutestudio.mutestudio.util.Util;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ManagerEntity {
    private final Set<UUID> tracked = ConcurrentHashMap.newKeySet();

    public void track(Entity entity, String tag) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(Util.TEMP, PersistentDataType.STRING, tag);
        tracked.add(entity.getUniqueId());
    }

    public void untrack(UUID id) {
        tracked.remove(id);
    }

    public boolean isTracked(UUID id) {
        return tracked.contains(id);
    }

    public static boolean isTemp(Entity entity) {
        return entity.getPersistentDataContainer().has(Util.TEMP, PersistentDataType.STRING);
    }

    public static String tag(Entity entity) {
        return entity.getPersistentDataContainer().get(Util.TEMP, PersistentDataType.STRING);
    }

    public void remove(UUID id) {
        tracked.remove(id);
        Entity e = Bukkit.getEntity(id);
        if (e != null) {
            e.remove();
        }
    }

    public void removeAll() {
        for (UUID id : Set.copyOf(tracked)) {
            remove(id);
        }
        tracked.clear();
    }
}
