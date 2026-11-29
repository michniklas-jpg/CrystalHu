package de.crystalhunt;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Chunk-Claims: Chunks kosten Crystal-Coins (jeder weitere Chunk mehr), Freunde bekommen per /chunk trust
 * Rechte, und je Chunk lassen sich Explosionen, Creeper, Feuer, PvP und Monster-Spawns umschalten.
 *
 * Performance: Ein Claim-Lookup ist ein einziger HashMap-Zugriff. Gespeichert wird gebündelt und asynchron.
 */
final class Claims implements Listener, TabExecutor {

    static final String BYPASS = "crystalhunt.claim.bypass";

    /** Schalter je Chunk. AN = das Ereignis ist in diesem Chunk erlaubt. */
    enum Flag {
        CREEPER("Creeper-Explosionen", Material.CREEPER_HEAD, "Creeper dürfen hier Blöcke zerstören."),
        EXPLOSIONS("Explosionen", Material.TNT, "TNT, Betten, Kristalle & Co. dürfen Blöcke zerstören."),
        FIRE("Feuer-Ausbreitung", Material.FLINT_AND_STEEL, "Feuer darf sich ausbreiten und Blöcke verbrennen."),
        PVP("PvP", Material.IRON_SWORD, "Spieler dürfen sich hier gegenseitig verletzen."),
        MOBS("Monster-Spawn", Material.ZOMBIE_HEAD, "Monster dürfen hier natürlich spawnen.");

        final String label;
        final Material icon;
        final String desc;

        Flag(String label, Material icon, String desc) {
            this.label = label;
            this.icon = icon;
            this.desc = desc;
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    record Key(String world, int x, int z) {
    }

    static final class Claim {
        final UUID owner;
        final EnumSet<Flag> allowed = EnumSet.noneOf(Flag.class);

        Claim(UUID owner) {
            this.owner = owner;
        }
    }

    private final CrystalHunt plugin;
    private final File file;
    private final Object fileLock = new Object();
    private final Map<Key, Claim> claims = new HashMap<>();
    private final Map<UUID, Set<Key>> byOwner = new HashMap<>();
    private final Map<UUID, Set<UUID>> trusts = new HashMap<>();
    private final Map<UUID, Long> deniedAt = new HashMap<>();
    private boolean dirty;

    Claims(CrystalHunt plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "claims.yml");
    }

    // ------------------------------------------------------------------
    // Einstellungen (live aus der Config, mit Standardwerten für alte Configs)
    // ------------------------------------------------------------------

    boolean enabled() {
        return plugin.getConfig().getBoolean("claims.enabled", true);
    }

    long price(int owned) {
        long base = Math.max(0L, plugin.getConfig().getLong("claims.base-price", 500));
        long inc = Math.max(0L, plugin.getConfig().getLong("claims.price-increase", 250));
        return base + inc * Math.max(0, owned);
    }

    int maxClaims() {
        return Math.max(1, plugin.getConfig().getInt("claims.max-claims", 30));
    }

    long refund(int ownedAfter) {
        int pct = Math.max(0, Math.min(100, plugin.getConfig().getInt("claims.refund-percent", 50)));
        return price(ownedAfter) * pct / 100L;
    }

    private boolean worldAllowed(World w) {
        List<String> list = plugin.getConfig().getStringList("claims.worlds");
        if (list.isEmpty()) return true;
        for (String s : list) if (s.equalsIgnoreCase(w.getName())) return true;
        return false;
    }

    private boolean defaultFor(Flag f) {
        return plugin.getConfig().getBoolean("claims.defaults." + f.id(), false);
    }

    int countOf(UUID id) {
        Set<Key> s = byOwner.get(id);
        return s == null ? 0 : s.size();
    }

    // ------------------------------------------------------------------
    // Zugriff
    // ------------------------------------------------------------------

    Claim at(Location l) {
        if (claims.isEmpty() || l == null || l.getWorld() == null) return null;
        return claims.get(new Key(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4));
    }

    Claim at(Block b) {
        if (claims.isEmpty()) return null;
        return claims.get(new Key(b.getWorld().getName(), b.getX() >> 4, b.getZ() >> 4));
    }

