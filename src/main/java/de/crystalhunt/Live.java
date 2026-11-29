package de.crystalhunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** /linklive <Link> speichert den Live-Link, /live schickt ihn als klickbare Nachricht an alle. */
final class Live {

    private final CrystalHunt plugin;
    private final File file;
    private String link = "";
    private final Map<UUID, Long> lastLive = new HashMap<>();

    Live(CrystalHunt plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "live.yml");
    }

    void load() {
        if (file.exists()) link = YamlConfiguration.loadConfiguration(file).getString("link", "");
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("link", link);
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("live.yml konnte nicht gespeichert werden: " + ex.getMessage());
        }
    }

    private static boolean valid(String s) {
        String l = s.toLowerCase();
        return (l.startsWith("https://") || l.startsWith("http://")) && l.length() > 10 && !s.contains(" ");
    }

    boolean command(CommandSender sender, Command cmd, String[] args) {
        if (cmd.getName().equalsIgnoreCase("linklive")) {
            if (!sender.hasPermission("crystalhunt.admin")) {
                plugin.send(sender, "no-permission");
                return true;
            }
            if (args.length < 1) {
                plugin.send(sender, "linklive-usage");
                return true;
            }
            if (!valid(args[0])) {
                plugin.send(sender, "linklive-invalid");
                return true;
            }
            link = args[0];
            save();
            plugin.send(sender, "linklive-set", "link", link);
            return true;
        }

        // /live
        if (!sender.hasPermission("crystalhunt.live")) {
            plugin.send(sender, "no-permission");
            return true;
        }
        if (link.isEmpty()) {
            plugin.send(sender, "live-no-link");
            return true;
        }
        String name = sender instanceof Player p ? p.getName() : "Server";
        if (sender instanceof Player p && !p.hasPermission("crystalhunt.admin")) {
            long wait = Math.max(0, plugin.getConfig().getInt("live.cooldown-seconds", 60)) * 1000L;
            long now = System.currentTimeMillis();
            Long last = lastLive.get(p.getUniqueId());
            if (last != null && now - last < wait) {
                plugin.send(sender, "live-cooldown", "seconds", String.valueOf((wait - (now - last) + 999) / 1000));
                return true;
            }
            lastLive.put(p.getUniqueId(), now);
        }

        Component linkComp = Component.text(link, NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(link))
                .hoverEvent(HoverEvent.showText(Component.text("Klicken zum Öffnen", NamedTextColor.GRAY)));
        Component line = Text.c(Text.fill(plugin.raw("live-broadcast"), "player", name)).append(linkComp);
        Component space = Component.empty();
        plugin.getServer().sendMessage(space);
        plugin.getServer().sendMessage(line);
        plugin.getServer().sendMessage(space);

        Title title = Title.title(Text.c(Text.fill(plugin.raw("live-title"), "player", name)),
                Text.c(Text.fill(plugin.raw("live-subtitle"), "player", name)),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            plugin.playSound(p, "entity.experience_orb.pickup", 1.0f, 1.2f);
        }
        return true;
    }
}
