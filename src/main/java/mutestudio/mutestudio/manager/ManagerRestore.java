package mutestudio.mutestudio.manager;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.model.ModelPlayer;
import mutestudio.mutestudio.util.Util;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.Base64;

public final class ManagerRestore {
    private final MuteGrinch plugin;

    public ManagerRestore(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    public void capture(Player player, boolean withInventory) {
        ModelPlayer data = plugin.data().get(player);
        if (data.pendingReturn() == null) {
            data.pendingReturn(Util.serialize(player.getLocation()));
        }
        if (withInventory && data.pendingInventory() == null) {
            ItemStack[] contents = player.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) {
                if (contents[i] == null) {
                    contents[i] = ItemStack.empty();
                }
            }
            byte[] bytes = ItemStack.serializeItemsAsBytes(contents);
            String encoded = Base64.getEncoder().encodeToString(bytes)
                    + "|" + player.getLevel()
                    + "|" + player.getExp()
                    + "|" + player.getFoodLevel()
                    + "|" + player.getHealth()
                    + "|" + player.getGameMode().name();
            data.pendingInventory(encoded);
            player.getInventory().clear();
            player.setLevel(0);
            player.setExp(0);
        }
        plugin.data().save(data);
    }

    public boolean hasPending(Player player) {
        ModelPlayer data = plugin.data().get(player);
        return data.pendingReturn() != null || data.pendingInventory() != null;
    }

    public Location pendingLocation(Player player) {
        return Util.deserialize(plugin.data().get(player).pendingReturn());
    }

    public void restore(Player player, boolean teleport) {
        ModelPlayer data = plugin.data().get(player);
        String inv = data.pendingInventory();
        if (inv != null) {
            try {
                String[] parts = inv.split("\\|");
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(parts[0]));
                player.getInventory().clear();
                ItemStack[] sized = new ItemStack[player.getInventory().getSize()];
                System.arraycopy(items, 0, sized, 0, Math.min(items.length, sized.length));
                player.getInventory().setContents(sized);
                if (parts.length >= 6) {
                    player.setLevel(Integer.parseInt(parts[1]));
                    player.setExp(Float.parseFloat(parts[2]));
                    player.setFoodLevel(Integer.parseInt(parts[3]));
                    double max = player.getAttribute(Attribute.MAX_HEALTH) == null ? 20
                            : player.getAttribute(Attribute.MAX_HEALTH).getValue();
                    player.setHealth(Math.max(1, Math.min(max, Double.parseDouble(parts[4]))));
                    player.setGameMode(GameMode.valueOf(parts[5]));
                }
                for (PotionEffect effect : player.getActivePotionEffects()) {
                    player.removePotionEffect(effect.getType());
                }
            } catch (Exception e) {
                plugin.getLogger().severe("Не удалось восстановить инвентарь " + player.getName() + ": " + e.getMessage()
                        + " — данные сохранены, обратитесь к администратору.");
                return;
            }
            data.pendingInventory(null);
        }
        if (teleport && data.pendingReturn() != null) {
            Location loc = Util.deserialize(data.pendingReturn());
            if (loc == null) {
                loc = player.getWorld().getSpawnLocation();
            }
            player.teleport(loc);
        }
        player.setFireTicks(0);
        player.setFallDistance(0);
        data.pendingReturn(null);
        plugin.data().save(data);
    }
}
