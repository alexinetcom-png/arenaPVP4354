package ru.arenapvp.shahed;

import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;

record Settings(Set<String> worlds, int cooldown, int maxActive,
                double speed, double boost, float turn, int duration, double range, int modelInterval, boolean sound,
                float power, int maxBlocks, double radius, double damage, boolean damagePlayers) {

    static Settings read(ConfigurationSection c) {
        double speed = number(c, "flight.speed", 11, 3, 25);
        return new Settings(
            Set.copyOf(c.getStringList("worlds")),
            Math.clamp(c.getInt("cooldown-seconds", 45), 0, 3600),
            Math.clamp(c.getInt("max-active", 4), 1, 12),
            speed / 20,
            number(c, "flight.boost-speed", 18, speed, 32) / 20,
            (float) number(c, "flight.turn-speed", 180, 30, 360) / 20,
            Math.clamp(c.getInt("flight.duration-seconds", 25), 3, 120) * 20,
            number(c, "flight.range", 96, 10, 256),
            Math.clamp(c.getInt("flight.model-interval", 2), 1, 4),
            c.getBoolean("flight.engine-sound", true),
            (float) number(c, "explosion.power", 3.2, 0.5, 4),
            Math.clamp(c.getInt("explosion.max-blocks", 14), 0, 48),
            number(c, "explosion.block-radius", 2.5, 0, 4),
            number(c, "explosion.max-damage", 12, 0, 40),
            c.getBoolean("explosion.damage-players", true));
    }

    private static double number(ConfigurationSection c, String key, double fallback, double min, double max) {
        double value = c.getDouble(key, fallback);
        return Math.clamp(Double.isFinite(value) ? value : fallback, min, max);
    }
}
