package de.crystalhunt;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;

import java.util.List;

/** Ein Kristall-Typ aus der config.yml. */
final class Crystal {
    final String id;
    final int index;
    final String name;
    final String color;
    final Material material;
    final NamespacedKey model;
    final List<String> lore;
    final long value;
    final double weight;
    final boolean glow;
    final String sound;
    final float volume;
    final float pitch;
    final String particle;
    final int particleCount;
    final boolean actionbar;
    final boolean broadcast;
    final String message;
    final String broadcastMessage;

    Crystal(String id, int index, String name, String color, Material material, NamespacedKey model,
            List<String> lore, long value, double weight, boolean glow, String sound, float volume,
            float pitch, String particle, int particleCount, boolean actionbar, boolean broadcast,
            String message, String broadcastMessage) {
        this.id = id;
        this.index = index;
        this.name = name;
        this.color = color;
        this.material = material;
        this.model = model;
        this.lore = lore;
        this.value = value;
        this.weight = weight;
        this.glow = glow;
        this.sound = sound;
        this.volume = volume;
        this.pitch = pitch;
        this.particle = particle;
        this.particleCount = particleCount;
        this.actionbar = actionbar;
        this.broadcast = broadcast;
        this.message = message;
        this.broadcastMessage = broadcastMessage;
    }

    /** Farbiger Name, z. B. "&bRare Crystal". */
    String colored() {
        return color + name;
    }
}
