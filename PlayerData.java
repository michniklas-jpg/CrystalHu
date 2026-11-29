package de.crystalhunt;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Alle gespeicherten Daten eines Spielers (liegen komplett im Arbeitsspeicher). */
final class PlayerData {
    final UUID id;
    String name = "?";
    final Map<String, Long> found = new HashMap<>();
    long coins;
    int upgrade;
    long valueCollected;
    long sold;
    long earned;
    String rarest = "";
    long rarestAt;
    final Set<String> titles = new LinkedHashSet<>();
    final Set<String> particles = new LinkedHashSet<>();
    final Set<String> rewards = new LinkedHashSet<>();
    String title = "";
    String particle = "";
    boolean dirty;

    // nicht gespeichert: Begrenzung der Funde pro Minute
    long windowStart;
    int windowFinds;
    long lastClick;

    PlayerData(UUID id) {
        this.id = id;
    }

    long total() {
        long t = 0;
        for (long v : found.values()) t += v;
        return t;
    }

    long count(String crystalId) {
        return found.getOrDefault(crystalId, 0L);
    }
}
