package io.github.arenapvp.cctv;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

final class CctvStorage {
    private final Path folder;

    record ReturnPoint(UUID world, double x, double y, double z, float yaw, float pitch,
                       GameMode mode, boolean allowFlight, boolean flying) {
        static ReturnPoint capture(Player player) {
            Location location = player.getLocation();
            return new ReturnPoint(player.getWorld().getUID(), location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch(), player.getGameMode(), player.getAllowFlight(), player.isFlying());
        }

        Location location() {
            var target = Bukkit.getWorld(world);
            return target == null ? null : new Location(target, x, y, z, yaw, pitch);
        }
    }

    CctvStorage(Path folder) {
        this.folder = folder;
    }

    Map<String, Camera> cameras() throws IOException, InvalidConfigurationException {
        var result = new LinkedHashMap<String, Camera>();
        var yaml = read(folder.resolve("cameras.yml"));
        var entries = yaml.getConfigurationSection("cameras");
        if (entries == null) {
            if (yaml.contains("cameras")) {
                throw new InvalidConfigurationException("Некорректный раздел cameras");
            }
            return result;
        }
        for (String id : entries.getKeys(false)) {
            var section = entries.getConfigurationSection(id);
            if (section == null || !id.matches("[a-z0-9-]{1,24}")) {
                throw new InvalidConfigurationException("Некорректный ID камеры: " + id);
            }
            String name = required(section, "name");
            if (name.length() > 40 || !section.isInt("x") || !section.isInt("y") || !section.isInt("z")) {
                throw new InvalidConfigurationException("Некорректные данные камеры: " + id);
            }
            result.put(id, new Camera(id, name, UUID.fromString(required(section, "world")),
                    section.getInt("x"), section.getInt("y"), section.getInt("z"),
                    Camera.Face.valueOf(required(section, "face")), section.getBoolean("restricted")));
        }
        return result;
    }

    void saveCameras(Map<String, Camera> cameras) throws IOException {
        var yaml = new YamlConfiguration();
        var entries = yaml.createSection("cameras");
        cameras.forEach((id, camera) -> {
            var section = entries.createSection(id);
            section.set("name", camera.name());
            section.set("world", camera.worldId().toString());
            section.set("x", camera.x());
            section.set("y", camera.y());
            section.set("z", camera.z());
            section.set("face", camera.face().name());
            section.set("restricted", camera.restricted());
        });
        write(folder.resolve("cameras.yml"), yaml);
    }

    ReturnPoint returnPoint(UUID player) throws IOException, InvalidConfigurationException {
        Path file = path(player);
        if (Files.notExists(file)) {
            return null;
        }
        var yaml = read(file);
        for (String field : new String[] {"x", "y", "z", "yaw", "pitch"}) {
            if (!(yaml.get(field) instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                throw new InvalidConfigurationException("Некорректное поле " + field);
            }
        }
        return new ReturnPoint(UUID.fromString(required(yaml, "world")), yaml.getDouble("x"), yaml.getDouble("y"),
                yaml.getDouble("z"), (float) yaml.getDouble("yaw"), (float) yaml.getDouble("pitch"),
                GameMode.valueOf(required(yaml, "mode")), yaml.getBoolean("allow-flight"), yaml.getBoolean("flying"));
    }

    void saveReturn(UUID player, ReturnPoint point) throws IOException {
        var yaml = new YamlConfiguration();
        yaml.set("world", point.world().toString());
        yaml.set("x", point.x());
        yaml.set("y", point.y());
        yaml.set("z", point.z());
        yaml.set("yaw", point.yaw());
        yaml.set("pitch", point.pitch());
        yaml.set("mode", point.mode().name());
        yaml.set("allow-flight", point.allowFlight());
        yaml.set("flying", point.flying());
        write(path(player), yaml);
    }

    void clearReturn(UUID player) throws IOException {
        Files.deleteIfExists(path(player));
    }

    private Path path(UUID uuid) {
        return folder.resolve("viewers").resolve(uuid + ".yml");
    }

    private static String required(ConfigurationSection section, String field) throws InvalidConfigurationException {
        String value = section.getString(field);
        if (value == null || value.isBlank()) {
            throw new InvalidConfigurationException("Отсутствует поле " + field);
        }
        return value;
    }

    private static YamlConfiguration read(Path path) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        if (Files.exists(path)) {
            yaml.load(path.toFile());
        }
        return yaml;
    }

    private static void write(Path destination, YamlConfiguration content) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), "cctv-", ".tmp");
        try {
            content.save(temporary.toFile());
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
