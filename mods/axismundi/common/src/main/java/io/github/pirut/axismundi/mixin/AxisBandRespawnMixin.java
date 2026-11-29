package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.portal.AxisBandTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A respawn is no band crossing: vanilla fires no dimension-change criteria for one (see {@link AxisBandTracker}). */
@Mixin(PlayerList.class)
abstract class AxisBandRespawnMixin {
    @Inject(method = "respawn", at = @At("RETURN"))
    private void axismundi$respawnIsNoCrossing(ServerPlayer player, boolean keepInventory, Entity.RemovalReason reason,
                                               CallbackInfoReturnable<ServerPlayer> cir) {
        AxisBandTracker.respawned(cir.getReturnValue());
    }
}
