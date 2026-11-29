package de.crystalhunt;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/**
 * Crystal-Schmiede: sehr teure Items, die am Handwerkstisch aus Kristallen (vor allem Mythic) gecraftet werden.
 * Alles steht in der config.yml unter "crafting.items". Ein Item kann einen Bonus auf die Drop-Chance geben
 * (in der Hand oder als Rüstung getragen).
 */
final class CraftItems {

    private final CrystalHunt plugin;
    private final NamespacedKey idKey;
    private final Set<NamespacedKey> recipeKeys = new HashSet<>();
    private final Map<String, Double> bonus = new HashMap<>();
    private final Map<String, String> recipeText = new LinkedHashMap<>();

    CraftItems(CrystalHunt plugin) {
        this.plugin = plugin;
        this.idKey = new NamespacedKey(plugin, "craft_item");
    }

    boolean owns(NamespacedKey key) {
        return recipeKeys.contains(key);
    }

    void unregister() {
        for (NamespacedKey k : recipeKeys) Bukkit.removeRecipe(k);
        recipeKeys.clear();
    }

    List<String> ids() {
        return new ArrayList<>(recipeText.keySet());
    }

    String recipeText(String id) {
        return recipeText.get(id);
    }

    // ------------------------------------------------------------------
    // Laden
    // ------------------------------------------------------------------

    void reload() {
        unregister();
        bonus.clear();
        recipeText.clear();
        if (!plugin.getConfig().getBoolean("crafting.enabled", true)) return;
        ConfigurationSection items = plugin.getConfig().getConfigurationSection("crafting.items");
        if (items == null) return;

        for (String id : items.getKeys(false)) {
            ConfigurationSection s = items.getConfigurationSection(id);
            if (s == null) continue;
            String lid = id.toLowerCase(Locale.ROOT);
            ItemStack result = create(lid);
            if (result == null) {
                plugin.getLogger().warning("Crafting-Item '" + id + "' ist ungültig und wird übersprungen.");
                continue;
            }
            ShapedRecipe recipe = buildRecipe(lid, s, result);
            if (recipe == null) continue;
            Bukkit.removeRecipe(recipe.getKey());
            if (Bukkit.addRecipe(recipe)) {
                recipeKeys.add(recipe.getKey());
                bonus.put(lid, s.getDouble("chance-bonus", 0.0));
                recipeText.put(lid, describe(s));
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) discover(p);
    }

    private ShapedRecipe buildRecipe(String id, ConfigurationSection s, ItemStack result) {
        List<String> shape = s.getStringList("recipe.shape");
        ConfigurationSection ing = s.getConfigurationSection("recipe.ingredients");
        if (shape.isEmpty() || shape.size() > 3 || ing == null) {
            plugin.getLogger().warning("Crafting-Item '" + id + "': recipe.shape/ingredients fehlen oder sind ungültig.");
            return null;
        }
        for (String row : shape) {
            if (row.isEmpty() || row.length() > 3) {
                plugin.getLogger().warning("Crafting-Item '" + id + "': jede Zeile in shape braucht 1-3 Zeichen.");
                return null;
            }
        }
        NamespacedKey key = new NamespacedKey(plugin, "craft_" + id);
        ShapedRecipe r = new ShapedRecipe(key, result);
        r.shape(shape.toArray(new String[0]));

        Set<Character> used = new HashSet<>();
        for (String row : shape) for (char c : row.toCharArray()) if (c != ' ') used.add(c);
        for (char c : used) {
            String v = ing.getString(String.valueOf(c));
            RecipeChoice choice = v == null ? null : choiceOf(v);
            if (choice == null) {
                plugin.getLogger().warning("Crafting-Item '" + id + "': Zutat '" + c + "' fehlt oder ist ungültig.");
                return null;
            }
            r.setIngredient(c, choice);
        }
        return r;
    }

    /** "crystal:mythic" = ein Kristall, sonst ein Material-Name. */
    private RecipeChoice choiceOf(String v) {
        if (v.toLowerCase(Locale.ROOT).startsWith("crystal:")) {
            Crystal c = plugin.crystal(v.substring(8));
            if (c == null) return null;
            return new RecipeChoice.ExactChoice(plugin.items().crystal(c, 1));
        }
        Material m = Material.matchMaterial(v);
        if (m == null || m.isAir()) return null;
        return new RecipeChoice.MaterialChoice(m);
    }

    private String describe(ConfigurationSection s) {
        List<String> shape = s.getStringList("recipe.shape");
        ConfigurationSection ing = s.getConfigurationSection("recipe.ingredients");
        Map<Character, Integer> count = new LinkedHashMap<>();
        for (String row : shape) for (char c : row.toCharArray()) if (c != ' ') count.merge(c, 1, Integer::sum);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Character, Integer> en : count.entrySet()) {
            String v = ing == null ? null : ing.getString(String.valueOf(en.getKey()));
            if (v == null) continue;
            String name;
            if (v.toLowerCase(Locale.ROOT).startsWith("crystal:")) {
                Crystal c = plugin.crystal(v.substring(8));
                name = c == null ? v : c.colored();
            } else {
                name = "&f" + pretty(v);
            }
            if (sb.length() > 0) sb.append("&7, ");
            sb.append("&e").append(en.getValue()).append("x ").append(name);
        }
        return sb.toString();
    }

    private static String pretty(String material) {
        String[] parts = material.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    ItemStack create(String id) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("crafting.items." + id);
        if (s == null) {
            // Schlüssel können in der Config anders geschrieben sein
            ConfigurationSection all = plugin.getConfig().getConfigurationSection("crafting.items");
            if (all != null) {
                for (String k : all.getKeys(false)) {
                    if (k.equalsIgnoreCase(id)) {
                        s = all.getConfigurationSection(k);
                        break;
                    }
                }
            }
        }
        if (s == null) return null;
        Material mat = Material.matchMaterial(s.getString("material", "STONE"));
        if (mat == null || mat.isAir()) return null;

        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.c(s.getString("name", pretty(mat.name()))));
        List<String> lore = new ArrayList<>(s.getStringList("lore"));
        double b = s.getDouble("chance-bonus", 0.0);
        if (b > 0) lore.add("&7Crystal-Bonus: &a+" + Text.pct(b) + "% &7Drop-Chance");
        if (!lore.isEmpty()) meta.lore(Text.c(lore));

        ConfigurationSection es = s.getConfigurationSection("enchants");
        if (es != null) {
            for (String k : es.getKeys(false)) {
                Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(k.toLowerCase(Locale.ROOT)));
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
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id.toLowerCase(Locale.ROOT));
        item.setItemMeta(meta);
        return item;
    }

    String idOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    /** Summe der Drop-Chance-Boni aus Haupthand und getragener Rüstung. */
    double bonusOf(Player p) {
        if (bonus.isEmpty()) return 0.0;
        double sum = add(0.0, p.getInventory().getItemInMainHand());
        for (ItemStack a : p.getInventory().getArmorContents()) sum = add(sum, a);
        return sum;
    }

    private double add(double sum, ItemStack item) {
        String id = idOf(item);
        if (id == null) return sum;
        Double b = bonus.get(id);
        return b == null ? sum : sum + b;
    }

    void discover(Player p) {
        if (recipeKeys.isEmpty()) return;
        p.discoverRecipes(Collections.unmodifiableSet(recipeKeys));
    }
}
