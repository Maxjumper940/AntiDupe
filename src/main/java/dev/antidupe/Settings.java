/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Material
 *  org.bukkit.NamespacedKey
 *  org.bukkit.configuration.file.FileConfiguration
 */
package dev.antidupe;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.FileConfiguration;

public record Settings(int scanIntervalSeconds, boolean removeDuplicates, boolean checkIllegalStacks, Set<Material> trackOnly, Set<Material> ignore, boolean retagCreativeClones, int activityHistory, long registryTtlMillis, boolean alertStaff, Set<String> ignoreWorlds, boolean tagCustomItems, List<NamespacedKey> externalIdKeys, int confirmDelayTicks, long repeatAlertMillis) {
    public static Settings load(FileConfiguration c, Logger log) {
        HashSet<String> worlds = new HashSet<String>();
        for (String w : c.getStringList("ignore-worlds")) {
            worlds.add(w.toLowerCase());
        }
        ArrayList<NamespacedKey> keys = new ArrayList<NamespacedKey>();
        for (String k : c.getStringList("external-id-keys")) {
            NamespacedKey key = NamespacedKey.fromString((String)k.toLowerCase());
            if (key == null) {
                log.warning("Bad key in external-id-keys: " + k);
                continue;
            }
            keys.add(key);
        }
        return new Settings(Math.max(1, c.getInt("scan-interval-seconds", 10)), "REMOVE".equalsIgnoreCase(c.getString("action", "LOG")), c.getBoolean("check-illegal-stacks", true), Settings.materials(c.getStringList("track-only"), log), Settings.materials(c.getStringList("ignore"), log), c.getBoolean("retag-creative-clones", true), Math.max(1, c.getInt("activity-history", 20)), Math.max(1L, c.getLong("registry-ttl-hours", 24L)) * 3600000L, c.getBoolean("alert-staff", true), worlds, c.getBoolean("tag-custom-items", false), keys, Math.max(1, c.getInt("confirm-delay-ticks", 60)), Math.max(0L, c.getLong("repeat-alert-minutes", 30L)) * 60000L);
    }

    private static Set<Material> materials(List<String> names, Logger log) {
        EnumSet<Material> set = EnumSet.noneOf(Material.class);
        for (String name : names) {
            Material m = Material.matchMaterial((String)name);
            if (m == null) {
                log.warning("Unknown material in config: " + name);
                continue;
            }
            set.add(m);
        }
        return set;
    }
}

