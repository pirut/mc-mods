package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents {@code ServerPlayer.<init>} / {@code adjustSpawnLocation} from probing the hidden source Overworld,
 * routes respawn explicitly through {@link AxisRespawn}, preserves {@code axismundi.arrived}, and cancels
 * any pending Axis respawn handoff if the player is teleported (including vertical {@code teleportRelative})
 * before arrival fires (S8/N5/Y3/F3).
 */
@Mixin(ServerPlayer.class)
abstract class AxisServerPlayerMixin {
    @Shadow @Final public MinecraftServer server;

    @Inject(method = "adjustSpawnLocation", at = @At("HEAD"), cancellable = true)
    private void axismundi$skipSourceOverworldSpawnFudge(
            ServerLevel level, BlockPos pos, CallbackInfoReturnable<BlockPos> cir) {
        if (AxisWorlds.isAxis(this.server)
                && (AxisWorlds.isAxisWorld(level) || Level.OVERWORLD.equals(level.dimension()))) {
            cir.setReturnValue(pos);
        }
    }

    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("HEAD"), cancellable = true)
    private void axismundi$explicitRespawn(
            boolean keepInventory,
            DimensionTransition.PostDimensionTransition postDimensionTransition,
            CallbackInfoReturnable<DimensionTransition> cir) {
        if (AxisWorlds.isAxis(this.server)) {
            cir.setReturnValue(AxisRespawn.resolve((ServerPlayer) (Object) this, keepInventory, postDimensionTransition));
        }
    }

    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void axismundi$preserveArrivedTag(ServerPlayer that, boolean keepEverything, CallbackInfo ci) {
        if (that.getTags().contains(AxisWorlds.ARRIVED_TAG)) {
            ((ServerPlayer) (Object) this).addTag(AxisWorlds.ARRIVED_TAG);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"))
    private void axismundi$onTeleportCoords(double x, double y, double z, CallbackInfo ci) {
        AxisRespawn.onPlayerTeleported((ServerPlayer) (Object) this);
    }

    @Inject(method = "teleportRelative(DDD)V", at = @At("HEAD"))
    private void axismundi$onTeleportRelative(double dx, double dy, double dz, CallbackInfo ci) {
        // F3: Vertical/relative teleports bypass teleportTo and horizontal checks; always cancel handoff.
        AxisRespawn.onPlayerTeleported((ServerPlayer) (Object) this);
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"))
    private void axismundi$onTeleportLevel(
            ServerLevel level, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        AxisRespawn.onPlayerTeleportToLevel((ServerPlayer) (Object) this, level);
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z", at = @At("HEAD"))
    private void axismundi$onTeleportCommand(
            ServerLevel level, double x, double y, double z, Set<RelativeMovement> rel, float yaw, float pitch,
            CallbackInfoReturnable<Boolean> cir) {
        AxisRespawn.onPlayerTeleported((ServerPlayer) (Object) this);
    }
}
