package ru.arenapvp.shahed;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Paper 26.3 only exposes a spectator camera through Bukkit. Send the view change
 * to one client without changing the player's position, permissions or game mode.
 * Resolve all Mojang-mapped symbols once, before accepting any flights.
 */
final class CameraLink {
    private final Method handle;
    private final Field connection;
    private final Constructor<?> packet;
    private final Method send;

    CameraLink() throws ReflectiveOperationException {
        handle = Class.forName("org.bukkit.craftbukkit.entity.CraftEntity").getMethod("getHandle");
        connection = Class.forName("net.minecraft.server.level.ServerPlayer").getField("connection");
        packet = Class.forName("net.minecraft.network.protocol.game.ClientboundSetCameraPacket")
            .getConstructor(Class.forName("net.minecraft.world.entity.Entity"));
        send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
    }

    void view(Player player, Entity target) {
        try {
            Object listener = connection.get(handle.invoke(player));
            send.invoke(listener, packet.newInstance(handle.invoke(target)));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Не удалось переключить камеру игрока", e);
        }
    }
}
