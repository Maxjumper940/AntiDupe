package dev.antidupe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class DupeReporter {
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
   private final AntiDupe plugin;
   private final File file;
   private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "AntiDupe-Log"));
   private final Deque<String> recent = new ArrayDeque<>();

   public DupeReporter(AntiDupe plugin) {
      this.plugin = plugin;
      this.file = new File(plugin.getDataFolder(), "dupes.log");
   }

   public void dupe(
      UUID uid,
      ItemStack item,
      Holder firstHolder,
      String firstSlot,
      Holder secondHolder,
      String secondSlot,
      String lastHandler,
      boolean removed,
      String actionNote
   ) {
      String summary = "DUPE " + itemName(item) + " - copy 1: " + firstHolder.describe() + " | copy 2: " + secondHolder.describe();
      List<String> lines = new ArrayList<>();
      lines.add("==== DUPE DETECTED " + LocalDateTime.now().format(TIME) + " ====");
      lines.add("Item:      " + itemName(item) + " x" + item.getAmount() + "  (id " + uid + ")");
      lines.add("Copy 1:    " + firstHolder.describe() + " [" + firstSlot + "]");
      lines.add("Copy 2:    " + secondHolder.describe() + " [" + secondSlot + "]");
      if (lastHandler != null) {
         lines.add("Last player to hold it: " + lastHandler);
      }

      lines.add("Action:    " + (actionNote != null ? actionNote : (removed ? "copy 2 REMOVED" : "logged only (copy 2 re-tagged)")));
      Set<UUID> players = new LinkedHashSet<>();
      if (firstHolder.playerId() != null) {
         players.add(firstHolder.playerId());
      }

      if (secondHolder.playerId() != null) {
         players.add(secondHolder.playerId());
      }

      if (lastHandler != null) {
         Player p = Bukkit.getPlayerExact(lastHandler);
         if (p != null) {
            players.add(p.getUniqueId());
         } else {
            players.add(Bukkit.getOfflinePlayer(lastHandler).getUniqueId());
         }
      }

      this.appendActivity(lines, players);
      this.emit(summary, lines);
   }

   public void illegalStack(ItemStack item, Holder holder, String slot, boolean removed) {
      String summary = "ILLEGAL STACK " + itemName(item) + " x" + item.getAmount() + " (max " + item.getMaxStackSize() + ") in " + holder.describe();
      List<String> lines = new ArrayList<>();
      lines.add("==== ILLEGAL STACK " + LocalDateTime.now().format(TIME) + " ====");
      lines.add("Item:      " + itemName(item) + " x" + item.getAmount() + " (max " + item.getMaxStackSize() + ")");
      lines.add("Where:     " + holder.describe() + " [" + slot + "]");
      lines.add("Action:    " + (removed ? "REMOVED" : "logged only"));
      Set<UUID> players = new LinkedHashSet<>();
      if (holder.playerId() != null) {
         players.add(holder.playerId());
      }

      this.appendActivity(lines, players);
      this.emit(summary, lines);
   }

   private void appendActivity(List<String> lines, Set<UUID> players) {
      for (UUID id : players) {
         String name = Bukkit.getOfflinePlayer(id).getName();
         lines.add("Recent activity of " + name + ":");
         List<String> acts = this.plugin.activity().get(id);
         if (acts.isEmpty()) {
            lines.add("    (none recorded)");
         }

         for (String a : acts) {
            lines.add("    " + a);
         }
      }

      lines.add("");
   }

   private void emit(String summary, List<String> lines) {
      this.plugin.getLogger().warning(summary);
      synchronized (this.recent) {
         this.recent.addFirst(LocalDateTime.now().format(TIME) + " " + summary);

         while (this.recent.size() > 50) {
            this.recent.removeLast();
         }
      }

      if (this.plugin.settings().alertStaff()) {
         String msg = ChatColor.RED + "[AntiDupe] " + ChatColor.YELLOW + summary;

         for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("antidupe.alert")) {
               p.sendMessage(msg);
            }
         }
      }

      this.writer.execute(() -> {
         try {
            this.file.getParentFile().mkdirs();
            Files.write(this.file.toPath(), lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
         } catch (IOException e) {
            this.plugin.getLogger().severe("Could not write dupes.log: " + e.getMessage());
         }
      });
   }

   public List<String> recent(int n) {
      synchronized (this.recent) {
         return this.recent.stream().limit(n).toList();
      }
   }

   public void shutdown() {
      this.writer.shutdown();

      try {
         this.writer.awaitTermination(5L, TimeUnit.SECONDS);
      } catch (InterruptedException ignored) {
         Thread.currentThread().interrupt();
      }
   }

   private static String itemName(ItemStack item) {
      String type = item.getType().name();
      ItemMeta meta = item.getItemMeta();
      return meta != null && meta.hasDisplayName() ? type + " \"" + ChatColor.stripColor(meta.getDisplayName()) + "\"" : type;
   }
}
