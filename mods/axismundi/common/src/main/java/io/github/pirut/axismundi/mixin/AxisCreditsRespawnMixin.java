package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisBandTracker;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import net.minecraft.advancements.critereon.ChangeDimensionTrigger;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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

    /** One queued retry per connection (S6). */
    @Unique private boolean axismundi$retryQueued;

    @Inject(method = "handleClientCommand",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"),
            cancellable = true)
    private void axismundi$waitForRespawnCubes(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN || !this.player.wonGame
                || !AxisWorlds.isAxis(this.player.getServer())) return;
        java.util.concurrent.CompletableFuture<?> wait = AxisEndPortals.respawnWait(this.player);
        if (wait == null) return;
        ci.cancel();
        if (this.axismundi$retryQueued) return;
        this.axismundi$retryQueued = true;
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        ServerPlayer original = this.player;
        MinecraftServer server = original.getServer();
        // N5: replayed from the queue on a later task, never inline from whatever completed the wait.
        wait.whenComplete((ready, failure) -> server.tell(new TickTask(server.getTickCount(), () -> {
            this.axismundi$retryQueued = false;
            // S6: only for the same player, still on this connection, still in the player list, still after credits;
            // a player who disconnected meanwhile must not be respawned into the world.
            // N6: and the connection still open, as a closed socket can outlive its player's removal for a while.
            if (this.player != original || original.connection != self || !self.isAcceptingMessages() || !original.wonGame
                    || server.getPlayerList().getPlayer(original.getUUID()) != original) {
                AxisEndPortals.respawned(original);
                return;
            }
            this.handleClientCommand(packet);
        })));
    }

    /**
     * S8: vanilla fires End to Overworld after the credits whatever the respawn; here, to the band the player respawned
     * in (a Nether-band anchor counts as the Nether).
     */
    @Redirect(method = "handleClientCommand",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/advancements/critereon/ChangeDimensionTrigger;trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)V"))
    private void axismundi$creditsCrossing(ChangeDimensionTrigger trigger, ServerPlayer player, ResourceKey<Level> from, ResourceKey<Level> to) {
        trigger.trigger(player, from, AxisWorlds.isAxisWorld(player.level()) ? AxisBandTracker.dimension(player) : to);
    }

    @Inject(method = "handleClientCommand", at = @At("TAIL"))
    private void axismundi$respawned(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundClientCommandPacket.Action.PERFORM_RESPAWN && !this.player.wonGame) {
            AxisEndPortals.respawned(this.player);
        }
    }
}