    boolean canBuild(Player p, Claim c) {
        if (c == null) return true;
        UUID id = p.getUniqueId();
        if (c.owner.equals(id)) return true;
        if (p.hasPermission(BYPASS)) return true;
        Set<UUID> t = trusts.get(c.owner);
        return t != null && t.contains(id);
    }

    String nameOf(UUID id) {
        PlayerData pd = plugin.store().get(id);
        if (pd != null && !"?".equals(pd.name)) return pd.name;
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n != null ? n : id.toString().substring(0, 8);
    }

    private UUID resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        for (PlayerData d : plugin.store().all().values()) {
            if (d.name.equalsIgnoreCase(name)) return d.id;
        }
        org.bukkit.OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached == null ? null : cached.getUniqueId();
    }

    List<String> trustedNames(UUID owner) {
        List<String> out = new ArrayList<>();
        Set<UUID> t = trusts.get(owner);
        if (t != null) for (UUID id : t) out.add(nameOf(id));
        return out;
    }

    // ------------------------------------------------------------------
    // Claimen / Freigeben
    // ------------------------------------------------------------------

    void claimHere(Player p) {
        if (!enabled()) {
            plugin.send(p, "claim-disabled");
            return;
        }
        Location l = p.getLocation();
        if (!worldAllowed(l.getWorld())) {
            plugin.send(p, "claim-world");
            return;
        }
        Claim existing = at(l);
        if (existing != null) {
            if (existing.owner.equals(p.getUniqueId())) plugin.send(p, "claim-own");
            else plugin.send(p, "claim-taken", "owner", nameOf(existing.owner));
            return;
        }
        UUID id = p.getUniqueId();
        int owned = countOf(id);
        if (owned >= maxClaims()) {
            plugin.send(p, "claim-limit", "max", String.valueOf(maxClaims()));
            return;
        }
        PlayerData d = plugin.store().getOrCreate(p);
        long cost = price(owned);
        if (d.coins < cost) {
            plugin.send(p, "claim-too-expensive", "price", Text.num(cost), "missing", Text.num(cost - d.coins));
            return;
        }
        d.coins -= cost;
        d.dirty = true;

        Key key = new Key(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4);
        Claim c = new Claim(id);
        for (Flag f : Flag.values()) if (defaultFor(f)) c.allowed.add(f);
        claims.put(key, c);
        byOwner.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(key);
        markDirty();

        plugin.send(p, "claim-success", "x", String.valueOf(key.x()), "z", String.valueOf(key.z()),
                "price", Text.num(cost), "next", Text.num(price(owned + 1)));
        plugin.playSound(p, "entity.player.levelup", 0.7f, 1.4f);
        showBorder(p);
    }

    void unclaimHere(Player p, boolean admin) {
        Location l = p.getLocation();
        Claim c = at(l);
        if (c == null) {
            plugin.send(p, "unclaim-none");
            return;
        }
        boolean mine = c.owner.equals(p.getUniqueId());
        if (!mine && !admin) {
            plugin.send(p, "unclaim-not-yours");
            return;
        }
        Key key = new Key(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4);
        claims.remove(key);
        Set<Key> set = byOwner.get(c.owner);
        if (set != null) {
            set.remove(key);
            if (set.isEmpty()) byOwner.remove(c.owner);
        }
        long back = 0;
        if (mine) {
            back = refund(countOf(c.owner));
            PlayerData d = plugin.store().get(c.owner);
            if (d != null && back > 0) {
                d.coins += back;
                d.dirty = true;
            }
        }
        markDirty();
        plugin.send(p, "unclaim-success", "x", String.valueOf(key.x()), "z", String.valueOf(key.z()),
                "refund", Text.num(back));
        plugin.playSound(p, "block.note_block.bass", 0.7f, 1.0f);
    }

    // ------------------------------------------------------------------
    // Einstellungen je Chunk
    // ------------------------------------------------------------------

    private static String state(boolean on) {
        return on ? "&aAN" : "&cAUS";
    }

