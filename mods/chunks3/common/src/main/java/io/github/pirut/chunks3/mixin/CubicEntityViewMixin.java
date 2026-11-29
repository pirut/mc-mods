package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.VerticalView;
import io.github.pirut.chunks3.client.ViewHeights;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side render culling for entities outside the active {@link VerticalView}: never affects tracking,
 * collision, or simulation.
 */
@Mixin(EntityRenderDispatcher.class)
abstract class CubicEntityViewMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void chunks3$verticalView(E entity, Frustum frustum, double camX, double camY, double camZ,
                                                         CallbackInfoReturnable<Boolean> cir) {
        VerticalView view = ViewHeights.near(camY);
        if (view != null && !ViewHeights.entityVisible(view, entity)) {
            cir.setReturnValue(false);
        }
    }
}
