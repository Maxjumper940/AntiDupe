package dev.antidupe;

import java.lang.reflect.Field;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class Holder {
    /** Optional: class name of another plugin's custom ender chest GUI holder (set via config "extended-enderchest-holder"). Empty = off. */
    static volatile String EXTENDED_EC_HOLDER = "";

    private final Type type;
    private final String key;
    private final String label;
    private final UUID uuid;
    private final String world;
    private final int x, y, z;

    private Holder(Type type, String key, String label, UUID uuid, String world, int x, int y, int z) {
        this.type = type; this.key = key; this.label = label; this.uuid = uuid;
        this.world = world; this.x = x; this.y = y; this.z = z;
    }

    public static Holder player(Player p) {
        return new Holder(Type.PLAYER, "P:" + p.getUniqueId(), p.getName() + "'s inventory", p.getUniqueId(), null, 0, 0, 0);
    }

    public static Holder enderChest(Player p) {
        return enderChest(p.getUniqueId(), p.getName());
    }

    public static Holder enderChest(UUID id, String name) {
        if (name == null) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
            name = op.getName() == null ? id.toString() : op.getName();
        }
        return new Holder(Type.ENDER_CHEST, "E:" + id, name + "'s ender chest", id, null, 0, 0, 0);
    }

    public static Holder block(Location loc, String what) {
        String w = loc.getWorld() == null ? "?" : loc.getWorld().getName();
        int bx = loc.getBlockX(), by = loc.getBlockY(), bz = loc.getBlockZ();
        return new Holder(Type.BLOCK, "B:" + w + ":" + bx + ":" + by + ":" + bz, what, null, w, bx, by, bz);
    }

    public static Holder entity(Entity e) {
        String what = e instanceof Item ? "dropped item" : e.getType().name().toLowerCase();
        return new Holder(Type.ENTITY, "N:" + e.getUniqueId(), what, e.getUniqueId(), null, 0, 0, 0);
    }

    /** Owner of a custom extended ender chest GUI, or null when the holder is something else. */
    static UUID customEnderChestOwner(InventoryHolder h) {
        if (h == null || EXTENDED_EC_HOLDER.isEmpty() || !EXTENDED_EC_HOLDER.equals(h.getClass().getName())) return null;
        try {
            Field f = h.getClass().getDeclaredField("owner");
            f.setAccessible(true);
            Object o = f.get(h);
            return o instanceof UUID u ? u : null;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** The inventory that really holds this player's ender chest right now. */
    public static Inventory effectiveEnderChest(Player owner) {
        UUID id = owner.getUniqueId();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Inventory top = viewer.getOpenInventory().getTopInventory();
            if (top != null && id.equals(customEnderChestOwner(top.getHolder(false)))) {
                return top;
            }
        }
        return owner.getEnderChest();
    }

    public static Holder of(Inventory inv, Player viewer) {
        if (inv == null) return null;
        InventoryHolder h = inv.getHolder(false);
        UUID customOwner = customEnderChestOwner(h);
        if (customOwner != null) {
            Player p = Bukkit.getPlayer(customOwner);
            return enderChest(customOwner, p == null ? null : p.getName());
        }
        if (inv.getType() == InventoryType.ENDER_CHEST) {
            return enderChest(h instanceof Player owner ? owner : viewer);
        }
        if (h instanceof Player p) {
            // Only the real player inventory counts; plugin GUIs owned by a player are virtual views.
            return inv.getType() == InventoryType.PLAYER ? player(p) : null;
        }
        if (h instanceof DoubleChest dc && dc.getLeftSide(false) instanceof Chest left) {
            return block(left.getLocation(), "double chest");
        }
        if (h instanceof BlockState bs && bs instanceof Container) {
            return block(bs.getLocation(), bs.getType().name().toLowerCase());
        }
        if (h instanceof Entity e) {
            return entity(e);
        }
        return null;
    }

    Type type() { return type; }
    UUID uuid() { return uuid; }

    /** Live inventory for this holder (null for dropped items / frames / unloaded blocks). */
    Inventory liveInventory() {
        switch (type) {
            case PLAYER: { Player p = Bukkit.getPlayer(uuid); return p == null ? null : p.getInventory(); }
            case ENDER_CHEST: { Player p = Bukkit.getPlayer(uuid); return p == null ? null : effectiveEnderChest(p); }
            case BLOCK: {
                World w = Bukkit.getWorld(world);
                if (w == null || !w.isChunkLoaded(x >> 4, z >> 4)) return null;
                BlockState state = w.getBlockAt(x, y, z).getState(false);
                return state instanceof Container c ? c.getInventory() : null;
            }
            case ENTITY: {
                Entity e = Bukkit.getEntity(uuid);
                if (e == null || !e.isValid() || e instanceof Item || e instanceof ItemFrame) return null;
                return e instanceof InventoryHolder ih ? ih.getInventory() : null;
            }
        }
        return null;
    }

    /** Live single stack for dropped items / item frames. */
    ItemStack liveStack() {
        if (type != Type.ENTITY) return null;
        Entity e = Bukkit.getEntity(uuid);
        if (e == null || !e.isValid()) return null;
        if (e instanceof Item it) return it.getItemStack();
        if (e instanceof ItemFrame f) return f.getItem();
        return null;
    }

    public boolean stillContains(UUID uid, ItemIds ids) {
        if (type == Type.PLAYER) {
            Player p = Bukkit.getPlayer(uuid);
            return p != null && (ids.contains(p.getInventory(), uid) || ids.containsDeep(p.getItemOnCursor(), uid));
        }
        Inventory inv = liveInventory();
        if (inv != null) return ids.contains(inv, uid);
        ItemStack st = liveStack();
        return st != null && ids.containsDeep(st, uid);
    }

    public String describe() {
        Location loc = currentLocation();
        return loc == null ? label : label + " @ " + fmt(loc);
    }

    public Location currentLocation() {
        switch (type) {
            case PLAYER: case ENDER_CHEST: { Player p = Bukkit.getPlayer(uuid); return p == null ? null : p.getLocation(); }
            case BLOCK: { World w = Bukkit.getWorld(world); return w == null ? null : new Location(w, x, y, z); }
            case ENTITY: { Entity e = Bukkit.getEntity(uuid); return e == null ? null : e.getLocation(); }
        }
        return null;
    }

    public String worldName() {
        if (type == Type.BLOCK) return world;
        Location loc = currentLocation();
        return loc == null || loc.getWorld() == null ? null : loc.getWorld().getName();
    }

    public String playerName() {
        if (type != Type.PLAYER && type != Type.ENDER_CHEST) return null;
        return Bukkit.getOfflinePlayer(uuid).getName();
    }

    public UUID playerId() {
        return type == Type.PLAYER || type == Type.ENDER_CHEST ? uuid : null;
    }

    public static String fmt(Location l) {
        return (l.getWorld() == null ? "?" : l.getWorld().getName()) + " " + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ();
    }

    @Override public boolean equals(Object o) { return o instanceof Holder h && h.key.equals(key); }
    @Override public int hashCode() { return key.hashCode(); }
    String key() { return key; }

    public enum Type { PLAYER, ENDER_CHEST, BLOCK, ENTITY }
}
