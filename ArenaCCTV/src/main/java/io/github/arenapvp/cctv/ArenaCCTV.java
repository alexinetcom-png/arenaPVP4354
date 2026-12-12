package io.github.arenapvp.cctv;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArenaCCTV extends JavaPlugin implements TabExecutor {
    static final String ADMIN = "arenacctv.admin";
    static final String VIEW = "arenacctv.view";
    private CctvStorage storage;
    private CameraModels models;
    private CameraView view;
    private CctvMenu menu;
    private Map<String, Camera> cameras;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        storage = new CctvStorage(getDataFolder().toPath());
        try {
            cameras = storage.cameras();
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            getLogger().log(Level.SEVERE, "Не удалось прочитать камеры из cameras.yml.", error);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        models = new CameraModels(this);
        view = new CameraView(this, storage, models);
        menu = new CctvMenu(this, view);
        var manager = Bukkit.getPluginManager();
        manager.registerEvents(models, this);
        manager.registerEvents(view, this);
        manager.registerEvents(menu, this);
        var command = Objects.requireNonNull(getCommand("cctv"));
        command.setExecutor(this);
        command.setTabCompleter(this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            models.offer(player);
            view.recover(player);
        }
        Bukkit.getScheduler().runTaskTimer(this, view::tick, 1, 1);
    }

    @Override
    public void onDisable() {
        if (view != null) {
            view.close();
        }
        if (models != null) {
            models.close();
        }
    }

    Map<String, Camera> cameras() {
        return cameras;
    }

    boolean canView(Player player, Camera camera) {
        return player.hasPermission(ADMIN) || player.hasPermission(VIEW)
                && (!camera.restricted() || player.hasPermission("arenacctv.camera." + camera.id()));
    }

    void beginInstall(Player player) {
        if (!player.hasPermission(ADMIN)) {
            error(player, "У тебя нет прав на установку камеры.");
            return;
        }
        var ray = player.rayTraceBlocks(6, FluidCollisionMode.NEVER);
        if (ray == null || ray.getHitBlock() == null || !ray.getHitBlock().getType().isSolid()) {
            error(player, "Наведи прицел на вертикальную сторону стены в пределах 6 блоков.");
            return;
        }
        Camera.Face face = Arrays.stream(Camera.Face.values()).filter(value -> value.block == ray.getHitBlockFace())
                .findFirst().orElse(null);
        if (face == null) {
            error(player, "Выбери боковую сторону блока.");
            return;
        }
        var block = ray.getHitBlock();
        String id;
        do {
            id = "cam-" + UUID.randomUUID().toString().substring(0, 8);
        } while (cameras.containsKey(id));
        var spot = new Camera(id, "", block.getWorld().getUID(), block.getX(), block.getY(), block.getZ(), face, false);
        menu.install(player, spot, "", null);
    }

    String install(Player player, Camera spot, String entered) {
        String name = entered.strip();
        if (name.isEmpty() || name.length() > 40 || name.codePoints().anyMatch(Character::isISOControl)) {
            return "Введи название камеры длиной от 1 до 40 символов.";
        }
        var world = spot.world();
        if (world == null || !world.equals(player.getWorld())
                || spot.offset(world, .50).distanceSquared(player.getEyeLocation()) > 49
                || !CameraView.supported(spot, world)
                || !spot.offset(world, 1.14).getBlock().isPassable()) {
            return "Место недоступно. Проверь стену и место перед объективом.";
        }
        for (Camera existing : cameras.values()) {
            if (existing.name().equalsIgnoreCase(name)) {
                return "Камера с таким названием уже есть.";
            }
            if (existing.worldId().equals(spot.worldId()) && existing.x() == spot.x()
                    && existing.y() == spot.y() && existing.z() == spot.z() && existing.face() == spot.face()) {
                return "На этой стороне стены уже установлена камера.";
            }
        }
        var camera = new Camera(spot.id(), name, spot.worldId(), spot.x(), spot.y(), spot.z(), spot.face(), false);
        var next = new LinkedHashMap<>(cameras);
        next.put(camera.id(), camera);
        if (!commit(next)) {
            return "Изменения не сохранены. Подробности в консоли сервера.";
        }
        view.refresh(camera);
        return null;
    }

    boolean toggle(Camera camera) {
        if (!camera.equals(cameras.get(camera.id()))) {
            return false;
        }
        var next = new LinkedHashMap<>(cameras);
        next.put(camera.id(), camera.withRestricted(!camera.restricted()));
        return commit(next);
    }

    boolean remove(Camera camera) {
        if (!camera.equals(cameras.get(camera.id()))) {
            return false;
        }
        var next = new LinkedHashMap<>(cameras);
        next.remove(camera.id());
        if (!commit(next)) {
            return false;
        }
        view.forget(camera.id());
        return true;
    }

    private boolean commit(Map<String, Camera> next) {
        try {
            storage.saveCameras(next);
            cameras = next;
            return true;
        } catch (IOException error) {
            getLogger().log(Level.WARNING, "Не удалось сохранить камеры.", error);
            return false;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Открой /cctv из игры.");
            return true;
        }
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("exit")) {
            view.exit(player, true);
            return true;
        }
        if (!player.hasPermission(VIEW) && !player.hasPermission(ADMIN)) {
            error(player, "У тебя нет доступа к камерам.");
            return true;
        }
        if (view.isWatching(player)) {
            error(player, "Нажми Shift или введи /cctv exit для выхода.");
            return true;
        }
        switch (action) {
            case "" -> menu.list(player, 0, null);
            case "install" -> beginInstall(player);
            default -> tell(player, "/cctv — меню · /cctv install — установка · /cctv exit — выход");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        var commands = new ArrayList<>(List.of("exit"));
        if (sender.hasPermission(ADMIN)) {
            commands.add("install");
        }
        return commands.stream().filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }

    static void tell(Player player, String message) {
        player.sendMessage(Component.text("[Камеры] ", NamedTextColor.AQUA).append(Component.text(message)));
    }

    static void error(Player player, String message) {
        player.sendMessage(Component.text("[Камеры] ", NamedTextColor.AQUA)
                .append(Component.text(message, NamedTextColor.RED)));
    }
}
