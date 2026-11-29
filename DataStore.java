package de.crystalhunt;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Spielerdaten: eine Datei pro Spieler (data/UUID.yml). Alles wird beim Start einmal geladen und
 * liegt danach im Speicher. Gespeichert werden nur geänderte Spieler, gebündelt und asynchron.
 */
final class DataStore {

    private final CrystalHunt plugin;
    private final File dir;
    private final Map<UUID, PlayerData> players = new HashMap<>();

    DataStore(CrystalHunt plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "data");
    }

    Map<UUID, PlayerData> all() {
        return players;
    }

    PlayerData get(UUID id) {
        return players.get(id);
    }

    PlayerData getOrCreate(Player p) {
        PlayerData d = players.computeIfAbsent(p.getUniqueId(), PlayerData::new);
        if (!p.getName().equals(d.name)) {
            d.name = p.getName();
            d.dirty = true;
        }
        return d;
    }

    /** Wird nur beim Serverstart aufgerufen. */
    void loadAll() {
        dir.mkdirs();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        for (File f : files) {
            try {
                UUID id = UUID.fromString(f.getName().substring(0, f.getName().length() - 4));
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                PlayerData d = new PlayerData(id);
                d.name = y.getString("name", "?");
                d.coins = y.getLong("coins", 0L);
                d.upgrade = y.getInt("upgrade", 0);
                d.valueCollected = y.getLong("value-collected", 0L);
                d.sold = y.getLong("sold", 0L);
                d.earned = y.getLong("earned", 0L);
                d.rarest = y.getString("rarest", "");
                d.rarestAt = y.getLong("rarest-at", 0L);
                d.title = y.getString("title", "");
                d.particle = y.getString("particle", "");
                d.titles.addAll(y.getStringList("titles"));
                d.particles.addAll(y.getStringList("particles"));
                d.rewards.addAll(y.getStringList("rewards"));
                ConfigurationSection fs = y.getConfigurationSection("found");
                if (fs != null) {
                    for (String k : fs.getKeys(false)) d.found.put(k, fs.getLong(k));
                }
                players.put(id, d);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Ungültige Datei übersprungen: " + f.getName());
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Datei konnte nicht gelesen werden: " + f.getName() + " (" + ex.getMessage() + ")");
            }
        }
        plugin.getLogger().info(players.size() + " Spielerdaten geladen.");
    }

    private String serialize(PlayerData d) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", d.name);
        y.set("coins", d.coins);
        y.set("upgrade", d.upgrade);
        y.set("value-collected", d.valueCollected);
        y.set("sold", d.sold);
        y.set("earned", d.earned);
        y.set("rarest", d.rarest);
        y.set("rarest-at", d.rarestAt);
        y.set("title", d.title);
        y.set("particle", d.particle);
        y.set("titles", new java.util.ArrayList<>(d.titles));
        y.set("particles", new java.util.ArrayList<>(d.particles));
        y.set("rewards", new java.util.ArrayList<>(d.rewards));
        for (Map.Entry<String, Long> e : d.found.entrySet()) y.set("found." + e.getKey(), e.getValue());
        return y.saveToString();
    }

    /** Sammelt alle geänderten Spieler (auf dem Hauptthread) und schreibt sie (asynchron). */
    void saveDirty(boolean sync) {
        Map<File, String> out = new LinkedHashMap<>();
        for (PlayerData d : players.values()) {
            if (!d.dirty) continue;
            d.dirty = false;
            out.put(new File(dir, d.id + ".yml"), serialize(d));
        }
        if (out.isEmpty()) return;

        Runnable write = () -> {
            dir.mkdirs();
            for (Map.Entry<File, String> e : out.entrySet()) {
                File tmp = new File(e.getKey().getPath() + ".tmp");
                try {
                    Files.writeString(tmp.toPath(), e.getValue(), StandardCharsets.UTF_8);
                    Files.move(tmp.toPath(), e.getKey().toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ex) {
                    plugin.getLogger().warning("Speichern fehlgeschlagen (" + e.getKey().getName() + "): " + ex.getMessage());
                }
            }
        };
        if (sync || !plugin.isEnabled()) write.run();
        else Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
    }
}
