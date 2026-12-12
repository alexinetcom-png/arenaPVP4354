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
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

final class CameraView implements Listener {
    private static final float SPEED = 2.5f;
    private static final float PAN_LIMIT = 85;
    private static final float TILT_LIMIT = 70;
    private static final int MAX_VIEWERS = 8;
    static final double EYE_DISTANCE = 1.14;

    private record ChunkKey(World world, ChunkPos position) {}

    private record Viewer(String id, RemoteScene scene, Set<ChunkKey> tickets, int startedAt) {}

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
        if (isWatching(player) || player.isInsideVehicle() || player.isDead() || player.isSleeping()
                || player.isGliding() || player.getGameMode() == GameMode.SPECTATOR) {
            ArenaCCTV.error(player, "Открой камеру, когда стоишь на месте вне транспорта и режима наблюдателя.");
            return;
        }
        if (watching.size() >= MAX_VIEWERS) {
            ArenaCCTV.error(player, "Все места просмотра заняты. Попробуй чуть позже.");
            return;
        }

        World world = camera.world();
        if (world == null || !world.equals(player.getWorld())) {
            ArenaCCTV.error(player, "Эту камеру можно смотреть, находясь в том же мире.");
            return;
        }

        UUID id = player.getUniqueId();
        if (recoverLegacy(player, false)) {
            ArenaCCTV.tell(player, "Точка возврата восстановлена. Открой камеру ещё раз.");
            return;
        }
        try {
            if (storage.returnPoint(id) != null) {
                ArenaCCTV.error(player, "Сначала восстанови прошлую точку через /cctv exit.");
                return;
            }
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            ArenaCCTV.error(player, "Прошлая точка возврата не читается. Обратись к администратору.");
            return;
        }

        Pose pose = pose(camera);
        Location location = camera.offset(world, EYE_DISTANCE);
        location.setYaw(pose.yaw(camera));
        location.setPitch(pose.tilt());
        var scene = new RemoteScene(player, location);
        var session = new Viewer(camera.id(), scene, new HashSet<>(), tick);
        watching.put(id, session);
        ArenaCCTV.tell(player, "Подключаем камеру «" + camera.name() + "».");

