package mutestudio.mutestudio.model;

import java.util.UUID;

public final class ModelPlayer {
    private final UUID uuid;
    private String name;
    private String pendingReturn;
    private String pendingInventory;
    private boolean dirty;

    public ModelPlayer(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        if (name != null && !name.equals(this.name)) {
            this.name = name;
            dirty = true;
        }
    }

    public String pendingReturn() {
        return pendingReturn;
    }

    public void pendingReturn(String value) {
        pendingReturn = value;
        dirty = true;
    }

    public String pendingInventory() {
        return pendingInventory;
    }

    public void pendingInventory(String value) {
        pendingInventory = value;
        dirty = true;
    }

    public boolean dirty() {
        return dirty;
    }

    public void markDirty() {
        dirty = true;
    }

    public void clean() {
        dirty = false;
    }

    public ModelPlayer copy() {
        ModelPlayer c = new ModelPlayer(uuid, name);
        c.pendingReturn = pendingReturn;
        c.pendingInventory = pendingInventory;
        return c;
    }
}
