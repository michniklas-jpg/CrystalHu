package de.crystalhunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** /support <Anliegen>: schickt eine Nachricht an alle Team-Mitglieder (Permission crystalhunt.support.receive). */
final class Support {

    private final CrystalHunt plugin;
    private final Map<UUID, Long> last = new HashMap<>();

    Support(CrystalHunt plugin) {
        this.plugin = plugin;
    }

    boolean command(CommandSender sender, String[] args) {
        if (!plugin.getConfig().getBoolean("support.enabled", true)) {
            plugin.send(sender, "support-disabled");
            return true;
        }
        if (!(sender instanceof Player p)) {
            plugin.send(sender, "only-player");
            return true;
        }
        if (!p.hasPermission("crystalhunt.support")) {
            plugin.send(p, "no-permission");
            return true;
        }
        if (args.length == 0) {
            plugin.send(p, "support-usage");
            return true;
        }
        String text = String.join(" ", args).replaceAll("[&§\\r\\n]", "").trim();
        int min = Math.max(1, plugin.getConfig().getInt("support.min-length", 5));
        int max = Math.max(min, plugin.getConfig().getInt("support.max-length", 250));
        if (text.length() < min) {
            plugin.send(p, "support-too-short", "min", String.valueOf(min));
            return true;
        }
        if (text.length() > max) text = text.substring(0, max);

        long wait = Math.max(0, plugin.getConfig().getInt("support.cooldown-seconds", 60)) * 1000L;
        long now = System.currentTimeMillis();
        Long prev = last.get(p.getUniqueId());
        if (prev != null && now - prev < wait && !p.hasPermission("crystalhunt.admin")) {
            plugin.send(p, "support-cooldown", "seconds", String.valueOf((wait - (now - prev) + 999) / 1000));
            return true;
        }
        last.put(p.getUniqueId(), now);

        int online = 0;
        Component line = Text.c(Text.fill(plugin.raw("support-receive"), "player", p.getName(), "message", text))
                .clickEvent(ClickEvent.suggestCommand("/msg " + p.getName() + " "))
                .hoverEvent(HoverEvent.showText(Component.text("Klicken, um zu antworten", NamedTextColor.GRAY)));
        for (Player t : Bukkit.getOnlinePlayers()) {
            if (t.hasPermission("crystalhunt.support.receive")) {
                t.sendMessage(Component.empty());
                t.sendMessage(Text.c(plugin.prefix()).append(line));
                t.sendMessage(Component.empty());
                plugin.playSound(t, "entity.experience_orb.pickup", 1.0f, 0.8f);
                online++;
            }
        }
        plugin.send(p, online > 0 ? "support-sent" : "support-sent-offline");
        plugin.getLogger().info("[Support] " + p.getName() + ": " + text);
        logToFile(p.getName(), text);
        webhook(p.getName(), text);
        return true;
    }

    private void logToFile(String player, String text) {
        if (!plugin.getConfig().getBoolean("support.log-file", true)) return;
        String entry = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + " " + player + ": " + text
                + System.lineSeparator();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Path file = plugin.getDataFolder().toPath().resolve("support.log");
                Files.createDirectories(file.getParent());
                Files.writeString(file, entry, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ex) {
                plugin.getLogger().warning("support.log konnte nicht geschrieben werden: " + ex.getMessage());
            }
        });
    }

    private void webhook(String player, String text) {
        String url = plugin.getConfig().getString("support.discord-webhook", "");
        if (url == null || !url.startsWith("https://")) return;
        String content = ("**Support** von `" + player + "`: " + text).replace("@", "@​");
        String json = "{\"content\":\"" + escape(content) + "\"}";
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() >= 300) plugin.getLogger().warning("Discord-Webhook antwortete mit " + res.statusCode());
            } catch (Exception ex) {
                plugin.getLogger().warning("Discord-Webhook fehlgeschlagen: " + ex.getMessage());
            }
        });
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> { }
                default -> {
                    if (c < 0x20) sb.append(' ');
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }
}
