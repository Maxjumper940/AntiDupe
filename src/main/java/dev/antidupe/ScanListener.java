package dev.antidupe;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

public final class ScanListener implements Listener {
   private final AntiDupe plugin;

   public ScanListener(AntiDupe plugin) {
      this.plugin = plugin;
   }

   private ActivityLog activity() {
      return this.plugin.activity();
   }

   private void later(Runnable r) {
      Bukkit.getScheduler().runTask(this.plugin, r);
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onJoin(PlayerJoinEvent e) {
      Player p = e.getPlayer();
      this.activity().add(p, "JOIN");
      this.later(() -> this.plugin.scanPlayer(p));
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onQuit(PlayerQuitEvent e) {
      Player p = e.getPlayer();
      this.activity().add(p, "QUIT");
      this.plugin.scanPlayer(p);
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onKick(PlayerKickEvent e) {
      this.activity().add(e.getPlayer(), "KICKED: " + e.getReason());
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onDeath(PlayerDeathEvent e) {
      this.activity().add(e.getEntity(), "DIED (" + e.getDrops().size() + " stacks dropped)");
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onPortal(PlayerPortalEvent e) {
      this.activity().add(e.getPlayer(), "PORTAL " + e.getCause() + " -> " + (e.getTo() == null ? "?" : Holder.fmt(e.getTo())), e.getFrom());
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onWorldChange(PlayerChangedWorldEvent e) {
      this.activity().add(e.getPlayer(), "CHANGED WORLD from " + e.getFrom().getName());
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onOpen(InventoryOpenEvent e) {
      if (e.getPlayer() instanceof Player p && !this.plugin.bypass(p)) {
         Inventory top = e.getInventory();
         Holder h = Holder.of(top, p);
         this.activity().add(p, "OPEN " + top.getType(), where(top, p));
         if (h != null && top.getType() != InventoryType.PLAYER && top.getType() != InventoryType.CRAFTING) {
            this.plugin.tracker().scan(top, h);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onClose(InventoryCloseEvent e) {
      if (e.getPlayer() instanceof Player p && !this.plugin.bypass(p)) {
         Inventory top = e.getInventory();
         if (top.getType() != InventoryType.CRAFTING) {
            this.activity().add(p, "CLOSE " + top.getType(), where(top, p));
         }

         this.later(() -> {
            Holder h = Holder.of(top, p);
            if (h != null && top.getType() != InventoryType.PLAYER && top.getType() != InventoryType.CRAFTING) {
               this.plugin.tracker().scan(top, h);
            }

            if (p.isOnline()) {
               this.plugin.scanPlayer(p);
            }
         });
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onCreative(InventoryCreativeEvent e) {
      if (this.plugin.settings().retagCreativeClones()) {
         if (e.getWhoClicked() instanceof Player p && p.getGameMode() == GameMode.CREATIVE) {
            ItemStack cursor = e.getCursor();
            if (this.plugin.ids().isTracked(cursor) && this.plugin.ids().get(cursor) != null && !this.plugin.ids().isExternal(cursor)) {
               this.plugin.ids().assignNew(cursor);
               e.setCursor(cursor);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onDrop(PlayerDropItemEvent e) {
      Player p = e.getPlayer();
      Item drop = e.getItemDrop();
      this.activity().add(p, "DROP " + drop.getItemStack().getType() + " x" + drop.getItemStack().getAmount());
      if (!this.plugin.bypass(p)) {
         this.checkEntity(drop);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onItemSpawn(ItemSpawnEvent e) {
      this.checkEntity(e.getEntity());
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onPickup(EntityPickupItemEvent e) {
      if (e.getEntity() instanceof Player p) {
         ItemStack var4 = e.getItem().getItemStack();
         this.activity().add(p, "PICKUP " + var4.getType() + " x" + var4.getAmount());
         if (!this.plugin.bypass(p)) {
            this.later(() -> {
               if (p.isOnline()) {
                  this.plugin.scanPlayer(p);
               }
            });
         }
      }
   }

   private void checkEntity(Item entity) {
      ItemStack stack = entity.getItemStack();
      DupeTracker.Result r = this.plugin.tracker().scanStack(stack, Holder.entity(entity), "ground");
      if (r == DupeTracker.Result.REMOVE) {
         entity.remove();
      } else if (r == DupeTracker.Result.CHANGED) {
         entity.setItemStack(stack);
      }
   }

   private static Location where(Inventory inv, Player p) {
      Location l = inv.getLocation();
      return l != null ? l : p.getLocation();
   }
}
