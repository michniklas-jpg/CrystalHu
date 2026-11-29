package de.crystalhunt;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Erzabbau: Kristall-Würfe, Anti-Exploit und Schutz der Crystal-Items. */
final class Mining implements Listener {

    private static final int MAX_TRACKED = 20_000;

    private final CrystalHunt plugin;
    private final Random random = new Random();

    /** Vom Spieler platzierte Erze (kein Kristall-Drop), je Welt, mit Obergrenze. */
    private final Map<UUID, Set<Long>> placed = new HashMap<>();

    Mining(CrystalHunt plugin) {
        this.plugin = plugin;
    }

    private static long key(Block b) {
        return ((long) (b.getX() & 0x3FFFFFF) << 38) | ((long) (b.getZ() & 0x3FFFFFF) << 12) | ((b.getY() + 2048) & 0xFFF);
    }

    private Set<Long> placedSet(UUID world) {
        return placed.computeIfAbsent(world, w -> Collections.newSetFromMap(new LinkedHashMap<Long, Boolean>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
                return size() > MAX_TRACKED;
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (!plugin.isOre(b.getType())) return;
        placedSet(b.getWorld().getUID()).add(key(b));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        Material type = block.getType();
        Double mult = plugin.oreMultiplier(type); // schneller Abbruch für alle anderen Blöcke
        if (mult == null) return;

        // selbst platzierte Erze zählen nicht
        Set<Long> set = placed.get(block.getWorld().getUID());
        if (set != null && set.remove(key(block))) return;

        Player p = e.getPlayer();
        GameMode gm = p.getGameMode();
        if (gm != GameMode.SURVIVAL && gm != GameMode.ADVENTURE) return;
        if (!p.hasPermission("crystalhunt.use")) return;
        if (plugin.isWorldDisabled(block.getWorld().getName())) return;

        PlayerData d = plugin.store().get(p.getUniqueId());
        if (d == null) return;

        double chance = plugin.chance(d, mult, plugin.craftItems().bonusOf(p));
        if (chance <= 0 || random.nextDouble() * 100.0 >= chance) return;

        // Begrenzung pro Minute gegen Maschinen/Makros
        long now = System.currentTimeMillis();
        if (now - d.windowStart > 60_000L) {
            d.windowStart = now;
            d.windowFinds = 0;
        }
        if (d.windowFinds >= plugin.maxFindsPerMinute() * (plugin.luck().active() ? Math.max(1, plugin.getConfig().getInt("luck.find-cap-multiplier", 3)) : 1)) return;
        d.windowFinds++;

        Crystal c = plugin.pickCrystal(random);
        if (c == null) return;
        award(p, d, c, block.getLocation().add(0.5, 0.5, 0.5));
    }

    void award(Player p, PlayerData d, Crystal c, Location at) {
        plugin.items().give(p, plugin.items().crystal(c, 1));

        boolean first = d.count(c.id) == 0;
        d.found.merge(c.id, 1L, Long::sum);
        d.valueCollected += c.value;
        Crystal oldRarest = plugin.crystal(d.rarest);
        if (oldRarest == null || c.index > oldRarest.index) {
            d.rarest = c.id;
            d.rarestAt = System.currentTimeMillis();
        }
        d.dirty = true;

        // Nachricht, Actionbar, Sound, Partikel
        p.sendMessage(Text.c(plugin.prefix() + Text.fill(c.message, "player", p.getName(), "crystal", c.colored())));
        if (c.actionbar) {
            p.sendActionBar(Text.c(Text.fill(plugin.raw("actionbar-found"), "crystal", c.colored())));
        }
        if (!c.sound.isEmpty()) plugin.playSound(p, c.sound, c.volume, c.pitch);
        spawn(at, c.particle, c.particleCount);

        if (!d.particle.isEmpty()) {
            String name = plugin.rewards().particleName(d.particle);
            spawn(at, name, plugin.cosmeticParticleCount());
        }
        if (c.broadcast) {
            plugin.getServer().sendMessage(Text.c(plugin.prefix()
                    + Text.fill(c.broadcastMessage, "player", p.getName(), "crystal", c.colored())));
        }

        if (first) {
            plugin.send(p, "new-discovery", "crystal", c.colored());
            if (plugin.discoveredAll(d)) {
                plugin.send(p, "collection-complete");
                plugin.rewards().onCollectionComplete(p, d);
            }
        }
        plugin.rewards().onFind(p, d, c);
    }

    private void spawn(Location at, String particleName, int count) {
        if (particleName == null || particleName.isEmpty() || count <= 0 || at.getWorld() == null) return;
        try {
            Particle part = Particle.valueOf(particleName.toUpperCase());
            at.getWorld().spawnParticle(part, at, Math.min(count, 40), 0.3, 0.3, 0.3, 0.02);
        } catch (IllegalArgumentException ignored) {
            // ungültiger oder datenpflichtiger Partikel: überspringen
        }
    }

    // ------------------------------------------------------------------
    // Schutz der Crystal-Items und Mystery Crate
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return;

        if (plugin.items().isCrate(item)) {
            e.setCancelled(true);
            if (e.getHand() != EquipmentSlot.HAND) return;
            Player p = e.getPlayer();
            PlayerData d = plugin.store().get(p.getUniqueId());
            if (d == null) return;
            item.setAmount(item.getAmount() - 1);
            plugin.rewards().openCrate(p, d);
            return;
        }
        if (plugin.items().crystalOf(item) != null) {
            e.setCancelled(true); // Kristalle sind nur Sammelobjekte
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUseOnEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        ItemStack item = p.getInventory().getItem(e.getHand());
        if (plugin.items().crystalOf(item) != null || plugin.items().isCrate(item)) e.setCancelled(true);
    }

    /** Kristalle lassen sich nicht in Vanilla-Items umcraften. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        if (e.getRecipe() instanceof org.bukkit.Keyed k && plugin.craftItems().owns(k.getKey())) return;
        for (ItemStack it : e.getInventory().getMatrix()) {
            if (it != null && it.hasItemMeta() && plugin.items().crystalOf(it) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.store().getOrCreate(e.getPlayer());
        plugin.craftItems().discover(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        PlayerData d = plugin.store().get(e.getPlayer().getUniqueId());
        if (d != null) d.lastClick = 0L;
        plugin.gui().forget(e.getPlayer().getUniqueId());
    }
}
