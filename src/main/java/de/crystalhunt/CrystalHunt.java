package de.crystalhunt;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * CrystalHunt - Kristalle beim Erzabbau finden, sammeln, verkaufen und upgraden.
 *
 * Performance: Es gibt nur einen einzigen Timer (Speichern, Standard alle 5 Minuten). Der Erzabbau prüft
 * zuerst per Map-Zugriff, ob der Block relevant ist. Alle Spielerdaten liegen im Speicher, Dateien werden
 * nur gebündelt und asynchron geschrieben.
 */
public final class CrystalHunt extends JavaPlugin implements TabExecutor {

    /** Eine Zeile der Rangliste. */
    record Row(UUID id, String name, long value, String title) {
    }

    private final Map<String, Crystal> crystals = new LinkedHashMap<>();
    private final Map<Material, Double> ores = new EnumMap<>(Material.class);
    private final Set<String> disabledWorlds = new HashSet<>();
    private final TreeMap<Integer, double[]> upgrades = new TreeMap<>(); // Stufe -> {Bonus, Preis}
    private double totalWeight;
    private double baseChance;
    private double maxChance;
    private int maxLevel;
    private double sellMultiplier;
    private int maxFindsPerMinute;
    private int cosmeticParticleCount;
    private int boardCacheSeconds;

    private DataStore store;
    private Items items;
    private Rewards rewards;
    private Gui gui;
    private Claims claims;
    private CraftItems craftItems;
    private Luck luck;
    private Live live;
    private Support support;
    private BukkitTask saveTask;

    private final Map<String, Long> boardTime = new HashMap<>();
    private final Map<String, List<Row>> boardCache = new HashMap<>();

