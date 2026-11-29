package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisView;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The clouds follow the same vertical view as the terrain ({@link AxisView}): as the camera climbs through the upper
 * transition or goes down through the lower one, they fade into the fog with the Overworld under them (their colour,
 * see {@link AxisClientLevelMixin}), then are not drawn. Sodium draws the clouds itself: there they fade to the fog
 * colour but are still drawn.
 */
@Mixin(LevelRenderer.class)
abstract class AxisCloudMixin {
    @Shadow private ClientLevel level;

    /** Half the cloud layer's thickness: the view is read at its middle. */
    private static final double MIDDLE = 2.0;

    @WrapOperation(method = "renderClouds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;getCloudHeight()F"))
    private float axismundi$cloudsInView(DimensionSpecialEffects effects, Operation<Float> original) {
        float height = original.call(effects);
        if (Float.isNaN(height) || !AxisClientLook.active(level)) return height;
        return AxisView.INSTANCE.near(AxisClientLook.cameraY()).seen(height + MIDDLE) <= 0.0 ? Float.NaN : height;
    }
}
