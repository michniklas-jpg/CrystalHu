package de.crystalhunt;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

/** Globales Glücks-Event: erhöht für alle die Crystal-Drop-Chance um einen Faktor, für eine begrenzte Zeit. */
final class Luck implements Listener {

    private final CrystalHunt plugin;
    private long endAt;
    private long totalMs;
    private double factor = 1.0;
    private BossBar bar;
    private BukkitTask task;

    Luck(CrystalHunt plugin) {
        this.plugin = plugin;
    }

    boolean active() {
        return endAt > System.currentTimeMillis();
    }

    double factor() {
        return active() ? factor : 1.0;
    }

    long remainingSeconds() {
        return Math.max(0L, (endAt - System.currentTimeMillis() + 999L) / 1000L);
    }

    static String time(long seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    void start(int minutes, double f) {
        stop(false);
        factor = f;
        totalMs = minutes * 60_000L;
        endAt = System.currentTimeMillis() + totalMs;
        bar = BossBar.bossBar(Text.c(barText()), 1.0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        for (Player p : Bukkit.getOnlinePlayers()) p.showBossBar(bar);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);

        String msg = Text.fill(plugin.raw("luck-start"), "factor", fmt(f), "minutes", String.valueOf(minutes));
        plugin.getServer().sendMessage(Text.c(plugin.prefix() + msg));
        for (Player p : Bukkit.getOnlinePlayers()) plugin.playSound(p, "entity.player.levelup", 0.8f, 1.2f);
    }

    /** @param announce true = Ende-Nachricht an alle */
    void stop(boolean announce) {
        boolean was = active();
        endAt = 0;
        factor = 1.0;
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
            bar = null;
        }
        if (announce && was) plugin.getServer().sendMessage(Text.c(plugin.prefix() + plugin.raw("luck-end")));
    }

    private void tick() {
        if (!active()) {
            stop(true);
            return;
        }
        bar.name(Text.c(barText()));
        bar.progress((float) Math.max(0.0, Math.min(1.0, (endAt - System.currentTimeMillis()) / (double) totalMs)));
    }

    private String barText() {
        return Text.fill(plugin.raw("luck-bossbar"), "factor", fmt(factor), "time", time(remainingSeconds()));
    }

    static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(java.util.Locale.GERMANY, "%.1f", d);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (active() && bar != null) e.getPlayer().showBossBar(bar);
    }

    void shutdown() {
        if (task != null) task.cancel();
        if (bar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }
}