    // ------------------------------------------------------------------
    // Start / Stop
    // ------------------------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getConfig().getString("security.secret", "").isBlank()) {
            getConfig().set("security.secret", UUID.randomUUID().toString() + UUID.randomUUID());
            saveConfig();
        }

        items = new Items(this);
        rewards = new Rewards(this);
        gui = new Gui(this);
        store = new DataStore(this);
        claims = new Claims(this);
        craftItems = new CraftItems(this);
        luck = new Luck(this);
        live = new Live(this);
        support = new Support(this);
        live.load();
        loadSettings();
        store.loadAll();
        claims.load();

        for (Player p : Bukkit.getOnlinePlayers()) store.getOrCreate(p);

        Bukkit.getPluginManager().registerEvents(new Mining(this), this);
        Bukkit.getPluginManager().registerEvents(gui, this);
        Bukkit.getPluginManager().registerEvents(claims, this);
        Bukkit.getPluginManager().registerEvents(luck, this);
        for (String c : new String[]{"claimchunk", "chunk", "live", "linklive", "support"}) {
            if (getCommand(c) != null) {
                if (c.equals("live") || c.equals("linklive") || c.equals("support")) {
                    getCommand(c).setExecutor(this);
                } else {
                    getCommand(c).setExecutor(claims);
                    getCommand(c).setTabCompleter(claims);
                }
            }
        }
        if (getCommand("crystal") != null) {
            getCommand("crystal").setExecutor(this);
            getCommand("crystal").setTabCompleter(this);
        }
        startSaveTask();
        getLogger().info("CrystalHunt aktiviert: " + crystals.size() + " Kristalle, " + ores.size() + " Erze.");
    }

    @Override
    public void onDisable() {
        if (saveTask != null) saveTask.cancel();
        if (store != null) store.saveDirty(true);
        if (claims != null) claims.save(true);
        if (luck != null) luck.shutdown();
        if (craftItems != null) craftItems.unregister();
    }

    private void startSaveTask() {
        if (saveTask != null) saveTask.cancel();
        long ticks = Math.max(30, getConfig().getInt("performance.save-interval-seconds", 300)) * 20L;
        saveTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            store.saveDirty(false);
            claims.saveIfDirty();
        }, ticks, ticks);
    }

    // ------------------------------------------------------------------
    // Einstellungen
    // ------------------------------------------------------------------

    void loadSettings() {
        crystals.clear();
        ores.clear();
        disabledWorlds.clear();
        upgrades.clear();
        totalWeight = 0;

        ConfigurationSection cs = getConfig().getConfigurationSection("crystals");
        int index = 0;
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection s = cs.getConfigurationSection(id);
                if (s == null) continue;
                Material mat = Material.matchMaterial(s.getString("material", "QUARTZ"));
                if (mat == null || mat.isAir()) mat = Material.QUARTZ;
                String model = s.getString("item-model", "");
                NamespacedKey modelKey = model.isEmpty() || !Pack.enabled(this) ? null : NamespacedKey.fromString(model);
                double weight = Math.max(0.0, s.getDouble("chance", 1.0));
                String name = s.getString("name", id);
                String color = s.getString("color", "&f");

                Crystal c = new Crystal(id.toLowerCase(Locale.ROOT), index++, name, color, mat, modelKey,
                        s.getStringList("lore"), Math.max(0L, s.getLong("value", 1)), weight,
                        s.getBoolean("glow", false), s.getString("effects.sound", ""),
                        (float) s.getDouble("effects.volume", 1.0), (float) s.getDouble("effects.pitch", 1.0),
                        s.getString("effects.particle", ""), Math.max(0, s.getInt("effects.particle-count", 0)),
                        s.getBoolean("effects.actionbar", false), s.getBoolean("effects.broadcast", false),
                        s.getString("message", "&7Du hast einen " + color + name + " &7gefunden!"),
                        s.getString("broadcast-message", "&6{player} &7hat einen {crystal} &7gefunden!"));
                crystals.put(c.id, c);
                totalWeight += weight;
                if (crystals.size() >= 7) break;
            }
        }
        if (crystals.isEmpty()) getLogger().warning("Keine Kristalle in der config.yml definiert!");

        ConfigurationSection os = getConfig().getConfigurationSection("drop.ores");
        if (os != null) {
            for (String k : os.getKeys(false)) {
                Material m = Material.matchMaterial(k);
                if (m == null) {
                    getLogger().warning("Unbekanntes Erz in drop.ores: " + k);
                    continue;
                }
                ores.put(m, Math.max(0.0, os.getDouble(k, 1.0)));
            }
        }
        for (String w : getConfig().getStringList("drop.disabled-worlds")) disabledWorlds.add(w.toLowerCase(Locale.ROOT));

        baseChance = Math.max(0.0, getConfig().getDouble("drop.base-chance-percent", 3.0));
        // harte Obergrenze: niemals eine garantierte Chance, egal was in der Config steht
        maxChance = Math.max(0.0, Math.min(50.0, getConfig().getDouble("drop.max-chance-percent", 25.0)));
        maxFindsPerMinute = Math.max(1, getConfig().getInt("anti-exploit.max-finds-per-minute", 12));
        cosmeticParticleCount = Math.max(0, getConfig().getInt("cosmetics.particle-count", 12));
        boardCacheSeconds = Math.max(5, getConfig().getInt("leaderboard.cache-seconds", 30));
        sellMultiplier = Math.max(0.0, getConfig().getDouble("shop.sell-multiplier", 1.0));

        ConfigurationSection us = getConfig().getConfigurationSection("upgrades.levels");
        if (us != null) {
            for (String k : us.getKeys(false)) {
                try {
                    int lvl = Integer.parseInt(k);
                    upgrades.put(lvl, new double[]{Math.max(0.0, us.getDouble(k + ".bonus", 0)),
                            Math.max(0.0, us.getDouble(k + ".price", 0))});
                } catch (NumberFormatException ignored) {
                    // ungültige Stufe überspringen
                }
            }
        }
        int configured = Math.max(0, getConfig().getInt("upgrades.max-level", 5));
        maxLevel = 0;
        while (maxLevel < configured && upgrades.containsKey(maxLevel + 1)) maxLevel++;

        rewards.reload();
        craftItems.reload();
        boardCache.clear();
        boardTime.clear();
    }

    // ------------------------------------------------------------------
    // Zugriff für die anderen Klassen
    // ------------------------------------------------------------------

    DataStore store() {
        return store;
    }

    Items items() {
        return items;
    }

    Rewards rewards() {
        return rewards;
    }

    Gui gui() {
        return gui;
    }

    Claims claims() {
        return claims;
    }

    CraftItems craftItems() {
        return craftItems;
    }

    Luck luck() {
        return luck;
    }

    String secret() {
        return getConfig().getString("security.secret", "");
    }

    Crystal crystal(String id) {
        return id == null ? null : crystals.get(id.toLowerCase(Locale.ROOT));
    }

    List<Crystal> crystalList() {
        return new ArrayList<>(crystals.values());
    }

    boolean isOre(Material m) {
        return ores.containsKey(m);
    }

    Double oreMultiplier(Material m) {
        return ores.get(m);
    }

    int oreCount() {
        return ores.size();
    }

    boolean isWorldDisabled(String world) {
        return !disabledWorlds.isEmpty() && disabledWorlds.contains(world.toLowerCase(Locale.ROOT));
    }

    int maxFindsPerMinute() {
        return maxFindsPerMinute;
    }

    int cosmeticParticleCount() {
        return cosmeticParticleCount;
    }

    double sellMultiplier() {
        return sellMultiplier;
    }

    int maxLevel() {
        return maxLevel;
    }

    double upgradeBonus(int level) {
        double[] u = upgrades.get(level);
        return level <= 0 || u == null ? 0.0 : u[0];
    }

    long upgradePrice(int level) {
        double[] u = upgrades.get(level);
        return u == null ? 0L : Math.round(u[1]);
    }

    String currencyName() {
        return getConfig().getString("currency.name", "Crystal-Coins");
    }

    String currencySymbol() {
        return getConfig().getString("currency.symbol", "⛁");
    }

    boolean discoveredAll(PlayerData d) {
        for (Crystal c : crystals.values()) {
            if (d.count(c.id) <= 0) return false;
        }
        return !crystals.isEmpty();
    }

    /** Aktuelle Drop-Chance in Prozent für einen Erzabbau (ohne Item-Bonus). */
    double chance(PlayerData d, double oreMultiplier) {
        return chance(d, oreMultiplier, 0.0);
    }

    /**
     * Drop-Chance mit Item-Bonus und Glücks-Faktor. Ohne Glücks-Event gilt die harte Obergrenze
     * (max-chance-percent), mit Glücks-Event luck.max-chance-percent. Nie über 100 %.
     */
    double chance(PlayerData d, double oreMultiplier, double itemBonus) {
        double f = luck.factor();
        double c = (baseChance * oreMultiplier + upgradeBonus(Math.min(d.upgrade, maxLevel)) + itemBonus) * f;
        double cap = maxChance;
        if (f > 1.0) cap = Math.max(cap, Math.min(100.0, getConfig().getDouble("luck.max-chance-percent", 75.0)));
        return Math.max(0.0, Math.min(cap, c));
    }

    Crystal pickCrystal(Random random) {
        if (crystals.isEmpty() || totalWeight <= 0) return null;
        double r = random.nextDouble() * totalWeight;
        Crystal last = null;
        for (Crystal c : crystals.values()) {
            if (c.weight <= 0) continue;
            last = c;
            r -= c.weight;
            if (r < 0) return c;
        }
        return last;
    }

    // ------------------------------------------------------------------
    // Nachrichten
    // ------------------------------------------------------------------

    String prefix() {
        return getConfig().getString("messages.prefix", "&8[&bCrystalHunt&8] ");
    }

    String raw(String key) {
        return getConfig().getString("messages." + key, "&cFehlende Nachricht: " + key);
    }

    void send(CommandSender to, String key, String... kv) {
        String[] all = new String[kv.length + 2];
        System.arraycopy(kv, 0, all, 0, kv.length);
        all[kv.length] = "currency";
        all[kv.length + 1] = currencyName();
        to.sendMessage(Text.c(prefix() + Text.fill(raw(key), all)));
    }

    void playSound(Player p, String key, float volume, float pitch) {
        if (key == null || key.isEmpty()) return;
        p.playSound(p.getLocation(), key, SoundCategory.PLAYERS, volume, pitch);
    }

    // ------------------------------------------------------------------
    // Rangliste (gecacht)
    // ------------------------------------------------------------------

    private long boardValue(PlayerData d, String category) {
        switch (category) {
            case "legendary":
                return d.count("legendary");
            case "mythic":
                return d.count("mythic");
            case "value":
                return d.valueCollected;
            default:
                return d.total();
        }
    }

    List<Row> board(String category) {
        long now = System.currentTimeMillis();
        Long t = boardTime.get(category);
        if (t != null && now - t < boardCacheSeconds * 1000L) return boardCache.get(category);

        List<Row> rows = new ArrayList<>();
        for (PlayerData d : store.all().values()) {
            long v = boardValue(d, category);
            if (v > 0) rows.add(new Row(d.id, d.name, v, rewards.titleText(d.title)));
        }
        rows.sort(Comparator.comparingLong(Row::value).reversed());
        boardCache.put(category, rows);
        boardTime.put(category, now);
        return rows;
    }

    // ------------------------------------------------------------------
    // Befehle
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("support")) {
            return support.command(sender, args);
        }
        if (cmd.getName().equalsIgnoreCase("live") || cmd.getName().equalsIgnoreCase("linklive")) {
            return live.command(sender, cmd, args);
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("crystalhunt.admin");

        if (sub.equals("luck")) {
            luckCommand(sender, args, admin);
            return true;
        }

        // Admin-Befehle
        if (sub.equals("reload") || sub.equals("give") || sub.equals("coins") || sub.equals("admin") || sub.equals("item")) {
            if (!admin) {
                send(sender, "no-permission");
                return true;
            }
            if (sub.equals("reload")) {
                reloadConfig();
                loadSettings();
                startSaveTask();
                send(sender, "reloaded");
            } else if (sub.equals("give")) {
                give(sender, args);
            } else if (sub.equals("coins")) {
                coins(sender, args);
            } else if (sub.equals("item")) {
                giveItem(sender, args);
            } else {
                if (!(sender instanceof Player p)) {
                    send(sender, "only-player");
                } else {
                    gui.open(p, Gui.Type.ADMIN, "");
                }
            }
            return true;
        }

        if (!(sender instanceof Player player)) {
            send(sender, "only-player");
            return true;
        }
        if (!player.hasPermission("crystalhunt.use")) {
            send(player, "no-permission");
            return true;
        }

        switch (sub) {
            case "shop" -> gui.open(player, Gui.Type.SHOP, "");
            case "stats" -> gui.open(player, Gui.Type.STATS, "");
            case "top" -> gui.open(player, Gui.Type.TOP, "total");
            case "title" -> cosmetic(player, args, true);
            case "particle" -> cosmetic(player, args, false);
            case "recipes", "rezepte", "schmiede" -> recipes(player);
            default -> gui.open(player, Gui.Type.MAIN, "");
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Glücks-Event und Crystal-Schmiede
    // ------------------------------------------------------------------

    /** /crystalhunt luck start <Minuten> [Faktor] | stop | status */
    private void luckCommand(CommandSender sender, String[] args, boolean admin) {
        String action = args.length < 2 ? "status" : args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "status" -> {
                if (luck.active()) {
                    send(sender, "luck-status", "factor", Luck.fmt(luck.factor()), "time", Luck.time(luck.remainingSeconds()));
                } else {
                    send(sender, "luck-none");
                }
            }
            case "stop" -> {
                if (!admin) {
                    send(sender, "no-permission");
                } else if (!luck.active()) {
                    send(sender, "luck-none");
                } else {
                    luck.stop(true);
                    send(sender, "luck-stopped");
                }
            }
            case "start" -> {
                if (!admin) {
                    send(sender, "no-permission");
                    return;
                }
                int maxMinutes = Math.max(1, getConfig().getInt("luck.max-minutes", 720));
                double maxFactor = Math.max(1.0, getConfig().getDouble("luck.max-factor", 50.0));
                int minutes;
                double factor = Math.max(1.0, getConfig().getDouble("luck.default-factor", 2.0));
                try {
                    if (args.length < 3) {
                        send(sender, "luck-usage");
                        return;
                    }
                    minutes = Integer.parseInt(args[2].toLowerCase(Locale.ROOT).replace("min", "").replace("m", ""));
                    if (args.length >= 4) factor = Double.parseDouble(args[3].replace(',', '.').replace("x", ""));
                } catch (NumberFormatException ex) {
                    send(sender, "luck-usage");
                    return;
                }
                if (minutes < 1 || minutes > maxMinutes || factor < 1.0 || factor > maxFactor) {
                    send(sender, "luck-invalid", "maxminutes", String.valueOf(maxMinutes), "maxfactor", Luck.fmt(maxFactor));
                    return;
                }
                luck.start(minutes, factor);
            }
            default -> send(sender, "luck-usage");
        }
    }

    private void recipes(Player p) {
        List<String> ids = craftItems.ids();
        if (ids.isEmpty()) {
            send(p, "recipes-none");
            return;
        }
        send(p, "recipes-header");
        for (String id : ids) {
            ItemStack it = craftItems.create(id);
            String name = it == null ? id : LegacyComponentSerializer.legacyAmpersand()
                    .serialize(it.getItemMeta().displayName());
            p.sendMessage(Text.c("&8» " + name + " &8- &7" + craftItems.recipeText(id)));
        }
        send(p, "recipes-footer");
    }

    private void giveItem(CommandSender sender, String[] args) {
        if (args.length < 3) {
            send(sender, "usage-item");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            send(sender, "unknown-player", "player", args[1]);
            return;
        }
        ItemStack it = craftItems.create(args[2].toLowerCase(Locale.ROOT));
        if (it == null) {
            send(sender, "unknown-item", "item", args[2]);
            return;
        }
        items.give(target, it);
        send(sender, "item-given", "item", args[2], "player", target.getName());
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            send(sender, "usage-give");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            send(sender, "unknown-player", "player", args[1]);
            return;
        }
        Crystal c = crystal(args[2]);
        if (c == null) {
            send(sender, "unknown-crystal", "crystal", args[2]);
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(2304, Integer.parseInt(args[3])));
            } catch (NumberFormatException ex) {
                send(sender, "usage-give");
                return;
            }
        }
        int left = amount;
        while (left > 0) {
            int part = Math.min(left, c.material.getMaxStackSize());
            items.give(target, items.crystal(c, part));
            left -= part;
        }
        send(sender, "give-done", "amount", String.valueOf(amount), "crystal", c.colored(), "player", target.getName());
    }

    private void coins(CommandSender sender, String[] args) {
        if (args.length < 4) {
            send(sender, "usage-coins");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            send(sender, "unknown-player", "player", args[2]);
            return;
        }
        PlayerData d = store.getOrCreate(target);
        long n;
        try {
            n = Long.parseLong(args[3]);
        } catch (NumberFormatException ex) {
            send(sender, "usage-coins");
            return;
        }
        String mode = args[1].toLowerCase(Locale.ROOT);
        if (mode.equals("give")) d.coins = Math.max(0, d.coins + n);
        else if (mode.equals("take")) d.coins = Math.max(0, d.coins - n);
        else if (mode.equals("set")) d.coins = Math.max(0, n);
        else {
            send(sender, "usage-coins");
            return;
        }
        d.dirty = true;
        send(sender, "coins-done", "player", target.getName(), "balance", Text.num(d.coins));
    }

    /** /crystal title|particle [id|off] */
    private void cosmetic(Player p, String[] args, boolean title) {
        PlayerData d = store.getOrCreate(p);
        Set<String> owned = title ? d.titles : d.particles;
        if (args.length < 2) {
            if (owned.isEmpty()) {
                send(p, title ? "no-titles" : "no-particles");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String id : owned) {
                if (sb.length() > 0) sb.append("&7, ");
                sb.append("&e").append(id);
            }
            send(p, title ? "titles-list" : "particles-list", "list", sb.toString());
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (id.equals("off")) {
            if (title) d.title = "";
            else d.particle = "";
        } else {
            if (!owned.contains(id)) {
                send(p, "not-owned", "id", id);
                return;
            }
            if (title) d.title = id;
            else d.particle = id;
        }
        d.dirty = true;
        send(p, title ? "title-set" : "particle-set", "id", id);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (!cmd.getName().equalsIgnoreCase("crystal")) return Collections.emptyList();
        boolean admin = sender.hasPermission("crystalhunt.admin");
        List<String> out = new ArrayList<>();
        String cur = args[args.length - 1].toLowerCase(Locale.ROOT);

        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("shop", "stats", "top", "title", "particle", "recipes", "luck"));
            if (admin) subs.addAll(List.of("reload", "give", "coins", "admin", "item"));
            for (String s : subs) if (s.startsWith(cur)) out.add(s);
            return out;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("luck")) {
            if (args.length == 2) {
                for (String x : admin ? List.of("start", "stop", "status") : List.of("status")) if (x.startsWith(cur)) out.add(x);
            } else if (admin && args[1].equalsIgnoreCase("start")) {
                if (args.length == 3) out.addAll(List.of("5", "10", "30", "60"));
                else if (args.length == 4) out.addAll(List.of("2", "5", "10"));
            }
            return out;
        }
        if (sub.equals("item")) {
            if (!admin) return Collections.emptyList();
            if (args.length == 2) return players(cur);
            if (args.length == 3) for (String id : craftItems.ids()) if (id.startsWith(cur)) out.add(id);
            return out;
        }
        if (sub.equals("give")) {
            if (!admin) return Collections.emptyList();
            if (args.length == 2) return players(cur);
            if (args.length == 3) {
                for (String id : crystals.keySet()) if (id.startsWith(cur)) out.add(id);
            } else if (args.length == 4) {
                out.addAll(List.of("1", "16", "64"));
            }
        } else if (sub.equals("coins")) {
            if (!admin) return Collections.emptyList();
            if (args.length == 2) {
                for (String s : List.of("give", "take", "set")) if (s.startsWith(cur)) out.add(s);
            } else if (args.length == 3) {
                return players(cur);
            }
        } else if ((sub.equals("title") || sub.equals("particle")) && args.length == 2 && sender instanceof Player p) {
            PlayerData d = store.get(p.getUniqueId());
            if (d != null) {
                for (String id : sub.equals("title") ? d.titles : d.particles) if (id.startsWith(cur)) out.add(id);
            }
            if ("off".startsWith(cur)) out.add("off");
        }
        return out;
    }

    private List<String> players(String start) {
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(start)) out.add(p.getName());
        }
        return out;
    }
}
