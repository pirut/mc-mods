package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisBandTracker;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import net.minecraft.advancements.critereon.ChangeDimensionTrigger;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards {@code PERFORM_RESPAWN} against re-entrant execution while cubes load (both credits respawn
 * and bed/anchor/world-spawn respawn with {@code doImmediateRespawn=true}), and keeps credits respawn
 * waiting asynchronously until its cubes are loaded.
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class AxisCreditsRespawnMixin {
    @Shadow public ServerPlayer player;

    @Shadow public abstract void handleClientCommand(ServerboundClientCommandPacket packet);

    /** One queued credits retry per connection (S6). */
    @Unique private boolean axismundi$retryQueued;

    /** Per-connection re-entrancy guard spanning cube readiness and {@code PlayerList.respawn}. */
    @Unique private boolean axismundi$respawnInFlight;

    @Inject(method = "handleClientCommand",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"),
            cancellable = true)
    private void axismundi$waitForRespawnCubes(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN) return;
        // Drop any re-entrant PERFORM_RESPAWN while a respawn for this connection is already in flight
        // (e.g. doImmediateRespawn sending a second packet while ServerTasks pumps the server queue).
        if (this.axismundi$respawnInFlight) {
            ci.cancel();
            return;
        }
        if (!AxisWorlds.isAxis(this.player.getServer())) return;

        if (this.player.wonGame) {
            java.util.concurrent.CompletableFuture<?> wait = AxisEndPortals.respawnWait(this.player);
            if (wait == null) return;
            ci.cancel();
            if (this.axismundi$retryQueued) return;
            this.axismundi$retryQueued = true;
            ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
            ServerPlayer original = this.player;
            MinecraftServer server = original.getServer();
            // N5: replayed on a later server tick, never inline from whatever completed the wait.
            wait.whenComplete((ready, failure) -> AxisEndPortals.replayNextTick(server, () -> {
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
            }));
            return;
        }

        // Normal death respawn: load any bed/anchor cubes BEFORE PlayerList.respawn removes the old player
        // so PlayerList.respawn never pumps the task queue while connection.player is stale.
        if (this.player.getHealth() > 0.0F) return;
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        ServerPlayer original = this.player;
        MinecraftServer server = original.getServer();
        this.axismundi$respawnInFlight = true;
        try {
            AxisRespawn.prepareRespawnCubesSync(original);
        } finally {
            this.axismundi$respawnInFlight = false;
        }
        if (this.player != original || original.connection != self || original.hasDisconnected()
                || !self.isAcceptingMessages() || original.getHealth() > 0.0F
                || server.getPlayerList().getPlayer(original.getUUID()) != original) {
            ci.cancel();
        }
    }

    /**
     * Keeps {@link #axismundi$respawnInFlight} armed across {@code PlayerList.respawn} in a {@code try/finally}
     * so any nested {@code ServerTasks} pump (e.g. sky-hold cube check or fallback bed load) can never re-enter
     * {@code handleClientCommand(PERFORM_RESPAWN)}, and the flag can never remain stuck on exception.
     */
    @WrapOperation(
            method = "handleClientCommand",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;respawn(Lnet/minecraft/server/level/ServerPlayer;ZLnet/minecraft/world/entity/Entity$RemovalReason;)Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer axismundi$guardRespawnReentrancy(
            PlayerList list,
            ServerPlayer oldPlayer,
            boolean keepInventory,
            Entity.RemovalReason reason,
            Operation<ServerPlayer> original) {
        this.axismundi$respawnInFlight = true;
        try {
            return original.call(list, oldPlayer, keepInventory, reason);
        } finally {
            this.axismundi$respawnInFlight = false;
        }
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

    /**
     * Detects same-level {@code connection.teleport(...)} redirects fired during {@code PlayerRespawnEvent} while
     * {@code connection.player} still points at {@code oldPlayer}, so Axis does not override the listener's target.
     */
    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void axismundi$onConnectionTeleport(
            double x, double y, double z, float yRot, float xRot, Set<RelativeMovement> relative, CallbackInfo ci) {
        if (this.player != null && AxisWorlds.isAxis(this.player.getServer())) {
            AxisRespawn.onConnectionTeleported(this.player, x, y, z, relative);
        }
    }
}
