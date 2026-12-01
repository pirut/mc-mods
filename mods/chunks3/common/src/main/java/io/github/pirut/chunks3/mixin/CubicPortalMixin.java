package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.portal.CubicPortals;
import io.github.pirut.chunks3.portal.ReturnOrigin;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A Nether portal in the Nether leads back to the cubic Earth for those who came from it. */
@Mixin(NetherPortalBlock.class)
abstract class CubicPortalMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void chunks3$toCubic(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> result) {
        if (level.dimension() != Level.NETHER) return;
        DimensionTransition transition = CubicPortals.fromNether(level, entity, pos);
        if (transition != null || entity.getTags().contains(CubicPortals.HOME_TAG)
                || ReturnOrigin.recorded(entity.getTags())) result.setReturnValue(transition);
    }
    @Inject(method = "getPortalDestination", at = @At("RETURN"), cancellable = true)
    private void chunks3$rememberOrigin(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> result) {
        DimensionTransition trip = result.getReturnValue();
        if (trip == null || !Cubic.isCubic(level.dimension())) return;
        result.setReturnValue(new DimensionTransition(trip.newLevel(), trip.pos(), trip.speed(), trip.yRot(), trip.xRot(),
                trip.missingRespawnBlock(), trip.postDimensionTransition().then(arrived ->
                    ReturnOrigin.remember(arrived.getTags(), level.dimension()))));
    }
}
