package de.crystalhunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Alle Menüs: Hauptmenü, Inventar, Shop, Upgrades, Collection, Top, Statistiken, Admin. */
final class Gui implements Listener {

    enum Type { MAIN, INVENTORY, SHOP, CONFIRM, UPGRADES, COLLECTION, TOP, STATS, ADMIN, CLAIMS }

    /** Markiert unsere Menüs. */
    static final class Menu implements InventoryHolder {
        final Type type;
        final String data;
        Inventory inv;

        Menu(Type type, String data) {
            this.type = type;
            this.data = data;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final int[] TOP_SLOTS = {19, 20, 21, 22, 23, 28, 29, 30, 31, 32};
    private static final String[] TOP_CATS = {"total", "legendary", "mythic", "value"};

    private final CrystalHunt plugin;

    Gui(CrystalHunt plugin) {
        this.plugin = plugin;
    }

    void forget(UUID id) {
        // nichts zu bereinigen: Klick-Zeit liegt in den Spielerdaten
    }

    // ------------------------------------------------------------------
    // Öffnen und Aufbau
    // ------------------------------------------------------------------

    void open(Player p, Type type, String data) {
        int size = switch (type) {
            case MAIN -> 45;
            case TOP -> 54;
            case CONFIRM, ADMIN, CLAIMS -> 27;
            default -> 36;
        };
        String title = switch (type) {
            case MAIN -> "&8» &bCrystal Hunt";
            case INVENTORY -> "&8» &bMein Inventar";
            case SHOP -> "&8» &bCrystal Shop";
            case CONFIRM -> "&8» &bVerkauf bestätigen";
            case UPGRADES -> "&8» &bCrystal Upgrades";
            case COLLECTION -> "&8» &bCrystal Collection";
            case TOP -> "&8» &bTop Spieler";
            case STATS -> "&8» &bStatistiken";
            case ADMIN -> "&8» &cAdmin-Menü";
            case CLAIMS -> "&8» &bChunk-Claims";
        };
        Menu m = new Menu(type, data);
        Component comp = Text.c(title);
        if (Pack.enabled(plugin)) {
            comp = Component.text(Pack.glyphs(size), NamedTextColor.WHITE)
                    .append(Text.c("&f" + Text.strip(title)));
        }
        m.inv = Bukkit.createInventory(m, size, comp);
        render(p, plugin.store().getOrCreate(p), m);
        p.openInventory(m.inv);
    }

    private int back(Inventory inv) {
        return inv.getSize() - 5;
    }

    private ItemStack it(Material m, String name, String... lore) {
        return plugin.items().display(m, name, Arrays.asList(lore), false);
    }

    private void render(Player p, PlayerData d, Menu m) {
        Inventory inv = m.inv;
        inv.clear();
        switch (m.type) {
            case MAIN -> renderMain(d, inv);
            case INVENTORY -> renderInventory(p, d, inv);
            case SHOP -> renderShop(p, d, inv);
            case CONFIRM -> renderConfirm(p, m, inv);
            case UPGRADES -> renderUpgrades(d, inv);
            case COLLECTION -> renderCollection(d, inv);
            case TOP -> renderTop(d, m, inv);
            case STATS -> renderStats(d, inv);
            case ADMIN -> renderAdmin(inv);
            case CLAIMS -> renderClaims(p, d, inv);
        }
        if (m.type != Type.MAIN) {
            inv.setItem(back(inv), it(Material.ARROW, "&7« Zurück", "&8Zum Hauptmenü"));
        }
        decorate(inv);
    }

    /** Glasscheiben als Rahmen und Hintergrund. */
    private void decorate(Inventory inv) {
        ItemStack edge = plugin.items().hide(it(Material.CYAN_STAINED_GLASS_PANE, " "));
        ItemStack bg = plugin.items().hide(it(Material.BLACK_STAINED_GLASS_PANE, " "));
        int rows = inv.getSize() / 9;
        for (int i = 0; i < inv.getSize(); i++) {
            if (inv.getItem(i) != null) continue;
            int row = i / 9;
            int col = i % 9;
            boolean border = row == 0 || row == rows - 1 || col == 0 || col == 8;
            inv.setItem(i, border ? edge : bg);
        }
    }

    private String balance(PlayerData d) {
        return "&6" + plugin.currencySymbol() + " " + Text.num(d.coins) + " " + plugin.currencyName();
    }

    private long price(Crystal c) {
        return Math.round(c.value * plugin.sellMultiplier());
    }

    // ------------------------------------------------------------------
    // Hauptmenü
    // ------------------------------------------------------------------

    private void renderMain(PlayerData d, Inventory inv) {
        String click = "&eKlicke zum Öffnen";
        inv.setItem(4, it(Material.GOLD_INGOT, balance(d),
                "&7Upgrade-Stufe: &e" + d.upgrade + "&7/&e" + plugin.maxLevel(),
                "&7Drop-Chance (Standard-Erz): &a" + Text.pct(plugin.chance(d, 1.0)) + "%"));
        inv.setItem(20, it(Material.CHEST, "&b» Mein Inventar", "&7Deine gesammelten Kristalle.", " ", click));
        inv.setItem(22, it(Material.EMERALD, "&a» Crystal Shop", "&7Verkaufe Kristalle gegen " + plugin.currencyName() + ".", " ", click));
        inv.setItem(24, it(Material.ENCHANTING_TABLE, "&d» Crystal Upgrades", "&7Verbessere deine Drop-Chance.", " ", click));
        inv.setItem(29, it(Material.BOOKSHELF, "&6» Crystal Collection", "&7Entdecke alle Kristalle.", " ", click));
        inv.setItem(31, it(Material.GOLDEN_HELMET, "&e» Top Spieler", "&7Die besten Kristallsammler.", " ", click));
        inv.setItem(33, it(Material.WRITABLE_BOOK, "&f» Statistiken", "&7Deine Funde und Rekorde.", " ", click));
        inv.setItem(38, it(Material.GRASS_BLOCK, "&a» Chunk-Claims", "&7Claime Chunks und schütze dein Gebiet.", " ", click));
        inv.setItem(40, it(Material.BARRIER, "&cSchließen"));
    }

    // ------------------------------------------------------------------
    // Mein Inventar
    // ------------------------------------------------------------------

    private void renderInventory(Player p, PlayerData d, Inventory inv) {
        long carriedValue = 0;
        long carried = 0;
        List<Crystal> list = plugin.crystalList();
        for (int i = 0; i < list.size(); i++) {
            Crystal c = list.get(i);
            int have = plugin.items().count(p, c);
            carried += have;
            carriedValue += have * price(c);
            ItemStack item = plugin.items().displayCrystal(c, List.of(
                    "&7Im Inventar: &f" + have,
                    "&7Wert pro Stück: &6" + Text.num(price(c)) + " " + plugin.currencyName(),
                    "&7Insgesamt gefunden: &f" + Text.num(d.count(c.id))));
            item.setAmount(Math.max(1, Math.min(64, have)));
            inv.setItem(10 + i, item);
        }
        inv.setItem(4, it(Material.CHEST, "&b» Gesammelte Kristalle",
                "&7Im Inventar: &f" + Text.num(carried),
                "&7Gesamtwert: &6" + Text.num(carriedValue) + " " + plugin.currencyName()));
    }

    // ------------------------------------------------------------------
    // Shop
    // ------------------------------------------------------------------

    private void renderShop(Player p, PlayerData d, Inventory inv) {
        long totalCount = 0;
        long totalValue = 0;
        List<Crystal> list = plugin.crystalList();
        for (int i = 0; i < list.size(); i++) {
            Crystal c = list.get(i);
            int have = plugin.items().count(p, c);
            totalCount += have;
            totalValue += have * price(c);
            ItemStack item = plugin.items().displayCrystal(c, List.of(
                    "&7Verkaufspreis: &6" + Text.num(price(c)) + " " + plugin.currencyName(),
                    "&7Im Inventar: &f" + have,
                    " ",
                    "&eLinksklick: &71 Stück verkaufen",
                    "&eRechtsklick: &7alle " + have + " verkaufen"));
            inv.setItem(10 + i, item);
        }
        inv.setItem(4, it(Material.GOLD_INGOT, balance(d)));
        inv.setItem(29, it(Material.CHEST_MINECART, "&a&lAlle Kristalle verkaufen",
                "&7Kristalle: &f" + Text.num(totalCount),
                "&7Erlös: &6" + Text.num(totalValue) + " " + plugin.currencyName(),
                " ", "&eKlicke, um zu bestätigen"));
    }

    /** Verkauft bis zu max Stück. Rückgabe: {Anzahl, Erlös}. */
    private long[] sell(Player p, PlayerData d, Crystal c, int max) {
        int removed = plugin.items().remove(p, c, max);
        if (removed <= 0) return new long[]{0, 0};
        long pay = price(c) * removed;
        d.coins += pay;
        d.sold += removed;
        d.earned += pay;
        d.dirty = true;
        return new long[]{removed, pay};
    }

    private void payoutCommands(Player p, long pay) {
        if (pay <= 0) return;
        for (String cmd : plugin.getConfig().getStringList("shop.payout-commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    Text.fill(cmd, "player", p.getName(), "amount", String.valueOf(pay)));
        }
    }

    // ------------------------------------------------------------------
    // Bestätigung
    // ------------------------------------------------------------------

    private void renderConfirm(Player p, Menu m, Inventory inv) {
        long count = 0;
        long value = 0;
        String label;
        if (m.data.equals("*")) {
            label = "&aAlle Kristalle";
            for (Crystal c : plugin.crystalList()) {
                int have = plugin.items().count(p, c);
                count += have;
                value += have * price(c);
            }
        } else {
            Crystal c = plugin.crystal(m.data);
            label = c == null ? "&7?" : c.colored();
            if (c != null) {
                count = plugin.items().count(p, c);
                value = count * price(c);
            }
        }
        inv.setItem(13, it(Material.PAPER, "&eVerkauf: " + label,
                "&7Anzahl: &f" + Text.num(count),
                "&7Erlös: &6" + Text.num(value) + " " + plugin.currencyName()));
        inv.setItem(11, it(Material.LIME_CONCRETE, "&a&lBestätigen", "&7Kristalle jetzt verkaufen."));
        inv.setItem(15, it(Material.RED_CONCRETE, "&c&lAbbrechen", "&7Zurück zum Shop."));
    }

    // ------------------------------------------------------------------
    // Upgrades
    // ------------------------------------------------------------------

    private void renderUpgrades(PlayerData d, Inventory inv) {
        int n = Math.min(7, plugin.maxLevel());
        int start = 9 + (9 - n) / 2;
        inv.setItem(4, it(Material.GOLD_INGOT, balance(d),
                "&7Aktueller Bonus: &a+" + Text.pct(plugin.upgradeBonus(d.upgrade)) + "%",
                "&7Drop-Chance (Standard-Erz): &a" + Text.pct(plugin.chance(d, 1.0)) + "%",
                "&8Es gibt eine feste Obergrenze, die nie überschritten wird."));

        for (int lvl = 1; lvl <= n; lvl++) {
            String bonus = "&7Bonus: &a+" + Text.pct(plugin.upgradeBonus(lvl)) + "% Drop-Chance";
            String cost = "&7Preis: &6" + Text.num(plugin.upgradePrice(lvl)) + " " + plugin.currencyName();
            ItemStack item;
            if (lvl <= d.upgrade) {
                item = it(Material.EMERALD_BLOCK, "&aUpgrade " + lvl + " &7(aktiv)", bonus);
            } else if (lvl == d.upgrade + 1) {
                boolean can = d.coins >= plugin.upgradePrice(lvl);
                item = it(Material.GOLD_BLOCK, "&eUpgrade " + lvl, bonus, cost, " ",
                        can ? "&aKlicke zum Kaufen" : "&cNicht genug " + plugin.currencyName());
            } else {
                item = it(Material.IRON_BARS, "&7Upgrade " + lvl + " &8(gesperrt)", bonus, cost, " ",
                        "&8Kaufe zuerst Upgrade " + (lvl - 1));
            }
            inv.setItem(start + lvl - 1, item);
        }
    }

    // ------------------------------------------------------------------
    // Collection
    // ------------------------------------------------------------------

    private void renderCollection(PlayerData d, Inventory inv) {
        List<Crystal> list = plugin.crystalList();
        int found = 0;
        for (int i = 0; i < list.size(); i++) {
            Crystal c = list.get(i);
            long n = d.count(c.id);
            if (n > 0) {
                found++;
                inv.setItem(10 + i, plugin.items().displayCrystal(c, List.of(
                        "&a✔ Entdeckt",
                        "&7Gefunden: &f" + Text.num(n),
                        "&7Wert: &6" + Text.num(price(c)) + " " + plugin.currencyName())));
            } else {
                inv.setItem(10 + i, it(Material.GRAY_DYE, "&7??? Unbekannter Kristall",
                        "&8Noch nicht entdeckt.", "&8Finde ihn beim Erzabbau."));
            }
        }
        boolean done = found == list.size() && !list.isEmpty();
        inv.setItem(4, it(Material.BOOKSHELF, "&6Sammlung: &e" + found + "&7/&e" + list.size(),
                done ? "&a✔ Alle Kristalle entdeckt!" : "&7Entdecke alle Kristalle."));
    }

    // ------------------------------------------------------------------
    // Top Spieler
    // ------------------------------------------------------------------

    private String catLabel(String cat) {
        switch (cat) {
            case "legendary":
                return "Legendary Kristalle";
            case "mythic":
                return "Mythic Kristalle";
            case "value":
                return "Gesamtwert";
            default:
                return "Kristalle";
        }
    }

    private void renderTop(PlayerData d, Menu m, Inventory inv) {
        String cat = Arrays.asList(TOP_CATS).contains(m.data) ? m.data : "total";
        Crystal leg = plugin.crystal("legendary");
        Crystal myth = plugin.crystal("mythic");
        Material[] icons = {Material.DIAMOND, leg != null ? leg.material : Material.GOLD_INGOT,
                myth != null ? myth.material : Material.RED_DYE, Material.EMERALD};
        String[] names = {"&bMeiste Kristalle", "&6Meiste Legendary", "&cMeiste Mythic", "&aGesamtwert"};
        int[] slots = {1, 3, 5, 7};
        for (int i = 0; i < 4; i++) {
            boolean sel = TOP_CATS[i].equals(cat);
            inv.setItem(slots[i], plugin.items().display(icons[i], names[i],
                    List.of(sel ? "&a✔ Ausgewählt" : "&eKlicke zum Anzeigen"), sel));
        }

        List<CrystalHunt.Row> rows = plugin.board(cat);
        for (int i = 0; i < TOP_SLOTS.length; i++) {
            if (i < rows.size()) {
                CrystalHunt.Row r = rows.get(i);
                Material mat = i == 0 ? Material.GOLD_BLOCK : i == 1 ? Material.IRON_BLOCK
                        : i == 2 ? Material.COPPER_BLOCK : Material.PAPER;
                List<String> lore = new ArrayList<>();
                lore.add("&7" + catLabel(cat) + ": &e" + Text.num(r.value()));
                if (!r.title().isEmpty()) lore.add("&7Titel: " + r.title());
                inv.setItem(TOP_SLOTS[i], it(mat, "&e#" + (i + 1) + " &f" + r.name(), lore.toArray(new String[0])));
            } else {
                inv.setItem(TOP_SLOTS[i], it(Material.GRAY_DYE, "&8#" + (i + 1) + " &7—"));
            }
        }

        int own = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id().equals(d.id)) {
                own = i;
                break;
            }
        }
        inv.setItem(40, it(Material.NAME_TAG, "&bDein Rang",
                own >= 0 ? "&7Platz &e#" + (own + 1) + " &7mit &e" + Text.num(rows.get(own).value())
                        : "&7Noch nicht platziert.",
                "&8Die Liste wird alle paar Sekunden aktualisiert."));
    }

