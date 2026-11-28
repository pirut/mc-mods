package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisNetherPortals;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fire lights Nether portals in the Overworld and Nether bands only: in the transition bands, the End band and beyond
 * a frame stays unlit, as one does in vanilla's End. Runs on both sides, so client and server agree.
 */
@Mixin(PortalShape.class)
abstract class AxisPortalShapeMixin {
    @Inject(method = "findEmptyPortalShape", at = @At("HEAD"), cancellable = true)
    private static void axismundi$onlyInPortalBands(LevelAccessor level, BlockPos bottomLeft, Direction.Axis axis,
                                                    CallbackInfoReturnable<Optional<PortalShape>> cir) {
        if (level instanceof Level real && AxisWorlds.isAxisWorld(real) && !AxisNetherPortals.canLight(bottomLeft.getY())) {
            cir.setReturnValue(Optional.empty());
        }
    }
}
