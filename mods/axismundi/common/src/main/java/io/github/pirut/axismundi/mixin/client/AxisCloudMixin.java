package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.axismundi.AxisView;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The clouds follow the same vertical view as the terrain ({@link AxisView}): as the camera climbs through the upper
 * transition or goes down through the lower one, they fade into the fog with the Overworld under them (their colour,
 * see {@link AxisClientLevelMixin}), then are not drawn once outside the view. Hooking
 * {@link DimensionSpecialEffects#getCloudHeight()} directly covers both vanilla's {@code LevelRenderer.renderClouds}
 * and Sodium's {@code CloudRenderer.render}, which both skip rendering when {@code getCloudHeight()} returns {@code NaN}.
 */
@Mixin(DimensionSpecialEffects.class)
abstract class AxisCloudMixin {
    /** Half the cloud layer's thickness: the view is read at its middle. */
    private static final double MIDDLE = 2.0;

    @ModifyReturnValue(method = "getCloudHeight", at = @At("RETURN"))
    private float axismundi$cloudsInView(float height) {
        if (Float.isNaN(height) || !RenderSystem.isOnRenderThread()) return height;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || !AxisClientLook.active(minecraft.level)) return height;
        return AxisView.INSTANCE.near(AxisClientLook.cameraY()).seen(height + MIDDLE) <= 0.0 ? Float.NaN : height;
    }
}
