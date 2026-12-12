package io.github.arenapvp.cctv;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * Creates a client-only camera. Packets sent here never change the ServerPlayer's
 * position, game mode, tracking center, or server-side spectator target.
 */
final class RemoteScene {
    private static final int RADIUS = 2;
    private static final int CHUNKS_PER_TICK = 2;
    private static final int ENTITY_LIMIT = 128;

    private record Projected(Entity entity, Vec3 position, float yaw, float pitch, float headYaw) {}

    private final Player viewer;
    private final ServerPlayer handle;
    private final ServerLevel level;
    private final Display.BlockDisplay eye;
    private final ChunkPos center;
    private final CameraInputGate inputGate;
    private final int sendDistance;
    private final Set<ChunkPos> sent = new LinkedHashSet<>();
    private final Queue<ChunkPos> pending = new ArrayDeque<>();
    private final Map<Integer, Projected> projected = new HashMap<>();
    private boolean open;

    RemoteScene(Player viewer, Location location) {
        this.viewer = viewer;
        handle = ((CraftPlayer) viewer).getHandle();
        level = ((CraftWorld) location.getWorld()).getHandle();
        eye = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        eye.setNoGravity(true);
        eye.absSnapTo(location.getX(), location.getY() - eye.getEyeHeight(), location.getZ(),
                location.getYaw(), location.getPitch());
        center = new ChunkPos(location.getBlockX() >> 4, location.getBlockZ() >> 4);
        sendDistance = viewer.getSendViewDistance();
        inputGate = new CameraInputGate(handle, eye.getId());
    }

    List<ChunkPos> positions() {
        return ChunkPos.rangeClosed(center, RADIUS)
                .sorted(Comparator.comparingInt(center::distanceSquared)).toList();
    }

    void ready(ChunkPos position) {
        pending.add(position);
    }

    boolean started() {
        return open;
    }

    boolean start() {
        if (open) {
            return true;
        }
        if (level.getChunkIfLoaded(center.x(), center.z()) == null || !inputGate.attach()) {
            return false;
        }
        sendCenter(center);
        sendChunk(center);
        open = true;
        handle.connection.send(new ClientboundAddEntityPacket(eye.getId(), eye.getUUID(),
                eye.getX(), eye.getY(), eye.getZ(), eye.getXRot(), eye.getYRot(),
                eye.getType(), 0, Vec3.ZERO, eye.getYHeadRot()));
        // The vanilla renderer hides the hand using the client's displayed mode.
        // Leave the actual player and their server-side game mode alone.
        showClientMode(GameType.SPECTATOR);
        handle.connection.send(new ClientboundSetCameraPacket(eye));
        return true;
    }

    void rotate(float yaw, float pitch) {
        eye.setYRot(yaw);
        eye.setXRot(pitch);
        if (open) {
            handle.connection.send(ClientboundEntityPositionSyncPacket.of(eye));
        }
    }

    boolean matchesWorldAndRadius() {
        return handle.level() == level && viewer.getSendViewDistance() == sendDistance;
    }

    void tick(int tick) {
        if (!open) {
            return;
        }
        for (int count = 0; count < CHUNKS_PER_TICK && !pending.isEmpty(); count++) {
            ChunkPos position = pending.remove();
            if (!sent.contains(position)) {
                sendChunk(position);
            }
        }
        if (tick % 20 == 0) {
            sendCenter(center);
        }
        if (tick % 2 == 0) {
            updateEntities(tick % 20 == 0);
        }
        if (tick % 5 == 0 && !sent.isEmpty()) {
            // Refresh a single chunk at a time so block changes are visible without a burst.
            int index = (tick / 5) % sent.size();
            sendChunk(sent.stream().skip(index).findFirst().orElseThrow());
        }
    }

    private boolean sendChunk(ChunkPos position) {
        var chunk = level.getChunkIfLoaded(position.x(), position.z());
        if (chunk == null) {
            return false;
        }
        handle.connection.send(new ClientboundLevelChunkWithLightPacket(chunk,
                level.getChunkSource().getLightEngine(), null, null));
        sent.add(position);
        return true;
    }

