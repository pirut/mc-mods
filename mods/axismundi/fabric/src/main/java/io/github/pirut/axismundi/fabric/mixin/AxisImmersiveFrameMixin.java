package io.github.pirut.axismundi.fabric.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;

/** A ticking carrier column may contain a cold frame. IP rechecks it on its next integrity tick. */
@Pseudo
@Mixin(targets = "qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity", remap = false)
abstract class AxisImmersiveFrameMixin {
    @Inject(method = "isPortalIntactOnThisSide", at = @At("HEAD"), cancellable = true)
    private void axismundi$waitForFrameCubes(CallbackInfoReturnable<Boolean> result) {
        var portal = (NetherPortalEntity) (Object) this;
        if (!AxisWorlds.isAxisWorld(portal.level()) || !(CubicLevel.of(portal.level()) instanceof ServerCubeWorld cubes)) return;
        var box = portal.blockPortalShape.totalAreaBox;
        for (int x = box.l.getX() >> 4; x <= box.h.getX() >> 4; x++)
            for (int y = box.l.getY() >> 4; y <= box.h.getY() >> 4; y++)
                for (int z = box.l.getZ() >> 4; z <= box.h.getZ() >> 4; z++)
                    if (cubes.cube(io.github.pirut.chunks3.CubeKey.pack(x, y, z)) == null) {
                        result.setReturnValue(true);
                        return;
                    }
    }
}
