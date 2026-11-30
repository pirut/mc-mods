package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Routes Axis Mundi player login into {@code axismundi:world} BEFORE {@code ServerPlayer} construction
 * and placement, sets the first-login holding position BEFORE the initial client teleport (S5),
 * and ensures the hidden source Overworld never receives a player or promotes a chunk to FULL (S8/N5).
 */
@Mixin(PlayerList.class)
abstract class AxisPlayerListMixin {
    @Shadow @Final private MinecraftServer server;

    @Shadow
    protected abstract Optional<CompoundTag> load(ServerPlayer player);

    @Unique
    private static final ThreadLocal<Boolean> AXISMUNDI_FIRST_LOGIN = new ThreadLocal<>();

    @Redirect(
            method = "getPlayerForLogin",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel axismundi$loginConstructInAxis(MinecraftServer server) {
        ServerLevel axis = AxisWorlds.world(server);
        return axis != null ? axis : server.overworld();
    }

    @Redirect(
            method = "placeNewPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;load(Lnet/minecraft/server/level/ServerPlayer;)Ljava/util/Optional;"))
    private Optional<CompoundTag> axismundi$trackFirstLogin(PlayerList self, ServerPlayer player) {
        Optional<CompoundTag> loaded = this.load(player);
        if (AxisWorlds.isAxis(this.server)) {
            AXISMUNDI_FIRST_LOGIN.set(loaded.isEmpty());
        }
        return loaded;
    }

    @Redirect(
            method = "placeNewPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel axismundi$routeJoinLevel(MinecraftServer server, ResourceKey<Level> key) {
        if (AxisWorlds.isAxis(server) && (Level.OVERWORLD.equals(key) || Level.NETHER.equals(key) || Level.END.equals(key))) {
            ServerLevel axis = server.getLevel(AxisWorlds.WORLD);
            if (axis != null) return axis;
        }
        return server.getLevel(key);
    }

    @Redirect(
            method = "placeNewPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel axismundi$routeFallbackJoinLevel(MinecraftServer server) {
        ServerLevel axis = AxisWorlds.world(server);
        return axis != null ? axis : server.overworld();
    }

    @Inject(
            method = "placeNewPlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;setServerLevel(Lnet/minecraft/server/level/ServerLevel;)V",
                    shift = At.Shift.AFTER))
    private void axismundi$prepareHoldingPositionBeforeTeleport(
            Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
        if (AxisWorlds.isAxis(this.server)) {
            AxisWorlds.prepareHoldingPosition(player, Boolean.TRUE.equals(AXISMUNDI_FIRST_LOGIN.get()));
        }
    }

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void axismundi$afterPlaceNewPlayer(
            Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
        Boolean first = AXISMUNDI_FIRST_LOGIN.get();
        AXISMUNDI_FIRST_LOGIN.remove();
        if (AxisWorlds.isAxis(this.server)) {
            AxisWorlds.onPlayerJoined(player, Boolean.TRUE.equals(first));
        }
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void axismundi$onPlayerDisconnected(ServerPlayer player, CallbackInfo ci) {
        if (AxisWorlds.isAxis(this.server)) {
            AxisRespawn.onPlayerDisconnected(player);
        }
    }

    @WrapMethod(method = "respawn")
    private ServerPlayer axismundi$unwindRespawnFrames(
            ServerPlayer oldPlayer,
            boolean keepInventory,
            Entity.RemovalReason reason,
            Operation<ServerPlayer> original) {
        int depth = AxisRespawn.respawnFrameDepth();
        try {
            return original.call(oldPlayer, keepInventory, reason);
        } finally {
            // No-op on normal return (the RETURN inject already popped); unwinds frames if respawn threw.
            AxisRespawn.trimRespawnFrames(depth);
        }
    }

    @Inject(method = "respawn", at = @At("HEAD"))
    private void axismundi$beginRespawn(
            ServerPlayer oldPlayer,
            boolean keepInventory,
            Entity.RemovalReason reason,
            CallbackInfoReturnable<ServerPlayer> cir,
            @Share("axismundi$respawnFrame") LocalRef<Object> respawnFrame) {
        if (AxisWorlds.isAxis(this.server)) {
            respawnFrame.set(AxisRespawn.beginRespawn(oldPlayer));
        }
    }

    @Inject(method = "respawn", at = @At("RETURN"))
    private void axismundi$finishDeferredRespawn(
            ServerPlayer oldPlayer,
            boolean keepInventory,
            Entity.RemovalReason reason,
            CallbackInfoReturnable<ServerPlayer> cir,
            @Share("axismundi$respawnFrame") LocalRef<Object> respawnFrame) {
        if (!AxisWorlds.isAxis(this.server)) {
            return;
        }
        Object frame = respawnFrame.get();
        ServerPlayer respawned = cir.getReturnValue();
        boolean disconnected = oldPlayer.hasDisconnected()
                || (respawned != null && (respawned.hasDisconnected()
                        || respawned.connection == null
                        || !respawned.connection.isAcceptingMessages()));
        if (disconnected) {
            AxisRespawn.abortDeferredRespawn(respawned, frame);
            if (respawned != null && !respawned.isRemoved()) {
                ((PlayerList) (Object) this).remove(respawned);
            }
            return;
        }
        AxisRespawn.finishDeferredRespawn(respawned, frame);
    }
}