    private void updateEntities(boolean includeMetadata) {
        var box = new BoundingBox((center.x() - RADIUS) * 16.0, viewer.getWorld().getMinHeight(),
                (center.z() - RADIUS) * 16.0, (center.x() + RADIUS + 1) * 16.0,
                viewer.getWorld().getMaxHeight(), (center.z() + RADIUS + 1) * 16.0);
        var nearby = new ArrayList<>(viewer.getWorld().getNearbyEntities(box, candidate ->
                candidate != viewer && viewer.canSee(candidate)));
        Location eyeLocation = new Location(viewer.getWorld(), eye.getX(), eye.getY(), eye.getZ());
        nearby.sort(Comparator.comparingDouble(candidate -> candidate.getLocation().distanceSquared(eyeLocation)));
        Set<Integer> keep = new HashSet<>();
        for (Entity candidate : nearby) {
            if (keep.size() >= ENTITY_LIMIT) {
                break;
            }
            Location position = candidate.getLocation();
            if (!sent.contains(new ChunkPos(position.getBlockX() >> 4, position.getBlockZ() >> 4))) {
                continue;
            }
            var entity = ((CraftEntity) candidate).getHandle();
            var tracker = entity.moonrise$getTrackedEntity();
            if (tracker == null || candidate.getTrackedBy().contains(viewer)) {
                continue;
            }
            int id = entity.getId();
            keep.add(id);
            Projected old = projected.get(id);
            var current = new Projected(candidate, entity.position(), entity.getYRot(), entity.getXRot(), entity.getYHeadRot());
            if (old == null) {
                var spawn = new ArrayList<net.minecraft.network.protocol.Packet<? super
                        net.minecraft.network.protocol.game.ClientGamePacketListener>>();
                tracker.serverEntity.sendPairingData(handle, spawn::add);
                if (spawn.isEmpty()) {
                    keep.remove(id);
                    continue;
                }
                handle.connection.send(new ClientboundBundlePacket(spawn));
            } else if (!current.equals(old)) {
                handle.connection.send(ClientboundEntityPositionSyncPacket.of(entity));
                if (Float.compare(old.headYaw(), current.headYaw()) != 0) {
                    handle.connection.send(new ClientboundRotateHeadPacket(entity,
                            (byte) Math.floor(current.headYaw() * 256 / 360)));
                }
            }
            if (includeMetadata && old != null) {
                var values = entity.getEntityData().getNonDefaultValues();
                if (values != null && !values.isEmpty()) {
                    handle.connection.send(new ClientboundSetEntityDataPacket(id, values));
                }
            }
            projected.put(id, current);
        }
        for (int id : Set.copyOf(projected.keySet())) {
            if (!keep.contains(id)) {
                removeProjected(id);
            }
        }
    }

    private void removeProjected(int id) {
        Projected old = projected.remove(id);
        if (old != null && !old.entity().getTrackedBy().contains(viewer)) {
            handle.connection.send(new ClientboundRemoveEntitiesPacket(id));
        }
    }

    void close() {
        if (!open || !viewer.isOnline()) {
            inputGate.detach();
            return;
        }
        if (handle.level() != level) {
            inputGate.detach();
            open = false;
            return;
        }
        handle.connection.send(new ClientboundSetCameraPacket(handle));
        showClientMode(handle.gameMode.getGameModeForPlayer());
        handle.onUpdateAbilities();
        handle.connection.send(new ClientboundRemoveEntitiesPacket(eye.getId()));
        for (int id : Set.copyOf(projected.keySet())) {
            removeProjected(id);
        }

        // Refill only the local client-cache slots the faraway chunks could have overwritten.
        int width = 2 * (Math.max(2, sendDistance) + 3) + 1;
        Set<Integer> replaced = new HashSet<>();
        for (ChunkPos position : sent) {
            if (!viewer.isChunkSent(position.pack())) {
                handle.connection.send(new ClientboundForgetLevelChunkPacket(position));
                replaced.add(cacheIndex(position, width));
            }
        }
        Location body = viewer.getLocation();
        sendCenter(new ChunkPos(body.getBlockX() >> 4, body.getBlockZ() >> 4));
        for (long key : viewer.getSentChunkKeys()) {
            ChunkPos position = ChunkPos.unpack(key);
            if (replaced.contains(cacheIndex(position, width))) {
                var chunk = level.getChunkIfLoaded(position.x(), position.z());
                if (chunk != null) {
                    handle.connection.send(new ClientboundLevelChunkWithLightPacket(chunk,
                            level.getChunkSource().getLightEngine(), null, null));
                }
            }
        }
        open = false;
        inputGate.detachAfterRestore(handle);
    }

    private void showClientMode(GameType mode) {
        handle.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE, mode.getId()));
    }

    private void sendCenter(ChunkPos location) {
        handle.connection.send(new ClientboundSetChunkCacheCenterPacket(location.x(), location.z()));
    }

    private static int cacheIndex(ChunkPos location, int width) {
        return Math.floorMod(location.z(), width) * width + Math.floorMod(location.x(), width);
    }
}
