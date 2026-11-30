package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisHold;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.SpawnReady;
import io.github.pirut.chunks3.ArrivalWait;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.platform.Platform;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class AxisJoinConnectionMixin {
    @Shadow public ServerPlayer player;
    @Unique private final long axismundi$joined = System.currentTimeMillis();
    @Unique private boolean axismundi$finished;

    @Inject(method = "tick", at = @At("TAIL"))
    private void axismundi$sendFirstLanding(CallbackInfo ci) {
        if (axismundi$finished) return;
        if (AxisWorlds.isAxis(player.serverLevel().getServer())) {
            if (ArrivalWait.overdue(axismundi$joined, System.currentTimeMillis())) {
                player.connection.disconnect(Component.translatable("axismundi.spawn.timeout"));
            } else {
                if (AxisHold.isHeld(player) || AxisRespawn.hasActiveHandoff(player)) return;
                if (AxisWorlds.isAxisWorld(player.level()) && (!(CubicLevel.of(player.level()) instanceof ServerCubeWorld cubes)
                        || !cubes.sendLandingTerrain(player, player.getBoundingBox().inflate(1)))) return;
                Platform.INSTANCE.sendToPlayer(player, SpawnReady.INSTANCE);
            }
        }
        axismundi$finished = true;
    }
}
