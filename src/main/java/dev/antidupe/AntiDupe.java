package dev.antidupe;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class AntiDupe extends JavaPlugin {
   private Settings settings;
   private ItemIds ids;
   private DupeTracker tracker;
   private DupeReporter reporter;
   private ActivityLog activity;
   private BukkitTask scanTask;

   public void onEnable() {
      this.saveDefaultConfig();
      this.settings = Settings.load(this.getConfig(), this.getLogger());
      Holder.EXTENDED_EC_HOLDER = this.getConfig().getString("extended-enderchest-holder", "");
      this.ids = new ItemIds(this);
      this.activity = new ActivityLog(() -> this.settings.activityHistory());
      this.reporter = new DupeReporter(this);
      this.tracker = new DupeTracker(this, this.ids);
      this.getServer().getPluginManager().registerEvents(new ScanListener(this), this);
      this.startTasks();
      this.getLogger().info("AntiDupe enabled. Dupes are logged to " + this.getDataFolder().getName() + "/dupes.log");
   }

   public void onDisable() {
      if (this.reporter != null) {
         this.reporter.shutdown();
      }
   }

   private void startTasks() {
      if (this.scanTask != null) {
         this.scanTask.cancel();
      }

      long period = this.settings.scanIntervalSeconds() * 20L;
      this.scanTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
         for (Player p : Bukkit.getOnlinePlayers()) {
            this.scanPlayer(p);
         }

         this.tracker.prune();
      }, period, period);
   }

   public void scanPlayer(Player p) {
      if (!this.bypass(p)) {
         this.tracker.scan(p.getInventory(), Holder.player(p));
         this.tracker.scan(p.getEnderChest(), Holder.enderChest(p));
      }
   }

   public boolean bypass(Player var1) {
      return var1.isOp() ? true : var1.hasPermission("antidupe.bypass");
   }

   public Settings settings() {
      return this.settings;
   }

   public ItemIds ids() {
      return this.ids;
   }

   public DupeTracker tracker() {
      return this.tracker;
   }

   public DupeReporter reporter() {
      return this.reporter;
   }

   public ActivityLog activity() {
      return this.activity;
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      String sub = args.length == 0 ? "help" : args[0].toLowerCase();
      switch (sub) {
         case "reload":
            this.reloadConfig();
            this.settings = Settings.load(this.getConfig(), this.getLogger());
      Holder.EXTENDED_EC_HOLDER = this.getConfig().getString("extended-enderchest-holder", "");
            this.startTasks();
            sender.sendMessage(ChatColor.GREEN + "AntiDupe reloaded.");
            break;
         case "scan":
            List<Player> targets = new ArrayList<>();
            if (args.length > 1) {
               Player t = Bukkit.getPlayerExact(args[1]);
               if (t == null) {
                  sender.sendMessage(ChatColor.RED + "Player not online.");
                  return true;
               }

               targets.add(t);
            } else {
               targets.addAll(Bukkit.getOnlinePlayers());
            }

            targets.forEach(this::scanPlayer);
            sender.sendMessage(ChatColor.GREEN + "Scanned " + targets.size() + " player(s). Tracking " + this.tracker.size() + " items.");
            break;
         case "recent":
            int n = 10;
            if (args.length > 1) {
               try {
                  n = Integer.parseInt(args[1]);
               } catch (NumberFormatException var13) {
               }
            }

            List<String> list = this.reporter.recent(n);
            if (list.isEmpty()) {
               sender.sendMessage(ChatColor.GREEN + "No dupes detected since startup.");
            }

            list.forEach(l -> sender.sendMessage(ChatColor.YELLOW + l));
            sender.sendMessage(ChatColor.GRAY + "Full details: plugins/AntiDupe/dupes.log");
            break;
         case "activity":
            if (args.length < 2) {
               sender.sendMessage(ChatColor.RED + "/antidupe activity <player>");
               return true;
            }

            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            List<String> acts = this.activity.get(target.getUniqueId());
            sender.sendMessage(ChatColor.GOLD + "Recent activity of " + args[1] + ":");
            if (acts.isEmpty()) {
               sender.sendMessage(ChatColor.GRAY + "  (none recorded)");
            }

            acts.forEach(a -> sender.sendMessage(ChatColor.GRAY + "  " + a));
            break;
         case "untag":
            if (!(sender instanceof Player p)) {
               sender.sendMessage(ChatColor.RED + "Players only.");
               return true;
            }

            int removed = 0;
            PlayerInventory inv = p.getInventory();

            for (int i = 0; i < inv.getSize(); i++) {
               ItemStack item = inv.getItem(i);
               if (this.ids.strip(item)) {
                  inv.setItem(i, item);
                  removed++;
               }
            }

            sender.sendMessage(
               ChatColor.GREEN
                  + "Removed AntiDupe tags from "
                  + removed
                  + " item(s). "
                  + ChatColor.GRAY
                  + "Save your kit now, before the next scan re-tags them (stand in an ignored world to keep them clean)."
            );
            break;
         default:
            sender.sendMessage(ChatColor.GOLD + "AntiDupe commands:");
            sender.sendMessage(ChatColor.YELLOW + "/antidupe scan [player]" + ChatColor.GRAY + " - scan now");
            sender.sendMessage(ChatColor.YELLOW + "/antidupe recent [n]" + ChatColor.GRAY + " - last detected dupes");
            sender.sendMessage(ChatColor.YELLOW + "/antidupe activity <player>" + ChatColor.GRAY + " - what a player did recently");
            sender.sendMessage(ChatColor.YELLOW + "/antidupe untag" + ChatColor.GRAY + " - strip tags from your inventory (before saving a kit)");
            sender.sendMessage(ChatColor.YELLOW + "/antidupe reload" + ChatColor.GRAY + " - reload config");
      }

      return true;
   }

   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      return args.length == 1
         ? List.of("scan", "recent", "activity", "untag", "reload").stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList()
         : null;
   }
}
