package io.github.arenapvp.cctv;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

final class CameraView implements Listener {
    private static final float SPEED = 2.5f;
    private static final float PAN_LIMIT = 85;
    private static final float TILT_LIMIT = 70;
    private static final double EYE_DISTANCE = 1.14;

    private record ChunkKey(World world, int x, int z) {
        static ChunkKey at(Location location) {
            return new ChunkKey(location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
        }
    }

    private record Viewer(String id, CctvStorage.ReturnPoint origin, Set<ChunkKey> tickets) {}
    private record Pose(float pan, float tilt) {
        float yaw(Camera camera) {
            return Location.normalizeYaw(camera.face().yaw + pan);
        }
    }

    private final ArenaCCTV plugin;
    private final CctvStorage storage;
    private final CameraModels models;
    private final Map<UUID, Viewer> watching = new LinkedHashMap<>();
    private final Map<String, Pose> poses = new HashMap<>();
    private final Map<ChunkKey, Integer> tickets = new HashMap<>();
    private final Set<UUID> internal = new HashSet<>();
    private int tick;

    CameraView(ArenaCCTV plugin, CctvStorage storage, CameraModels models) {
        this.plugin = plugin;
        this.storage = storage;
        this.models = models;
    }

    boolean isWatching(Player player) {
        return watching.containsKey(player.getUniqueId());
    }

    void open(Player player, Camera camera) {
        if (!plugin.canView(player, camera)) {
            ArenaCCTV.error(player, "У тебя нет доступа к этой камере.");
            return;
        }
        if (isWatching(player) || player.isInsideVehicle() || player.isDead() || player.getSpectatorTarget() != null) {
            ArenaCCTV.error(player, "Сначала выйди из текущего просмотра или транспорта.");
            return;
        }

        UUID id = player.getUniqueId();
        World world = camera.world();
        if (world == null) {
            ArenaCCTV.error(player, "Мир камеры недоступен.");
            return;
        }

        var origin = CctvStorage.ReturnPoint.capture(player);
        Set<ChunkKey> reserved = new HashSet<>();
        reserved.add(ChunkKey.at(camera.offset(world, 0)));
        reserved.add(ChunkKey.at(camera.offset(world, EYE_DISTANCE)));
        reserved.forEach(this::acquire);
        if (!supported(camera, world) || !camera.offset(world, EYE_DISTANCE).getBlock().isPassable()) {
            reserved.forEach(this::release);
            ArenaCCTV.error(player, "Камера недоступна. Проверь стену и место перед объективом.");
            return;
        }
        try {
            if (storage.returnPoint(id) != null) {
                reserved.forEach(this::release);
                ArenaCCTV.error(player, "Сначала восстанови прошлую точку через /cctv exit.");
                return;
            }
            storage.saveReturn(id, origin);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            reserved.forEach(this::release);
            plugin.getLogger().log(Level.WARNING, "Не удалось записать точку возврата игрока " + id, error);
            ArenaCCTV.error(player, "Просмотр недоступен. Не удалось сохранить точку возврата.");
            return;
        }

        var session = new Viewer(camera.id(), origin, Set.copyOf(reserved));
        watching.put(id, session);
        boolean entered;
        try {
            internal.add(id);
            player.setGameMode(GameMode.SPECTATOR);
            entered = player.getGameMode() == GameMode.SPECTATOR
                    && player.teleport(viewLocation(player, camera));
        } finally {
            internal.remove(id);
        }
        if (!entered) {
            exit(player, false);
            ArenaCCTV.error(player, "Сервер отклонил переключение на камеру.");
            return;
        }
        ArenaCCTV.tell(player, "Камера «" + camera.name() + "». WASD — поворот, Shift — выход.");
        refresh(camera);
    }

    void exit(Player player, boolean notify) {
        UUID id = player.getUniqueId();
        Viewer active = watching.get(id);
        CctvStorage.ReturnPoint origin;
        try {
            origin = active == null ? storage.returnPoint(id) : active.origin();
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            plugin.getLogger().log(Level.WARNING, "Не удалось прочитать точку возврата игрока " + id, error);
            if (notify) {
                ArenaCCTV.error(player, "Точка возврата не читается. Сообщи администратору.");
            }
            return;
        }
        if (origin == null) {
            if (notify) {
                ArenaCCTV.error(player, "Ты сейчас не смотришь камеру.");
            }
            return;
        }
        if (!restore(player, origin)) {
            if (notify) {
                ArenaCCTV.error(player, "Сервер отклонил возврат. Попробуй /cctv exit ещё раз.");
            }
            return;
        }
        detach(id);
        player.saveData();
        try {
            storage.clearReturn(id);
        } catch (IOException error) {
            plugin.getLogger().log(Level.WARNING, "Не удалось закрыть запись о просмотре игрока " + id, error);
        }
        if (notify) {
            ArenaCCTV.tell(player, "Просмотр завершён.");
        }
    }

    private boolean restore(Player player, CctvStorage.ReturnPoint origin) {
        UUID id = player.getUniqueId();
        Location target = origin.location();
        if (target == null) {
            target = Bukkit.getWorlds().getFirst().getSpawnLocation();
        }
        try {
            internal.add(id);
            if (!samePosition(player.getLocation(), target) && !player.teleport(target)) {
                return false;
            }
            player.setGameMode(origin.mode());
            if (player.getGameMode() != origin.mode()) {
                return false;
            }
            player.setAllowFlight(origin.allowFlight());
            if (origin.allowFlight()) {
                player.setFlying(origin.flying());
            }
            player.setFallDistance(0);
            player.setRotation(target.getYaw(), target.getPitch());
            return true;
        } finally {
            internal.remove(id);
        }
    }

