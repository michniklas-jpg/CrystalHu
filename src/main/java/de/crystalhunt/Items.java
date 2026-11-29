package de.crystalhunt;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/** Erstellen, Prüfen, Zählen und Entfernen von Crystal-Items. */
final class Items {

    private final CrystalHunt plugin;
    private final NamespacedKey crystalKey;
    private final NamespacedKey sigKey;
    private final NamespacedKey crateKey;
    private final NamespacedKey rewardKey;

    Items(CrystalHunt plugin) {
        this.plugin = plugin;
        this.crystalKey = new NamespacedKey(plugin, "crystal");
        this.sigKey = new NamespacedKey(plugin, "sig");
        this.crateKey = new NamespacedKey(plugin, "mystery_crate");
        this.rewardKey = new NamespacedKey(plugin, "reward");
    }

    // ------------------------------------------------------------------
    // Signatur gegen gefälschte Items
    // ------------------------------------------------------------------

    private String sig(String id) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((plugin.secret() + ":" + id).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ------------------------------------------------------------------
    // Crystal-Items
    // ------------------------------------------------------------------

    ItemStack crystal(Crystal c, int amount) {
        ItemStack item = new ItemStack(c.material, Math.max(1, Math.min(amount, c.material.getMaxStackSize())));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.c(c.colored()));

        List<String> lore = new ArrayList<>();
        for (String l : c.lore) lore.add(Text.fill(l, "value", Text.num(c.value), "rarity", c.name,
                "currency", plugin.currencyName()));
        meta.lore(Text.c(lore));
        if (c.glow) meta.setEnchantmentGlintOverride(true);
        if (c.model != null) meta.setItemModel(c.model);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(crystalKey, PersistentDataType.STRING, c.id);
        pdc.set(sigKey, PersistentDataType.STRING, sig(c.id));
        item.setItemMeta(meta);
        return item;
    }

    /** Gibt den Kristall zurück, wenn das Item ein echtes, signiertes Crystal-Item ist. */
    Crystal crystalOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(crystalKey, PersistentDataType.STRING);
        if (id == null) return null;
        String s = pdc.get(sigKey, PersistentDataType.STRING);
        if (s == null || !s.equals(sig(id))) return null;
        return plugin.crystal(id);
    }

    int count(Player p, Crystal c) {
        int total = 0;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType() != c.material) continue;
            Crystal found = crystalOf(it);
            if (found != null && found.id.equals(c.id)) total += it.getAmount();
        }
        return total;
    }

    /** Entfernt bis zu max Kristalle aus dem Inventar und gibt zurück, wie viele wirklich entfernt wurden. */
    int remove(Player p, Crystal c, int max) {
        int removed = 0;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36 && removed < max; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType() != c.material) continue;
            Crystal found = crystalOf(it);
            if (found == null || !found.id.equals(c.id)) continue;

            int take = Math.min(it.getAmount(), max - removed);
            if (take >= it.getAmount()) {
                inv.setItem(i, null);
            } else {
                it.setAmount(it.getAmount() - take);
                inv.setItem(i, it);
            }
            removed += take;
        }
        return removed;
    }

    void give(Player p, ItemStack item) {
        for (ItemStack rest : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    // ------------------------------------------------------------------
    // Anzeige-Items für die GUI (ohne Tags, nicht verwendbar)
    // ------------------------------------------------------------------

    ItemStack display(Material mat, String name, List<String> lore, boolean glow) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.c(name));
        if (lore != null && !lore.isEmpty()) meta.lore(Text.c(lore));
        if (glow) meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    ItemStack displayCrystal(Crystal c, List<String> lore) {
        ItemStack item = display(c.material, c.colored(), lore, c.glow);
        if (c.model != null) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(c.model);
            item.setItemMeta(meta);
        }
        return item;
    }

    // ------------------------------------------------------------------
    // Belohnungs-Items
    // ------------------------------------------------------------------

    ItemStack rewardItem(ConfigurationSection s, String rewardId) {
        if (s == null) return null;
        Material mat = Material.matchMaterial(s.getString("material", "STONE"));
        if (mat == null || mat.isAir()) return null;

        ItemStack item = new ItemStack(mat, Math.max(1, s.getInt("amount", 1)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.c(s.getString("name", mat.name())));
        List<String> lore = s.getStringList("lore");
        if (!lore.isEmpty()) meta.lore(Text.c(lore));

        ConfigurationSection es = s.getConfigurationSection("enchants");
        if (es != null) {
            for (String k : es.getKeys(false)) {
                Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(k.toLowerCase()));
                if (e != null) meta.addEnchant(e, es.getInt(k, 1), true);
                else plugin.getLogger().warning("Unbekannte Verzauberung: " + k);
            }
        }
        if (s.getBoolean("unbreakable", false)) meta.setUnbreakable(true);
        if (s.getBoolean("glow", false)) meta.setEnchantmentGlintOverride(true);
        String model = s.getString("item-model", "");
        if (!model.isEmpty() && Pack.enabled(plugin)) {
            NamespacedKey mk = NamespacedKey.fromString(model);
            if (mk != null) meta.setItemModel(mk);
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(rewardKey, PersistentDataType.STRING, rewardId);
        if (s.getBoolean("mystery-crate", false)) pdc.set(crateKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    /** Unsichtbares Modell für Füll-Items (nur mit Resource-Pack), damit das Menü-Hintergrundbild durchscheint. */
    ItemStack hide(ItemStack item) {
        return Pack.hide(plugin, item);
    }

    boolean isCrate(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(crateKey, PersistentDataType.BYTE);
    }
}
