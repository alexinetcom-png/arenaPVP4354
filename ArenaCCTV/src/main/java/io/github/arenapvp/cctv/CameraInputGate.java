package io.github.arenapvp.cctv;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;

/** Blocks world interactions while camera input belongs to a remote viewpoint. */
final class CameraInputGate extends ChannelInboundHandlerAdapter {
    private final Channel channel;
    private final int restoreMarker;
    private volatile boolean restoring;

    CameraInputGate(ServerPlayer player, int viewId) {
        this.channel = player.connection.connection.channel;
        this.restoreMarker = -viewId;
    }

    boolean attach() {
        if (channel == null || !channel.isActive() || channel.pipeline().context("packet_handler") == null) {
            return false;
        }
        channel.pipeline().addBefore("packet_handler", "arenacctv-view-" + -restoreMarker, this);
        return true;
    }

    void detachAfterRestore(ServerPlayer player) {
        restoring = true;
        player.connection.send(new ClientboundPingPacket(restoreMarker));
        // A disconnect or plugin reload must not leave the gate active if no pong arrives.
        channel.eventLoop().schedule(this::detach, 3, TimeUnit.SECONDS);
    }

    void detach() {
        if (channel != null && channel.pipeline().context(this) != null) {
            channel.pipeline().remove(this);
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        if (restoring && message instanceof ServerboundPongPacket response && response.getId() == restoreMarker) {
            detach();
            return;
        }
        if (message instanceof ServerboundAttackPacket
                || message instanceof ServerboundInteractPacket
                || message instanceof ServerboundUseItemPacket
                || message instanceof ServerboundUseItemOnPacket
                || message instanceof ServerboundPlayerActionPacket
                || message instanceof ServerboundPickItemFromBlockPacket
                || message instanceof ServerboundPickItemFromEntityPacket
                || message instanceof ServerboundPlayerAbilitiesPacket
                || message instanceof ServerboundSpectatorActionPacket
                || message instanceof ServerboundTeleportToEntityPacket) {
            return;
        }
        super.channelRead(context, message);
    }
}
