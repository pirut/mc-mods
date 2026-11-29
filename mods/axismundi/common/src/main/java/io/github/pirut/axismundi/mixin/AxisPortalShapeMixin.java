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
 * Fire lights a Nether portal in {@code axismundi:world} only when the whole frame, obsidian ring included, lies in the
 * Overworld band or the Nether band (S10): not in a transition band, the End band or beyond, as in vanilla's End, and
 * not a frame lit just under a seam that reaches across it. Runs on both sides, so client and server agree.
 */
@Mixin(PortalShape.class)
abstract class AxisPortalShapeMixin {
    @Inject(method = "findEmptyPortalShape", at = @At("RETURN"), cancellable = true)
    private static void axismundi$wholeFrameInOneBand(LevelAccessor level, BlockPos bottomLeft, Direction.Axis axis,
                                                      CallbackInfoReturnable<Optional<PortalShape>> cir) {
        if (!(level instanceof Level real) || !AxisWorlds.isAxisWorld(real)) return;
        cir.setReturnValue(cir.getReturnValue().filter(shape -> {
            PortalShapeAccess access = (PortalShapeAccess) shape;
            return access.axismundi$bottomLeft() != null
                    && AxisNetherPortals.band(access.axismundi$bottomLeft().getY(), access.axismundi$height()) != null;
        }));
    }
}