    private void detach(UUID id) {
        Viewer active = watching.remove(id);
        if (active != null) {
            active.tickets().forEach(this::release);
        }
    }

    private void acquire(ChunkKey key) {
        int count = tickets.getOrDefault(key, 0);
        if (count == 0) {
            key.world().addPluginChunkTicket(key.x(), key.z(), plugin);
        }
        tickets.put(key, count + 1);
    }

    private void release(ChunkKey key) {
        int count = tickets.getOrDefault(key, 0);
        if (count <= 1) {
            key.world().removePluginChunkTicket(key.x(), key.z(), plugin);
            tickets.remove(key);
        } else {
            tickets.put(key, count - 1);
        }
    }

    void tick() {
        tick++;
        if (tick % 20 == 0) {
            plugin.cameras().values().forEach(this::refresh);
        }
        if (watching.isEmpty()) {
            return;
        }
        var controlled = new HashSet<String>();
        var next = new HashMap<String, Pose>();
        var departing = new ArrayList<Player>();
        for (var entry : watching.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            Camera camera = plugin.cameras().get(entry.getValue().id());
            if (camera == null || !plugin.canView(player, camera) || !supported(camera, camera.world())) {
                if (tick % 20 == 0) {
                    departing.add(player);
                }
                continue;
            }
            if (!controlled.add(camera.id())) {
                continue;
            }
            var input = player.getCurrentInput();
            Pose pose = pose(camera);
            int pan = (input.isRight() ? 1 : 0) - (input.isLeft() ? 1 : 0);
            int tilt = (input.isBackward() ? 1 : 0) - (input.isForward() ? 1 : 0);
            var rotated = new Pose(Math.clamp(pose.pan() + pan * SPEED, -PAN_LIMIT, PAN_LIMIT),
                    Math.clamp(pose.tilt() + tilt * SPEED, -TILT_LIMIT, TILT_LIMIT));
            if (!pose.equals(rotated)) {
                next.put(camera.id(), rotated);
                poses.put(camera.id(), rotated);
                models.rotate(camera.id(), rotated.yaw(camera), rotated.tilt());
            }
        }
        for (var entry : watching.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Camera camera = plugin.cameras().get(entry.getValue().id());
            if (player != null && camera != null && next.containsKey(camera.id())) {
                Pose pose = next.get(camera.id());
                player.setRotation(pose.yaw(camera), pose.tilt());
            }
        }
        departing.forEach(player -> exit(player, false));
    }

    void refresh(Camera camera) {
        Pose pose = pose(camera);
        models.refresh(camera, pose.yaw(camera), pose.tilt());
    }

    private Pose pose(Camera camera) {
        return poses.getOrDefault(camera.id(), new Pose(0, 0));
    }

    private Location viewLocation(Player player, Camera camera) {
        Pose pose = pose(camera);
        Location location = camera.offset(camera.world(), EYE_DISTANCE).subtract(0, player.getEyeHeight(), 0);
        location.setYaw(pose.yaw(camera));
        location.setPitch(pose.tilt());
        return location;
    }

    static boolean supported(Camera camera, World world) {
        if (world == null || !world.isChunkLoaded(camera.x() >> 4, camera.z() >> 4)) {
            return false;
        }
        Location anchor = camera.offset(world, .71);
        return world.isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)
                && world.getBlockAt(camera.x(), camera.y(), camera.z()).getType().isSolid();
    }

    private static boolean samePosition(Location actual, Location target) {
        return actual != null && target != null && actual.getWorld().equals(target.getWorld())
                && actual.distanceSquared(target) < 0.000025;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Viewer session = watching.get(player.getUniqueId());
        if (session == null || internal.contains(player.getUniqueId())) {
            return;
        }
        Camera camera = plugin.cameras().get(session.id());
        if (camera == null || camera.world() == null) {
            event.setCancelled(true);
            return;
        }
        Location expected = viewLocation(player, camera);
        Location to = event.getTo();
        if (to == null || !samePosition(to, expected)
                || Math.abs(Location.normalizeYaw(to.getYaw() - expected.getYaw())) > .5f
                || Math.abs(to.getPitch() - expected.getPitch()) > .5f) {
            event.setTo(expected);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Viewer session = watching.get(player.getUniqueId());
        if (session == null || internal.contains(player.getUniqueId())) {
            return;
        }
        Camera camera = plugin.cameras().get(session.id());
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN || camera == null
                || camera.world() == null || !samePosition(event.getTo(), viewLocation(player, camera))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent event) {
        if (isWatching(event.getPlayer()) && !internal.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpectate(PlayerStartSpectatingEntityEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        Player player = event.getPlayer();
        if (event.getInput().isSneak() && isWatching(player)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (isWatching(player)) {
                    exit(player, true);
                }
            });
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    void recover(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !isWatching(player)) {
                exit(player, false);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (isWatching(player)) {
            exit(player, false);
            detach(player.getUniqueId());
        }
    }

    void forget(String cameraId) {
        var viewers = watching.entrySet().stream()
                .filter(entry -> entry.getValue().id().equals(cameraId)).map(Map.Entry::getKey).toList();
        for (UUID id : viewers) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                exit(player, true);
            }
        }
        poses.remove(cameraId);
        models.remove(cameraId);
    }

    void close() {
        for (UUID id : Set.copyOf(watching.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                exit(player, false);
            }
            detach(id);
        }
    }
}
