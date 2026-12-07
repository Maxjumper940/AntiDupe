package dev.antidupe;

import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public final class ItemIds {
   private final NamespacedKey uidKey;
   private final NamespacedKey dupeOfKey;
   private final Supplier<Settings> settings;

   public ItemIds(AntiDupe plugin) {
      this.uidKey = new NamespacedKey(plugin, "uid");
      this.dupeOfKey = new NamespacedKey(plugin, "dupe_of");
      this.settings = plugin::settings;
   }

   public boolean isTracked(ItemStack item) {
      if (item != null && !item.getType().isAir() && item.getMaxStackSize() == 1) {
         Settings s = this.settings.get();
         return s.ignore().contains(item.getType()) ? false : s.trackOnly().isEmpty() || s.trackOnly().contains(item.getType());
      } else {
         return false;
      }
   }

   public UUID get(ItemStack item) {
      if (item != null && item.hasItemMeta()) {
         PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
         UUID own = parse(pdc, this.uidKey);
         if (own != null) {
            return own;
         }

         for (NamespacedKey key : this.settings.get().externalIdKeys()) {
            UUID ext = parse(pdc, key);
            if (ext != null) {
               return ext;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   public boolean isExternal(ItemStack item) {
      if (item != null && item.hasItemMeta()) {
         PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
         return parse(pdc, this.uidKey) == null && this.get(item) != null;
      } else {
         return false;
      }
   }

   public boolean canTag(ItemStack item) {
      if (!this.settings.get().tagCustomItems() && item.hasItemMeta()) {
         for (NamespacedKey key : item.getItemMeta().getPersistentDataContainer().getKeys()) {
            if (!key.getNamespace().equals(this.uidKey.getNamespace())) {
               return false;
            }
         }

         return true;
      } else {
         return true;
      }
   }

   public boolean strip(ItemStack item) {
      if (item != null && item.hasItemMeta()) {
         ItemMeta meta = item.getItemMeta();
         PersistentDataContainer pdc = meta.getPersistentDataContainer();
         if (!pdc.has(this.uidKey) && !pdc.has(this.dupeOfKey)) {
            return false;
         }

         pdc.remove(this.uidKey);
         pdc.remove(this.dupeOfKey);
         item.setItemMeta(meta);
         return true;
      } else {
         return false;
      }
   }

   private static UUID parse(PersistentDataContainer pdc, NamespacedKey key) {
      String raw = (String)pdc.get(key, PersistentDataType.STRING);
      if (raw == null) {
         return null;
      }

      try {
         return UUID.fromString(raw);
      } catch (IllegalArgumentException e) {
         return null;
      }
   }

   public UUID assignNew(ItemStack item) {
      UUID uid = UUID.randomUUID();
      ItemMeta meta = item.getItemMeta();
      if (meta == null) {
         return null;
      }

      meta.getPersistentDataContainer().set(this.uidKey, PersistentDataType.STRING, uid.toString());
      item.setItemMeta(meta);
      return uid;
   }

   public UUID markDuplicate(ItemStack item, UUID original) {
      ItemMeta meta = item.getItemMeta();
      if (meta == null) {
         return null;
      }

      meta.getPersistentDataContainer().set(this.dupeOfKey, PersistentDataType.STRING, original.toString());
      item.setItemMeta(meta);
      return this.assignNew(item);
   }

   public String dupeOf(ItemStack item) {
      return item != null && item.hasItemMeta() ? (String)item.getItemMeta().getPersistentDataContainer().get(this.dupeOfKey, PersistentDataType.STRING) : null;
   }

   public boolean contains(Inventory inv, UUID uid) {
      if (inv == null) {
         return false;
      }

      for (ItemStack item : inv.getContents()) {
         if (this.containsDeep(item, uid)) {
            return true;
         }
      }

      return false;
   }

   public boolean containsDeep(ItemStack item, UUID uid) {
      if (item == null || item.getType().isAir()) {
         return false;
      } else if (uid.equals(this.get(item))) {
         return true;
      } else if (!item.hasItemMeta()) {
         return false;
      } else {
         ItemMeta meta = item.getItemMeta();
         if (Tag.SHULKER_BOXES.isTagged(item.getType())
            && meta instanceof BlockStateMeta bsm
            && bsm.hasBlockState()
            && bsm.getBlockState() instanceof ShulkerBox box) {
            return this.contains(box.getInventory(), uid);
         } else {
            if (meta instanceof BundleMeta bundle) {
               for (ItemStack inner : bundle.getItems()) {
                  if (this.containsDeep(inner, uid)) {
                     return true;
                  }
               }
            }

            return false;
         }
      }
   }
}
