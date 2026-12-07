package dev.antidupe;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class ActivityLog {
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
   private final Map<UUID, Deque<String>> history = new ConcurrentHashMap<>();
   private final IntSupplier limit;

   public ActivityLog(IntSupplier limit) {
      this.limit = limit;
   }

   public void add(Player p, String action) {
      this.add(p, action, p.getLocation());
   }

   public void add(Player p, String action, Location where) {
      String line = LocalTime.now().format(TIME) + " " + action + (where == null ? "" : " @ " + Holder.fmt(where));
      Deque<String> q = this.history.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
      synchronized (q) {
         q.addLast(line);

         while (q.size() > this.limit.getAsInt()) {
            q.removeFirst();
         }
      }
   }

   public List<String> get(UUID player) {
      Deque<String> q = this.history.get(player);
      if (q == null) {
         return List.of();
      }

      synchronized (q) {
         return new ArrayList<>(q);
      }
   }
}