        var support = new ChunkPos(camera.x() >> 4, camera.z() >> 4);
        var center = new ChunkPos(location.getBlockX() >> 4, location.getBlockZ() >> 4);
        var mount = camera.offset(world, .71);
        var mountChunk = new ChunkPos(mount.getBlockX() >> 4, mount.getBlockZ() >> 4);
        Set<ChunkPos> requested = new java.util.LinkedHashSet<>(scene.positions());
        requested.add(support);
        requested.add(mountChunk);
        for (ChunkPos position : requested) {
            world.getChunkAtAsync(position.x(), position.z(), false).whenComplete((chunk, error) -> {
                if (!plugin.isEnabled()) {
                    return;
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (watching.get(id) != session) {
                        return;
                    }
                    Camera current = plugin.cameras().get(camera.id());
                    if (current == null || !plugin.canView(player, current) || !scene.matchesWorldAndRadius()) {
                        exit(player, false);
                        return;
                    }
                    if (chunk == null || error != null) {
                        if (position.equals(center) || position.equals(support) || position.equals(mountChunk)) {
                            exit(player, false);
                            ArenaCCTV.error(player, "Не удалось загрузить место установки камеры.");
                        }
                        return;
                    }
                    var key = new ChunkKey(world, position);
                    acquire(key);
                    session.tickets().add(key);
                    scene.ready(position);
                    if (!scene.started() && session.tickets().contains(new ChunkKey(world, center))
                            && session.tickets().contains(new ChunkKey(world, support))
                            && session.tickets().contains(new ChunkKey(world, mountChunk))) {
                        if (!supported(current, world) || !location.getBlock().isPassable()) {
                            exit(player, false);
                            ArenaCCTV.error(player, "Камера недоступна. Проверь стену и место перед объективом.");
                            return;
                        }
                        Pose currentPose = pose(current);
                        scene.rotate(currentPose.yaw(current), currentPose.tilt());
                        if (!scene.start()) {
                            exit(player, false);
                            ArenaCCTV.error(player, "Не удалось переключить экран на камеру.");
                            return;
                        }
                        player.sendActionBar(net.kyori.adventure.text.Component.text(
                                "Камера «" + camera.name() + "»   WASD — поворот   Shift — выход"));
                        refresh(current);
                    }
                });
            });
        }
    }

    void exit(Player player, boolean notify) {
        Viewer active = watching.remove(player.getUniqueId());
        if (active == null) {
            if (!recoverLegacy(player, notify) && notify) {
                ArenaCCTV.error(player, "Ты сейчас не смотришь камеру.");
            }
            return;
        }
        closeScene(active);
        if (notify) {
            ArenaCCTV.tell(player, "Просмотр завершён.");
        }
    }

    private void closeScene(Viewer session) {
        try {
            session.scene().close();
        } finally {
            session.tickets().forEach(this::release);
        }
    }

    private void acquire(ChunkKey key) {
        int count = tickets.getOrDefault(key, 0);
        if (count == 0) {
            key.world().addPluginChunkTicket(key.position().x(), key.position().z(), plugin);
        }
        tickets.put(key, count + 1);
    }

    private void release(ChunkKey key) {
        int count = tickets.getOrDefault(key, 0);
        if (count <= 1) {
            key.world().removePluginChunkTicket(key.position().x(), key.position().z(), plugin);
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
        var departing = new ArrayList<UUID>();
        for (var entry : watching.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Viewer active = entry.getValue();
            Camera camera = plugin.cameras().get(active.id());
            if (player == null || camera == null || !plugin.canView(player, camera)
                    || !active.scene().matchesWorldAndRadius()
                    || (active.scene().started() ? !supported(camera, camera.world()) : tick - active.startedAt() > 200)) {
                departing.add(entry.getKey());
                continue;
            }
            if (!active.scene().started() || !controlled.add(camera.id())) {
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
        for (UUID id : departing) {
            Viewer active = watching.remove(id);
            closeScene(active);
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                ArenaCCTV.error(player, "Связь с камерой закрыта.");
            }
        }
        for (Viewer active : watching.values()) {
            Camera camera = plugin.cameras().get(active.id());
            Pose pose = next.get(active.id());
            if (pose != null) {
                active.scene().rotate(pose.yaw(camera), pose.tilt());
            }
            active.scene().tick(tick);
        }
    }

    void refresh(Camera camera) {
        Pose pose = pose(camera);
        models.refresh(camera, pose.yaw(camera), pose.tilt());
    }

    private Pose pose(Camera camera) {
        return poses.getOrDefault(camera.id(), new Pose(0, 0));
    }

    static boolean supported(Camera camera, World world) {
        if (world == null || !world.isChunkLoaded(camera.x() >> 4, camera.z() >> 4)) {
            return false;
        }
        Location anchor = camera.offset(world, .71);
        return world.isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)
                && world.getBlockAt(camera.x(), camera.y(), camera.z()).getType().isSolid();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (isWatching(event.getPlayer()) && event.hasChangedPosition()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (isWatching(event.getPlayer())) {
            exit(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent event) {
        if (isWatching(event.getPlayer())) {
            exit(event.getPlayer(), false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpectate(PlayerStartSpectatingEntityEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isWatching(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && isWatching(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && isWatching(player)) {
            exit(player, false);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        if (isWatching(event.getEntity())) {
            exit(event.getEntity(), false);
        }
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        Player player = event.getPlayer();
        if (event.getInput().isSneak() && isWatching(player)) {
            Viewer current = watching.get(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (watching.get(player.getUniqueId()) == current) {
                    exit(player, true);
                }
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Viewer session = watching.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.tickets().forEach(this::release);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    void recover(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !isWatching(player)) {
                recoverLegacy(player, false);
            }
        });
    }

    private boolean recoverLegacy(Player player, boolean notify) {
        UUID id = player.getUniqueId();
        try {
            CctvStorage.ReturnPoint origin = storage.returnPoint(id);
            if (origin == null) {
                return false;
            }
            Location target = origin.location();
            if (target == null) {
                target = player.getWorld().getSpawnLocation();
            }
            if (!player.teleport(target)) {
                if (notify) {
                    ArenaCCTV.error(player, "Сервер отклонил возврат из прошлой версии.");
                }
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
            player.saveData();
            storage.clearReturn(id);
            return true;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException error) {
            plugin.getLogger().log(Level.WARNING, "Не удалось восстановить старую точку возврата игрока " + id, error);
            return false;
        }
    }

    void forget(String cameraId) {
        var viewers = watching.entrySet().stream()
                .filter(entry -> entry.getValue().id().equals(cameraId)).map(Map.Entry::getKey).toList();
        for (UUID id : viewers) {
            closeScene(watching.remove(id));
        }
        poses.remove(cameraId);
        models.remove(cameraId);
    }

    void close() {
        for (Viewer active : watching.values()) {
            closeScene(active);
        }
        watching.clear();
    }
}
