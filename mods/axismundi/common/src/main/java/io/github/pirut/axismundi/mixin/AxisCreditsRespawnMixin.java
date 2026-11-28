package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * After the credits, the respawn into {@code axismundi:world} waits (the player is out of the world meanwhile) until
 * the cubes it reads are loaded, so {@code AxisRespawn} never loads them on the server thread.
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class AxisCreditsRespawnMixin {
    @Shadow public ServerPlayer player;

    @Shadow public abstract void handleClientCommand(ServerboundClientCommandPacket packet);

    @Inject(method = "handleClientCommand",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"),
            cancellable = true)
    private void axismundi$waitForRespawnCubes(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN || !this.player.wonGame
                || !AxisWorlds.isAxis(this.player.getServer())) return;
        if (!AxisEndPortals.respawnReady(this.player, () -> this.handleClientCommand(packet))) ci.cancel();
    }

    @Inject(method = "handleClientCommand", at = @At("TAIL"))
    private void axismundi$respawned(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundClientCommandPacket.Action.PERFORM_RESPAWN && !this.player.wonGame) {
            AxisEndPortals.respawned(this.player);
        }
    }
}