    // ------------------------------------------------------------------
    // Statistiken
    // ------------------------------------------------------------------

    private void renderStats(PlayerData d, Inventory inv) {
        inv.setItem(10, it(Material.DIAMOND, "&bGesamtfunde", "&7Kristalle gefunden: &f" + Text.num(d.total())));

        List<String> per = new ArrayList<>();
        for (Crystal c : plugin.crystalList()) per.add(c.colored() + "&7: &f" + Text.num(d.count(c.id)));
        inv.setItem(11, it(Material.BOOK, "&fFunde nach Seltenheit", per.toArray(new String[0])));

        Crystal rare = plugin.crystal(d.rarest);
        inv.setItem(12, it(Material.NETHER_STAR, "&6Seltenster Fund",
                rare == null ? "&7Noch kein Fund." : rare.colored(),
                rare == null ? " " : "&7am &f" + new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(d.rarestAt))));

        inv.setItem(13, it(Material.GOLD_INGOT, "&6Gesamtwert gesammelt",
                "&6" + Text.num(d.valueCollected) + " " + plugin.currencyName()));
        inv.setItem(14, it(Material.HOPPER, "&aVerkäufe",
                "&7Verkauft: &f" + Text.num(d.sold) + " Kristalle",
                "&7Verdient: &6" + Text.num(d.earned) + " " + plugin.currencyName()));
        inv.setItem(15, it(Material.ENCHANTING_TABLE, "&dUpgrades",
                "&7Stufe: &e" + d.upgrade + "&7/&e" + plugin.maxLevel(),
                "&7Drop-Chance (Standard-Erz): &a" + Text.pct(plugin.chance(d, 1.0)) + "%",
                "&7Kontostand: " + balance(d)));