    String stateText(boolean on) {
        return state(on);
    }

    void toggle(Player p, Flag f) {
        Claim c = at(p.getLocation());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            plugin.send(p, "settings-not-own");
            return;
        }
        boolean now;
        if (c.allowed.contains(f)) {
            c.allowed.remove(f);
            now = false;
        } else {
            c.allowed.add(f);
            now = true;
        }
        markDirty();
        plugin.send(p, "settings-changed", "setting", f.label, "state", state(now));
        plugin.playSound(p, "ui.button.click", 0.6f, now ? 1.4f : 0.9f);
    }

    void applyAll(Player p) {
        Claim c = at(p.getLocation());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            plugin.send(p, "settings-not-own");
            return;
        }
        Set<Key> mine = byOwner.get(p.getUniqueId());
        int n = 0;
        if (mine != null) {
            for (Key k : mine) {
                Claim o = claims.get(k);
                if (o == null || o == c) continue;
                o.allowed.clear();
                o.allowed.addAll(c.allowed);
                n++;
            }
        }
        markDirty();
        plugin.send(p, "settings-all", "count", String.valueOf(n + 1));
        plugin.playSound(p, "entity.experience_orb.pickup", 0.6f, 1.2f);
    }

    // ------------------------------------------------------------------
    // Trust
    // ------------------------------------------------------------------

    private void trust(Player p, String name) {
        UUID target = resolve(name);
        if (target == null) {
            plugin.send(p, "claim-player-unknown", "player", name);
            return;
        }
        if (target.equals(p.getUniqueId())) {
            plugin.send(p, "trust-self");
            return;
        }
        Set<UUID> t = trusts.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashSet<>());
        if (!t.add(target)) {
            plugin.send(p, "trust-already", "player", nameOf(target));
            return;
        }
        markDirty();
        plugin.send(p, "trust-added", "player", nameOf(target));
        Player online = Bukkit.getPlayer(target);
        if (online != null) plugin.send(online, "trust-notify", "owner", p.getName());
    }

    private void untrust(Player p, String name) {
        Set<UUID> t = trusts.get(p.getUniqueId());
        UUID found = null;
        if (t != null) {
            for (UUID id : t) {
                if (nameOf(id).equalsIgnoreCase(name)) {
                    found = id;
                    break;
                }
            }
        }
        if (found == null) {
            plugin.send(p, "untrust-not", "player", name);
            return;
        }
        t.remove(found);
        if (t.isEmpty()) trusts.remove(p.getUniqueId());
        markDirty();
        plugin.send(p, "untrust-removed", "player", nameOf(found));
    }

    void sendTrusted(Player p) {
        List<String> names = trustedNames(p.getUniqueId());
        if (names.isEmpty()) {
            plugin.send(p, "trust-list-empty");
            return;
        }
        plugin.send(p, "trust-list", "list", String.join("&7, &f", names), "count", String.valueOf(names.size()));
    }

    // ------------------------------------------------------------------
    // Grenzen anzeigen
    // ------------------------------------------------------------------

    void showBorder(Player p) {
        String pn = plugin.getConfig().getString("claims.border-particle", "END_ROD");
        final Particle particle;
        try {
            particle = Particle.valueOf(pn.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return;
        }
        final World world = p.getWorld();
        final int x0 = (p.getLocation().getBlockX() >> 4) << 4;
        final int z0 = (p.getLocation().getBlockZ() >> 4) << 4;
        new BukkitRunnable() {
            int runs = 0;

            @Override
            public void run() {
                if (!p.isOnline() || !p.getWorld().equals(world) || runs++ >= 14) {
                    cancel();
                    return;
                }
                double y = p.getLocation().getY() + 0.6;
                for (int i = 0; i <= 16; i += 2) {
                    for (double dy : new double[]{0.0, 1.2}) {
                        p.spawnParticle(particle, x0 + i, y + dy, z0, 1, 0, 0, 0, 0);
                        p.spawnParticle(particle, x0 + i, y + dy, z0 + 16, 1, 0, 0, 0, 0);
                        p.spawnParticle(particle, x0, y + dy, z0 + i, 1, 0, 0, 0, 0);
                        p.spawnParticle(particle, x0 + 16, y + dy, z0 + i, 1, 0, 0, 0, 0);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 8L);
    }

    // ------------------------------------------------------------------
    // Befehle
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "only-player");
            return true;
        }
        if (!p.hasPermission("crystalhunt.claim")) {
            plugin.send(p, "no-permission");
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("claimchunk")) {
            claimHere(p);
            return true;
        }
        String sub = args.length == 0 ? "settings" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "claim" -> claimHere(p);
            case "unclaim" -> unclaimHere(p, p.hasPermission("crystalhunt.admin"));
            case "settings", "menu" -> plugin.gui().open(p, Gui.Type.CLAIMS, "");
            case "border" -> showBorder(p);
            case "trusted" -> sendTrusted(p);
            case "trust" -> {
                if (args.length < 2) plugin.send(p, "trust-usage");
                else trust(p, args[1]);
            }
            case "untrust" -> {
                if (args.length < 2) plugin.send(p, "untrust-usage");
                else untrust(p, args[1]);
            }
            case "list" -> list(p);
            case "info" -> info(p);
            default -> plugin.send(p, "chunk-help");
        }
        return true;
    }

    private void list(Player p) {
        Set<Key> mine = byOwner.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) {
            plugin.send(p, "claim-list-empty");
            return;
        }
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Key k : mine) {
            if (shown++ >= 25) {
                sb.append("&7 ...");
                break;
            }
            if (sb.length() > 0) sb.append("&7, ");
            sb.append("&f").append(k.world()).append(" &8(").append(k.x() * 16 + 8).append(", ").append(k.z() * 16 + 8).append(")");
        }
        plugin.send(p, "claim-list", "count", String.valueOf(mine.size()), "max", String.valueOf(maxClaims()),
                "list", sb.toString(), "next", Text.num(price(mine.size())));
    }

    private void info(Player p) {
        Claim c = at(p.getLocation());
        int cx = p.getLocation().getBlockX() >> 4;
        int cz = p.getLocation().getBlockZ() >> 4;
        if (c == null) {
            plugin.send(p, "claim-info-free", "x", String.valueOf(cx), "z", String.valueOf(cz),
                    "price", Text.num(price(countOf(p.getUniqueId()))));
            return;
        }
        plugin.send(p, "claim-info", "x", String.valueOf(cx), "z", String.valueOf(cz), "owner", nameOf(c.owner),
                "trusted", String.valueOf(trustedNames(c.owner).size()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!cmd.getName().equalsIgnoreCase("chunk")) return out;
        String cur = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            for (String s : List.of("claim", "unclaim", "settings", "trust", "untrust", "trusted", "list", "info", "border")) {
                if (s.startsWith(cur)) out.add(s);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("trust")) {
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(o.getName());
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("untrust") && sender instanceof Player p) {
            for (String n : trustedNames(p.getUniqueId())) if (n.toLowerCase(Locale.ROOT).startsWith(cur)) out.add(n);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Schutz: Bauen, Abbauen, Benutzen
    // ------------------------------------------------------------------

    private void deny(Player p, Claim c) {
        long now = System.currentTimeMillis();
        Long last = deniedAt.get(p.getUniqueId());
        if (last != null && now - last < 1500L) return;
        deniedAt.put(p.getUniqueId(), now);
        p.sendActionBar(Text.c(Text.fill(plugin.raw("claim-denied"), "owner", nameOf(c.owner))));
    }

    /** true = erlaubt. Sendet sonst die Ablehnung. */
    private boolean check(Player p, Claim c) {
        if (canBuild(p, c)) return true;
        deny(p, c);
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (!check(e.getPlayer(), at(e.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!check(e.getPlayer(), at(e.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_BLOCK && a != Action.PHYSICAL) return;
        if (e.getItem() != null && plugin.items().isCrate(e.getItem())) return;
        Claim c = at(b);
        if (c == null) return;
        if (a == Action.PHYSICAL) {
            // Druckplatten, Farmland-Zertrampeln: nur Spieler ohne Recht stoppen
            if (!canBuild(e.getPlayer(), c)) e.setCancelled(true);
            return;
        }
        if (!check(e.getPlayer(), c)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (!check(e.getPlayer(), at(e.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (!check(e.getPlayer(), at(e.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        if (e.getPlayer() == null) return;
        if (!check(e.getPlayer(), at(e.getEntity().getLocation()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Player p = playerOf(e.getRemover());
        if (p == null) return;
        if (!check(p, at(e.getEntity().getLocation()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (!check(e.getPlayer(), at(e.getRightClicked().getLocation()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        if (!check(e.getPlayer(), at(e.getRightClicked().getLocation()))) e.setCancelled(true);
    }

    private Player playerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (claims.isEmpty()) return;
        Player attacker = playerOf(e.getDamager());
        if (attacker == null) return;
        Entity victim = e.getEntity();
        Claim c = at(victim.getLocation());
        if (c == null) return;

        if (victim instanceof Player vp) {
            if (vp.equals(attacker)) return;
            if (!c.allowed.contains(Flag.PVP) && !attacker.hasPermission(BYPASS)) {
                e.setCancelled(true);
                attacker.sendActionBar(Text.c(plugin.raw("claim-no-pvp")));
            }
            return;
        }
        if (victim instanceof Enemy) return; // Monster dürfen immer bekämpft werden
        if (!check(attacker, c)) e.setCancelled(true);
    }

    // ------------------------------------------------------------------
    // Schutz: Explosionen, Feuer, Monster, Kolben, Flüssigkeiten
    // ------------------------------------------------------------------

    private void filter(List<Block> blocks, Flag flag) {
        if (claims.isEmpty() || blocks.isEmpty()) return;
        blocks.removeIf(b -> {
            Claim c = at(b);
            return c != null && !c.allowed.contains(flag);
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        filter(e.blockList(), e.getEntity() instanceof Creeper ? Flag.CREEPER : Flag.EXPLOSIONS);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        filter(e.blockList(), Flag.EXPLOSIONS);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        Claim c = at(e.getBlock());
        if (c != null && !c.allowed.contains(Flag.FIRE)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Claim c = at(e.getBlock());
        if (c == null) return;
        Player p = e.getPlayer();
        if (p != null) {
            if (!check(p, c)) e.setCancelled(true);
        } else if (!c.allowed.contains(Flag.FIRE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (claims.isEmpty() || !(e.getEntity() instanceof Enemy)) return;
        CreatureSpawnEvent.SpawnReason r = e.getSpawnReason();
        if (r != CreatureSpawnEvent.SpawnReason.NATURAL && r != CreatureSpawnEvent.SpawnReason.REINFORCEMENTS
                && r != CreatureSpawnEvent.SpawnReason.PATROL && r != CreatureSpawnEvent.SpawnReason.RAID) return;
        Claim c = at(e.getLocation());
        if (c != null && !c.allowed.contains(Flag.MOBS)) e.setCancelled(true);
    }

    private boolean crossesBorder(Block pistonBlock, List<Block> moved, BlockFace dir) {
        Claim home = at(pistonBlock);
        UUID homeOwner = home == null ? null : home.owner;
        for (Block b : moved) {
            Claim from = at(b);
            if (from != null && !from.owner.equals(homeOwner)) return true;
            Claim to = at(b.getRelative(dir));
            if (to != null && !to.owner.equals(homeOwner)) return true;
            Claim back = at(b.getRelative(dir.getOppositeFace()));
            if (back != null && !back.owner.equals(homeOwner)) return true;
        }
        Claim head = at(pistonBlock.getRelative(dir));
        return head != null && !head.owner.equals(homeOwner);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (claims.isEmpty()) return;
        if (crossesBorder(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (claims.isEmpty()) return;
        if (crossesBorder(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFluid(BlockFromToEvent e) {
        if (claims.isEmpty()) return;
        Block from = e.getBlock();
        Block to = e.getToBlock();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) return;
        Claim t = at(to);
        if (t == null) return;
        Claim f = at(from);
        if (f == null || !f.owner.equals(t.owner)) e.setCancelled(true);
    }

    // ------------------------------------------------------------------
    // Betreten / Verlassen
    // ------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        if (to == null || claims.isEmpty()) return;
        Location from = e.getFrom();
        if ((from.getBlockX() >> 4) == (to.getBlockX() >> 4) && (from.getBlockZ() >> 4) == (to.getBlockZ() >> 4)) return;
        if (!plugin.getConfig().getBoolean("claims.enter-messages", true)) return;
        Claim a = at(from);
        Claim b = at(to);
        UUID oa = a == null ? null : a.owner;
        UUID ob = b == null ? null : b.owner;
        if (java.util.Objects.equals(oa, ob)) return;
        Player p = e.getPlayer();
        if (b != null) {
            p.sendActionBar(Text.c(Text.fill(plugin.raw(ob.equals(p.getUniqueId()) ? "claim-enter-own" : "claim-enter"),
                    "owner", nameOf(ob))));
        } else {
            p.sendActionBar(Text.c(plugin.raw("claim-leave")));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        deniedAt.remove(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------
    // Speichern / Laden
    // ------------------------------------------------------------------

    private void markDirty() {
        dirty = true;
        save(false);
    }

    void saveIfDirty() {
        if (dirty) save(false);
    }

    void load() {
        claims.clear();
        byOwner.clear();
        trusts.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String line : y.getStringList("claims")) {
            String[] p = line.split(";", -1);
            if (p.length < 4) continue;
            try {
                Key k = new Key(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                Claim c = new Claim(UUID.fromString(p[3]));
                if (p.length >= 5 && !p[4].isEmpty()) {
                    for (String f : p[4].split(",")) {
                        try {
                            c.allowed.add(Flag.valueOf(f.trim().toUpperCase(Locale.ROOT)));
                        } catch (IllegalArgumentException ignored) {
                            // unbekannter Schalter
                        }
                    }
                }
                claims.put(k, c);
                byOwner.computeIfAbsent(c.owner, o -> new LinkedHashSet<>()).add(k);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Ungültiger Claim-Eintrag: " + line);
            }
        }
        if (y.isConfigurationSection("trusts")) {
            for (String owner : y.getConfigurationSection("trusts").getKeys(false)) {
                try {
                    Set<UUID> set = new LinkedHashSet<>();
                    for (String s : y.getStringList("trusts." + owner)) set.add(UUID.fromString(s));
                    if (!set.isEmpty()) trusts.put(UUID.fromString(owner), set);
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("Ungültiger Trust-Eintrag: " + owner);
                }
            }
        }
        plugin.getLogger().info(claims.size() + " Chunk-Claims geladen.");
    }

    void save(boolean sync) {
        if (!dirty && !sync) return;
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Key, Claim> en : claims.entrySet()) {
            StringBuilder flags = new StringBuilder();
            for (Flag f : en.getValue().allowed) {
                if (flags.length() > 0) flags.append(',');
                flags.append(f.id());
            }
            Key k = en.getKey();
            lines.add(k.world() + ";" + k.x() + ";" + k.z() + ";" + en.getValue().owner + ";" + flags);
        }
        y.set("claims", lines);
        for (Map.Entry<UUID, Set<UUID>> en : trusts.entrySet()) {
            List<String> ids = new ArrayList<>();
            for (UUID id : en.getValue()) ids.add(id.toString());
            y.set("trusts." + en.getKey(), ids);
        }
        final String text = y.saveToString();
        Runnable write = () -> {
            synchronized (fileLock) {
                try {
                    File parent = file.getParentFile();
                    if (parent != null) parent.mkdirs();
                    File tmp = new File(file.getPath() + ".tmp");
                    Files.writeString(tmp.toPath(), text, StandardCharsets.UTF_8);
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ex) {
                    plugin.getLogger().warning("claims.yml konnte nicht gespeichert werden: " + ex.getMessage());
                }
            }
        };
        if (sync || !plugin.isEnabled()) write.run();
        else Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
    }
}
