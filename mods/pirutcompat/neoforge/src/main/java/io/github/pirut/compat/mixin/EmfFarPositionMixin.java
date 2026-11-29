package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.pirut.compat.FarOrigin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Entity Model Features 3.3.12 feeds Fresh Animations the entity and player position as
 * {@code (float) Mth.lerp(partialTick, prev, now)}. Far out on the Earth world that float is one block wide or
 * worse, so every animation that reads {@code pos_x}, {@code pos_z}, {@code player_pos_x} or {@code player_pos_z}
 * runs in steps: swimming fish, squid, guardians and tadpoles stutter (the fish {@code var.waves} phase is
 * {@code pos_x*1.5 + pos_y*2 + pos_z*1.5 + age/17}) and the squid smoothing {@code var.position_x} collapses.
 *
 * <p>The lerp is a double. This takes the rebasing origin off that double before EMF casts it, so the float keeps
 * its precision and still has the same meaning in every expression that only compares or differences positions.
 * {@code pos_y} is left alone: Y never gets large enough to matter, and emf_compat_core already adjusts it.
 */
@Pseudo
@Mixin(targets = "traben.entity_model_features.models.animation.math.EMFMath", remap = false)
public abstract class EmfFarPositionMixin {
    private static final String LERP = "Lnet/minecraft/util/Mth;lerp(DDD)D";

    @ModifyExpressionValue(method = "getEntityX", at = @At(value = "INVOKE", target = LERP), require = 0)
    private static double pirutcompat$entityX(double value) {
        return value - FarOrigin.x();
    }

    @ModifyExpressionValue(method = "getEntityZ", at = @At(value = "INVOKE", target = LERP), require = 0)
    private static double pirutcompat$entityZ(double value) {
        return value - FarOrigin.z();
    }

    @ModifyExpressionValue(method = "getPlayerX", at = @At(value = "INVOKE", target = LERP), require = 0)
    private static double pirutcompat$playerX(double value) {
        return value - FarOrigin.x();
    }

    @ModifyExpressionValue(method = "getPlayerZ", at = @At(value = "INVOKE", target = LERP), require = 0)
    private static double pirutcompat$playerZ(double value) {
        return value - FarOrigin.z();
    }
}