        String title = d.title.isEmpty() ? "&7keiner" : plugin.rewards().titleText(d.title);
        String particle = d.particle.isEmpty() ? "&7keiner" : plugin.rewards().displayName(d.particle);
        inv.setItem(16, it(Material.NAME_TAG, "&eKosmetik",
                "&7Titel: " + title, "&7Partikel: " + particle,
                "&8/crystal title  &7und  &8/crystal particle"));
    }

    // ------------------------------------------------------------------
    // Admin
    // ------------------------------------------------------------------

    private void renderAdmin(Inventory inv) {
        inv.setItem(10, it(Material.COMPARATOR, "&aConfig neu laden", "&7Lädt die config.yml neu."));
        inv.setItem(12, it(Material.WRITABLE_BOOK, "&bDaten jetzt speichern", "&7Schreibt alle Änderungen auf die Platte."));
        inv.setItem(14, it(Material.PAPER, "&eInfo",
                "&7Spieler im Speicher: &f" + plugin.store().all().size(),
                "&7Kristalle: &f" + plugin.crystalList().size(),
                "&7Erze: &f" + plugin.oreCount(),
                " ",
                "&8/crystal give <Spieler> <Kristall> <Anzahl>",
                "&8/crystal coins <give|take|set> <Spieler> <Zahl>"));
    }

