package dev.antidupe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Tag;
import org.bukkit.block.BlockState;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * 1.1.0: A uid seen in two places is only a CANDIDATE. A dupe is reported only
 * when one synchronous snapshot (taken confirm-delay-ticks later, after transfers/plugin syncs settle)
 * still finds the same uid in two distinct physical slots at the same time. No history-based alerts.
 */
public final class DupeTracker {
    private final AntiDupe plugin;
    private final ItemIds ids;
    private final Map<UUID, Sighting> registry = new HashMap<>();
    private final Map<UUID, Candidate> pending = new HashMap<>();
    private final Map<UUID, Long> reported = new HashMap<>();

    public DupeTracker(AntiDupe plugin, ItemIds ids) {
        this.plugin = plugin;
        this.ids = ids;
    }

    public void scan(Inventory inv, Holder holder) {
        if (inv == null || holder == null || ignored(holder)) return;
        if (holder.type() == Holder.Type.ENDER_CHEST) {
            // Custom double ender chest open? Then the vanilla ender chest is a stale mirror: scan the real one.
            Player owner = Bukkit.getPlayer(holder.uuid());
            if (owner != null) inv = Holder.effectiveEnderChest(owner);
        }
        Map<UUID, String> seen = new HashMap<>();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType().isAir()) continue;
            Result r = process(item, holder, "slot " + i, seen);
            if (r == Result.REMOVE) inv.setItem(i, null);
            else if (r == Result.CHANGED) inv.setItem(i, item);
        }
    }

    public Result scanStack(ItemStack item, Holder holder, String slot) {
        if (item == null || item.getType().isAir() || holder == null || ignored(holder)) return Result.UNCHANGED;
        return process(item, holder, slot, new HashMap<>());
    }

    private Result process(ItemStack item, Holder holder, String path, Map<UUID, String> seen) {
        Settings s = plugin.settings();
        boolean changed = false;
        if (s.checkIllegalStacks() && item.getAmount() > item.getMaxStackSize()) {
            boolean remove = s.removeDuplicates() && !ids.isExternal(item);
            plugin.reporter().illegalStack(item, holder, path, remove);
            if (remove) return Result.REMOVE;
        }
        if (item.hasItemMeta()) {
            ItemMeta meta = item.getItemMeta();
            if (Tag.SHULKER_BOXES.isTagged(item.getType()) && meta instanceof BlockStateMeta bsm
                    && bsm.hasBlockState() && bsm.getBlockState() instanceof ShulkerBox box) {
                Inventory inner = box.getInventory();
                boolean innerChanged = false;
                for (int i = 0; i < inner.getSize(); i++) {
                    ItemStack n = inner.getItem(i);
                    if (n == null || n.getType().isAir()) continue;
                    Result r = process(n, holder, path + " > shulker slot " + i, seen);
                    if (r == Result.REMOVE) { inner.setItem(i, null); innerChanged = true; }
                    else if (r == Result.CHANGED) { inner.setItem(i, n); innerChanged = true; }
                }
                if (innerChanged) { bsm.setBlockState(box); item.setItemMeta(bsm); changed = true; }
            } else if (meta instanceof BundleMeta bundle && bundle.hasItems()) {
                List<ItemStack> inner = new ArrayList<>(bundle.getItems());
                boolean innerChanged = false;
                for (int i = inner.size() - 1; i >= 0; i--) {
                    Result r = process(inner.get(i), holder, path + " > bundle item " + i, seen);
                    if (r == Result.REMOVE) { inner.remove(i); innerChanged = true; }
                    else if (r == Result.CHANGED) innerChanged = true;
                }
                if (innerChanged) { bundle.setItems(inner); item.setItemMeta(bundle); changed = true; }
            }
        }
        if (!ids.isTracked(item)) return changed ? Result.CHANGED : Result.UNCHANGED;
        UUID uid = ids.get(item);
        long now = System.currentTimeMillis();
        if (uid == null) {
            if (!ids.canTag(item)) return changed ? Result.CHANGED : Result.UNCHANGED;
            uid = ids.assignNew(item);
            if (uid != null) registry.put(uid, new Sighting(holder, path, now, holder.playerName()));
            return Result.CHANGED;
        }
        Sighting last = registry.get(uid);
        String sameScan = seen.putIfAbsent(uid, path);
        String lastPlayer = holder.playerName() != null ? holder.playerName() : (last != null ? last.lastPlayer() : null);
        boolean candidate = sameScan != null
                || (last != null && !last.holder().equals(holder) && last.holder().stillContains(uid, ids));
        if (candidate) {
            Holder otherHolder = sameScan != null ? holder : last.holder();
            String handler = last != null ? last.lastPlayer() : lastPlayer;
            queue(uid, otherHolder, holder, handler);
        }
        registry.put(uid, new Sighting(holder, path, now, lastPlayer));
        return changed ? Result.CHANGED : Result.UNCHANGED;
    }

    private void queue(UUID uid, Holder a, Holder b, String handler) {
        Long prev = reported.get(uid);
        long now = System.currentTimeMillis();
        if (prev != null && now - prev < plugin.settings().repeatAlertMillis()) return;
        if (pending.putIfAbsent(uid, new Candidate(a, b, handler)) != null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> confirm(uid), plugin.settings().confirmDelayTicks());
    }

    /** One synchronous snapshot of every place the uid can be right now. */
    List<Loc> snapshot(UUID uid, Candidate c) {
        List<Loc> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.bypass(p)) continue;
            Holder ph = Holder.player(p);
            if (ignored(ph)) continue;
            if (done.add(ph.key())) {
                walkInv(uid, ph, p.getInventory(), out);
                walk(uid, p.getItemOnCursor(), ph, "cursor", null, -1, out);
            }
            Holder eh = Holder.enderChest(p);
            if (done.add(eh.key())) walkInv(uid, eh, Holder.effectiveEnderChest(p), out);
            Inventory top = p.getOpenInventory().getTopInventory();
            Holder th = Holder.of(top, p);
            if (th != null && (th.type() == Holder.Type.BLOCK || th.type() == Holder.Type.ENTITY) && done.add(th.key())) {
                walkInv(uid, th, top, out);
            }
        }
        for (Holder h : new Holder[]{c.a(), c.b()}) {
            if (h == null || ignored(h) || !done.add(h.key())) continue;
            if (h.type() == Holder.Type.PLAYER || h.type() == Holder.Type.ENDER_CHEST) {
                Player p = Bukkit.getPlayer(h.uuid());
                if (p == null || plugin.bypass(p)) continue;
            }
            Inventory inv = h.liveInventory();
            if (inv != null) walkInv(uid, h, inv, out);
            else walk(uid, h.liveStack(), h, "ground", null, -1, out);
        }
        return out;
    }

    private void confirm(UUID uid) {
        Candidate c = pending.remove(uid);
        if (c == null || !plugin.isEnabled()) return;
        List<Loc> locs = snapshot(uid, c);
        if (locs.size() < 2) return; // normal move / transfer / relog / plugin mirror: not a dupe
        long now = System.currentTimeMillis();
        reported.put(uid, now);
        Loc first = locs.get(0), second = locs.get(1);
        ItemStack sample = second.stack();
        Settings s = plugin.settings();
        if (ids.isExternal(sample)) {
            plugin.reporter().dupe(uid, sample, first.holder(), first.path(), second.holder(), second.path(), c.handler(), false,
                    "logged only - the plugin that owns this item handles the copy");
            return;
        }
        if (second.inv() != null && second.slot() >= 0) {
            ItemStack live = second.inv().getItem(second.slot());
            if (s.removeDuplicates()) {
                plugin.reporter().dupe(uid, sample, first.holder(), first.path(), second.holder(), second.path(), c.handler(), true, null);
                second.inv().setItem(second.slot(), null);
                return;
            }
            plugin.reporter().dupe(uid, sample, first.holder(), first.path(), second.holder(), second.path(), c.handler(), false, null);
            if (live != null && uid.equals(ids.get(live))) {
                UUID copyId = ids.markDuplicate(live, uid);
                second.inv().setItem(second.slot(), live);
                if (copyId != null) registry.put(copyId, new Sighting(second.holder(), second.path(), now, c.handler()));
            }
            return;
        }
        plugin.reporter().dupe(uid, sample, first.holder(), first.path(), second.holder(), second.path(), c.handler(), false,
                "logged only (copy 2 is nested/cursor/ground - not re-tagged)");
    }

    private void walkInv(UUID uid, Holder h, Inventory inv, List<Loc> out) {
        if (inv == null) return;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) walk(uid, contents[i], h, "slot " + i, inv, i, out);
    }

    private void walk(UUID uid, ItemStack item, Holder h, String path, Inventory inv, int slot, List<Loc> out) {
        if (item == null || item.getType().isAir()) return;
        if (uid.equals(ids.get(item))) out.add(new Loc(h, path, inv, slot, item.clone()));
        if (!item.hasItemMeta()) return;
        ItemMeta meta = item.getItemMeta();
        if (Tag.SHULKER_BOXES.isTagged(item.getType()) && meta instanceof BlockStateMeta bsm
                && bsm.hasBlockState() && bsm.getBlockState() instanceof ShulkerBox box) {
            Inventory inner = box.getInventory();
            for (int i = 0; i < inner.getSize(); i++) walk(uid, inner.getItem(i), h, path + " > shulker slot " + i, null, -1, out);
        } else if (meta instanceof BundleMeta bundle && bundle.hasItems()) {
            List<ItemStack> inner = bundle.getItems();
            for (int i = 0; i < inner.size(); i++) walk(uid, inner.get(i), h, path + " > bundle item " + i, null, -1, out);
        }
    }

    public void prune() {
        long cutoff = System.currentTimeMillis() - plugin.settings().registryTtlMillis();
        registry.values().removeIf(x -> x.time() < cutoff);
        long now = System.currentTimeMillis();
        long rep = Math.max(60000L, plugin.settings().repeatAlertMillis());
        reported.values().removeIf(t -> now - t > rep);
    }

    private boolean ignored(Holder holder) {
        String world = holder.worldName();
        return world != null && plugin.settings().ignoreWorlds().contains(world.toLowerCase());
    }

    public int size() { return registry.size(); }

    enum Result { UNCHANGED, CHANGED, REMOVE }

    private record Sighting(Holder holder, String slot, long time, String lastPlayer) {}
    record Candidate(Holder a, Holder b, String handler) {}
    record Loc(Holder holder, String path, Inventory inv, int slot, ItemStack stack) {}
}
