package io.github.pirut.axismundi.fabric.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** IP rejects portals below the carrier's floor minus 100. Apply that margin to the generated floor. */
@Pseudo
@Mixin(targets = "qouteall.imm_ptl.core.portal.Portal", remap = false)
abstract class AxisImmersiveValidityMixin {
    @ModifyConstant(method = "isPortalValid", constant = @Constant(intValue = 100))
    private int axismundi$floorMargin(int margin) {
        var level = ((Entity) (Object) this).level();
        return AxisWorlds.isAxisWorld(level) ? margin + level.getMinBuildHeight() - AxisBands.WORLD_MIN_Y : margin;
    }
}