    // ------------------------------------------------------------------
    // Klicks
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getInventory())) return;

        PlayerData d = plugin.store().getOrCreate(p);
        long now = System.currentTimeMillis();
        if (now - d.lastClick < 150L) return; // Schutz gegen Mehrfach-Klicks
        d.lastClick = now;

        handle(p, d, m, e.getRawSlot(), e.getClick());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    private void handle(Player p, PlayerData d, Menu m, int slot, ClickType click) {
        Inventory inv = m.inv;
        ItemStack clicked = inv.getItem(slot);
        if (clicked == null || clicked.getType().name().endsWith("_STAINED_GLASS_PANE")) return;

        if (slot == back(inv)) {
            if (m.type == Type.MAIN) {
                p.closeInventory();
            } else if (m.type == Type.CONFIRM) {
                open(p, Type.SHOP, "");
            } else {
                open(p, Type.MAIN, "");
            }
            plugin.playSound(p, "ui.button.click", 0.5f, 1.0f);
            return;
        }

        switch (m.type) {
            case MAIN -> {
                if (slot == 20) open(p, Type.INVENTORY, "");
                else if (slot == 22) open(p, Type.SHOP, "");
                else if (slot == 24) open(p, Type.UPGRADES, "");
                else if (slot == 29) open(p, Type.COLLECTION, "");
                else if (slot == 31) open(p, Type.TOP, "total");
                else if (slot == 33) open(p, Type.STATS, "");
                else if (slot == 38) open(p, Type.CLAIMS, "");
                else return;
                plugin.playSound(p, "ui.button.click", 0.5f, 1.2f);
            }
            case SHOP -> clickShop(p, d, m, slot, click);
            case CONFIRM -> clickConfirm(p, d, m, slot);
            case UPGRADES -> clickUpgrade(p, d, m, slot);
            case TOP -> {
                int[] slots = {1, 3, 5, 7};
                for (int i = 0; i < 4; i++) {
                    if (slots[i] == slot) {
                        open(p, Type.TOP, TOP_CATS[i]);
                        plugin.playSound(p, "ui.button.click", 0.5f, 1.2f);
                        return;
                    }
                }
            }
            case ADMIN -> clickAdmin(p, m, slot);
            case CLAIMS -> clickClaims(p, slot);
            default -> { }
        }
    }

    private void clickShop(Player p, PlayerData d, Menu m, int slot, ClickType click) {
        List<Crystal> list = plugin.crystalList();
        if (slot == 29) {
            open(p, Type.CONFIRM, "*");
            return;
        }
        int idx = slot - 10;
        if (idx < 0 || idx >= list.size()) return;
        Crystal c = list.get(idx);

        if (click.isRightClick()) {
            if (plugin.items().count(p, c) <= 0) {
                plugin.send(p, "nothing-to-sell");
                return;
            }
            open(p, Type.CONFIRM, c.id);
            return;
        }
        long[] r = sell(p, d, c, 1);
        if (r[0] <= 0) {
            plugin.send(p, "nothing-to-sell");
            return;
        }
        payoutCommands(p, r[1]);
        plugin.send(p, "sold-one", "amount", "1", "crystal", c.colored(), "price", Text.num(r[1]));
        plugin.playSound(p, "entity.experience_orb.pickup", 0.6f, 1.2f);
        render(p, d, m);
    }

    private void clickConfirm(Player p, PlayerData d, Menu m, int slot) {
        if (slot == 15) {
            open(p, Type.SHOP, "");
            return;
        }
        if (slot != 11) return;

        long count = 0;
        long pay = 0;
        if (m.data.equals("*")) {
            for (Crystal c : plugin.crystalList()) {
                long[] r = sell(p, d, c, Integer.MAX_VALUE);
                count += r[0];
                pay += r[1];
            }
        } else {
            Crystal c = plugin.crystal(m.data);
            if (c != null) {
                long[] r = sell(p, d, c, Integer.MAX_VALUE);
                count += r[0];
                pay += r[1];
            }
        }
        if (count <= 0) {
            plugin.send(p, "nothing-to-sell");
        } else {
            payoutCommands(p, pay);
            plugin.send(p, "sold-all", "amount", Text.num(count), "price", Text.num(pay));
            plugin.playSound(p, "entity.player.levelup", 0.6f, 1.4f);
        }
        open(p, Type.SHOP, "");
    }

    private void clickUpgrade(Player p, PlayerData d, Menu m, int slot) {
        int n = Math.min(7, plugin.maxLevel());
        int start = 9 + (9 - n) / 2;
        int lvl = slot - start + 1;
        if (lvl < 1 || lvl > n) return;

        if (lvl <= d.upgrade) {
            plugin.send(p, "upgrade-owned");
            return;
        }
        if (lvl != d.upgrade + 1) {
            plugin.send(p, "upgrade-locked", "level", String.valueOf(d.upgrade + 1));
            return;
        }
        long price = plugin.upgradePrice(lvl);
        if (d.coins < price) {
            plugin.send(p, "not-enough", "missing", Text.num(price - d.coins));
            return;
        }
        d.coins -= price;
        d.upgrade = lvl;
        d.dirty = true;
        plugin.send(p, "upgrade-bought", "level", String.valueOf(lvl), "bonus", Text.pct(plugin.upgradeBonus(lvl)));
        plugin.playSound(p, "entity.player.levelup", 0.7f, 1.2f);
        render(p, d, m);
    }

    private void clickAdmin(Player p, Menu m, int slot) {
        if (!p.hasPermission("crystalhunt.admin")) {
            plugin.send(p, "no-permission");
            p.closeInventory();
            return;
        }
        if (slot == 10) {
            plugin.reloadConfig();
            plugin.loadSettings();
            plugin.send(p, "reloaded");
        } else if (slot == 12) {
            plugin.store().saveDirty(false);
            plugin.send(p, "saved");
        }
    }

    // ------------------------------------------------------------------
    // Chunk-Claims
    // ------------------------------------------------------------------

    private void renderClaims(Player p, PlayerData d, Inventory inv) {
        Claims cl = plugin.claims();
        Claims.Claim c = cl.at(p.getLocation());
        boolean mine = c != null && c.owner.equals(p.getUniqueId());
        int owned = cl.countOf(p.getUniqueId());
        int cx = p.getLocation().getBlockX() >> 4;
        int cz = p.getLocation().getBlockZ() >> 4;
        String cur = plugin.currencySymbol() + " ";

        inv.setItem(4, it(Material.GOLD_INGOT, balance(d),
                "&7Deine Chunks: &e" + owned + "&7/&e" + cl.maxClaims(),
                "&7Nächster Chunk: &6" + cur + Text.num(cl.price(owned))));

        if (c == null) {
            inv.setItem(10, it(Material.GRASS_BLOCK, "&a» Chunk claimen",
                    "&7Chunk: &f" + cx + ", " + cz,
                    "&7Preis: &6" + cur + Text.num(cl.price(owned)),
                    " ", "&eKlicke zum Claimen"));
        } else if (mine) {
            inv.setItem(10, it(Material.TNT_MINECART, "&c» Chunk freigeben",
                    "&7Chunk: &f" + cx + ", " + cz,
                    "&7Rückerstattung: &6" + cur + Text.num(cl.refund(owned - 1)),
                    " ", "&eKlicke zum Freigeben"));
        } else {
            inv.setItem(10, it(Material.BARRIER, "&cChunk belegt",
                    "&7Dieser Chunk gehört &f" + cl.nameOf(c.owner) + "&7."));
        }

        Claims.Flag[] flags = Claims.Flag.values();
        for (int i = 0; i < flags.length; i++) {
            Claims.Flag f = flags[i];
            if (mine) {
                boolean on = c.allowed.contains(f);
                inv.setItem(12 + i, plugin.items().display(f.icon, "&e" + f.label + ": " + cl.stateText(on),
                        Arrays.asList("&7" + f.desc, " ", on ? "&7Aktuell: &aerlaubt" : "&7Aktuell: &ageschützt",
                                "&eKlicke zum Umschalten"), on));
            } else {
                inv.setItem(12 + i, it(Material.GRAY_DYE, "&8" + f.label,
                        "&7Stelle dich in deinen", "&7eigenen Chunk, um das", "&7zu ändern."));
            }
        }

        List<String> trusted = cl.trustedNames(p.getUniqueId());
        List<String> lore = new ArrayList<>();
        lore.add("&7Diese Spieler dürfen in allen");
        lore.add("&7deinen Chunks bauen:");
        if (trusted.isEmpty()) lore.add("&8Niemand");
        for (String n : trusted) lore.add("&f- " + n);
        lore.add(" ");
        lore.add("&8/chunk trust <Name>");
        lore.add("&8/chunk untrust <Name>");
        inv.setItem(19, plugin.items().display(Material.PLAYER_HEAD, "&b» Vertraute Spieler", lore, false));

        inv.setItem(20, it(Material.NETHER_STAR, "&d» Auf alle Chunks anwenden",
                "&7Kopiert die Schalter dieses Chunks", "&7auf alle deine Chunks.", " ", "&eKlicke zum Anwenden"));
        inv.setItem(21, it(Material.SPYGLASS, "&f» Grenzen anzeigen", "&7Zeigt kurz die Chunk-Grenzen."));
    }

    private void clickClaims(Player p, int slot) {
        Claims cl = plugin.claims();
        if (slot == 10) {
            Claims.Claim c = cl.at(p.getLocation());
            if (c == null) cl.claimHere(p);
            else if (c.owner.equals(p.getUniqueId())) cl.unclaimHere(p, false);
            else return;
        } else if (slot >= 12 && slot < 12 + Claims.Flag.values().length) {
            cl.toggle(p, Claims.Flag.values()[slot - 12]);
        } else if (slot == 19) {
            p.closeInventory();
            cl.sendTrusted(p);
            return;
        } else if (slot == 20) {
            cl.applyAll(p);
        } else if (slot == 21) {
            p.closeInventory();
            cl.showBorder(p);
            return;
        } else {
            return;
        }
        open(p, Type.CLAIMS, "");
    }
}
