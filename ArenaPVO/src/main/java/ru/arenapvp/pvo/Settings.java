package ru.arenapvp.pvo;

import org.bukkit.configuration.ConfigurationSection;

record Settings(int radius, boolean training, int recharge, int delay, int maxActive,
                double speed, int life, int interval, boolean sounds, boolean duelBalance) {
    double interceptorSpeed() { return duelBalance ? speed * .9 : speed; }
    int launchDelay() { return duelBalance ? delay + 15 : delay; }

    static Settings read(ConfigurationSection c) {
        double speed = c.getDouble("speed", 4.5);
        return new Settings(
            Math.clamp(c.getInt("radius-chunks", 32), 1, 64) * 16,
            c.getBoolean("show-training", true),
            Math.clamp(c.getInt("reload-seconds", 15), 1, 600) * 20,
            Math.clamp(c.getInt("launch-delay-ticks", 25), 1, 1200),
            Math.clamp(c.getInt("max-active", 16), 1, 64),
            Double.isFinite(speed) ? Math.clamp(speed, .5, 8) : 4.5,
            Math.clamp(c.getInt("life-seconds", 14), 2, 60) * 20,
            Math.clamp(c.getInt("refresh-ticks", 5), 2, 20),
            c.getBoolean("sounds", true),
            c.getBoolean("duel-balance", true));
    }
}
