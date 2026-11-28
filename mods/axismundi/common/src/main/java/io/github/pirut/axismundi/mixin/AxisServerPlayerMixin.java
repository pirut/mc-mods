package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
 * Prevents {@code ServerPlayer.<init>} / {@code adjustSpawnLocation} from probing the hidden source Overworld
 * and routes respawn explicitly through {@link AxisRespawn} without touching {@code minecraft:overworld} or
 * relying on {@code Cubic.home()} (S8/N5).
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
}
