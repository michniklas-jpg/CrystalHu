package de.crystalhunt;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Besondere Belohnungen (Items, Befehle, Titel, Partikel, Coins) und die Mystery Crate. */
final class Rewards {

    private static final class Reward {
        String id;
        String trigger;
        String rarity;
        double chance;
        boolean once;
        String type;
        String message;
        boolean broadcast;
        ConfigurationSection sec;
    }

    private record CrateLoot(String type, int min, int max, String crystal, String material, int weight) {
    }

    private final CrystalHunt plugin;
    private final Random random = new Random();
    private final Map<String, Reward> rewards = new LinkedHashMap<>();
    private final List<CrateLoot> crate = new ArrayList<>();
    private int crateWeight;

    Rewards(CrystalHunt plugin) {
        this.plugin = plugin;
    }

    void reload() {
        rewards.clear();
        crate.clear();
        crateWeight = 0;

        ConfigurationSection rs = plugin.getConfig().getConfigurationSection("rewards");
        if (rs != null) {
            for (String id : rs.getKeys(false)) {
                ConfigurationSection s = rs.getConfigurationSection(id);
                if (s == null || !s.getBoolean("enabled", true)) continue;
                Reward r = new Reward();
                r.id = id;
                r.sec = s;
                r.trigger = s.getString("trigger", "FIND").toUpperCase();
                r.rarity = s.getString("rarity", "ANY").toLowerCase();
                r.chance = Math.max(0, Math.min(100, s.getDouble("chance", 100)));
                r.once = s.getBoolean("once", false) || r.trigger.equals("COLLECTION");
                r.type = s.getString("type", "ITEM").toUpperCase();
                r.message = s.getString("message", "");
                r.broadcast = s.getBoolean("broadcast", false);
                rewards.put(id, r);
            }
        }

        for (Map<?, ?> m : plugin.getConfig().getMapList("mystery-crate.loot")) {
            try {
                String type = String.valueOf(m.get("type")).toUpperCase();
                int weight = m.get("weight") instanceof Number n ? Math.max(1, n.intValue()) : 1;
                int min = m.get("min") instanceof Number n ? n.intValue() : 1;
                int max = m.get("max") instanceof Number n ? n.intValue() : min;
                if (m.get("amount") instanceof Number n) {
                    min = n.intValue();
                    max = n.intValue();
                }
                String crystal = m.get("crystal") == null ? "" : String.valueOf(m.get("crystal")).toLowerCase();
                String material = m.get("material") == null ? "" : String.valueOf(m.get("material"));
                crate.add(new CrateLoot(type, Math.max(1, min), Math.max(Math.max(1, min), max), crystal, material, weight));
                crateWeight += weight;
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Ungültiger Eintrag in mystery-crate.loot übersprungen.");
            }
        }
    }

    String titleText(String id) {
        Reward r = rewards.get(id);
        return r == null ? "" : r.sec.getString("title-text", "");
    }

    String particleName(String id) {
        Reward r = rewards.get(id);
        return r == null ? "" : r.sec.getString("particle", "");
    }

    String displayName(String id) {
        Reward r = rewards.get(id);
        return r == null ? id : r.sec.getString("display-name", id);
    }

    // ------------------------------------------------------------------
    // Auslöser
    // ------------------------------------------------------------------

    void onFind(Player p, PlayerData d, Crystal c) {
        for (Reward r : rewards.values()) {
            if (!r.trigger.equals("FIND")) continue;
            if (!r.rarity.equals("any") && !r.rarity.equals(c.id)) continue;
            if (r.once && d.rewards.contains(r.id)) continue;
            if (random.nextDouble() * 100.0 >= r.chance) continue;
            grant(p, d, r);
        }
    }

    void onCollectionComplete(Player p, PlayerData d) {
        for (Reward r : rewards.values()) {
            if (!r.trigger.equals("COLLECTION")) continue;
            if (d.rewards.contains(r.id)) continue;
            grant(p, d, r);
        }
    }

    private void grant(Player p, PlayerData d, Reward r) {
        boolean ok = true;
        if (r.type.equals("ITEM")) {
            ItemStack item = plugin.items().rewardItem(r.sec.getConfigurationSection("item"), r.id);
            if (item == null) {
                plugin.getLogger().warning("Belohnung '" + r.id + "': ungültiges Item.");
                ok = false;
            } else {
                plugin.items().give(p, item);
            }
        } else if (r.type.equals("COMMAND")) {
            for (String cmd : r.sec.getStringList("commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(cmd, "player", p.getName()));
            }
        } else if (r.type.equals("TITLE")) {
            d.titles.add(r.id);
            if (d.title.isEmpty()) d.title = r.id;
        } else if (r.type.equals("PARTICLE")) {
            d.particles.add(r.id);
            if (d.particle.isEmpty()) d.particle = r.id;
        } else if (r.type.equals("COINS")) {
            d.coins += Math.max(0, r.sec.getLong("amount", 0));
        } else {
            plugin.getLogger().warning("Belohnung '" + r.id + "': unbekannter Typ " + r.type);
            ok = false;
        }
        if (!ok) return;

        d.rewards.add(r.id);
        d.dirty = true;

        String name = r.sec.getString("display-name", r.id);
        if (!r.message.isEmpty()) {
            p.sendMessage(Text.c(plugin.prefix() + Text.fill(r.message, "player", p.getName(), "reward", name)));
        } else {
            plugin.send(p, "reward-received", "reward", name);
        }
        plugin.playSound(p, "ui.toast.challenge_complete", 0.8f, 1.0f);
        if (r.broadcast) {
            Bukkit.getServer().sendMessage(Text.c(plugin.prefix()
                    + Text.fill(plugin.raw("reward-broadcast"), "player", p.getName(), "reward", name)));
        }
    }

    // ------------------------------------------------------------------
    // Mystery Crate
    // ------------------------------------------------------------------

    void openCrate(Player p, PlayerData d) {
        if (crate.isEmpty() || crateWeight <= 0) {
            plugin.send(p, "crate-empty");
            return;
        }
        int pick = random.nextInt(crateWeight);
        CrateLoot chosen = crate.get(0);
        for (CrateLoot l : crate) {
            pick -= l.weight();
            if (pick < 0) {
                chosen = l;
                break;
            }
        }
        int amount = chosen.min() + (chosen.max() > chosen.min() ? random.nextInt(chosen.max() - chosen.min() + 1) : 0);

        String what;
        if (chosen.type().equals("COINS")) {
            d.coins += amount;
            d.dirty = true;
            what = "&6" + Text.num(amount) + " " + plugin.currencyName();
        } else if (chosen.type().equals("CRYSTAL") && plugin.crystal(chosen.crystal()) != null) {
            Crystal c = plugin.crystal(chosen.crystal());
            plugin.items().give(p, plugin.items().crystal(c, amount));
            what = "&e" + amount + "x " + c.colored();
        } else if (chosen.type().equals("ITEM")) {
            Material mat = Material.matchMaterial(chosen.material());
            if (mat == null || mat.isAir()) mat = Material.DIAMOND;
            plugin.items().give(p, new ItemStack(mat, Math.min(amount, mat.getMaxStackSize())));
            what = "&e" + amount + "x " + mat.name().toLowerCase().replace('_', ' ');
        } else {
            d.coins += 100;
            d.dirty = true;
            what = "&6100 " + plugin.currencyName();
        }
        plugin.send(p, "crate-opened", "loot", what);
        plugin.playSound(p, "block.ender_chest.open", 0.8f, 1.2f);
    }
}
