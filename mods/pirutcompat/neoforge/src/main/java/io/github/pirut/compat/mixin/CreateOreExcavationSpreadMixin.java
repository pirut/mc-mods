package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Bounds /coe locate and vein-finder search radius on earthplatform:cubic so querying a vein
 * that cannot generate on Earth (e.g. Nether glowstone) returns promptly instead of blocking
 * the server thread for ~170 seconds across 40,000+ cells. Leaves Overworld/Nether/End untouched.
 */
@Pseudo
@Mixin(targets = "com.tom.createores.util.RandomSpreadGenerator", remap = false)
public abstract class CreateOreExcavationSpreadMixin {
    private static final int EARTH_MAX_LOCATE_RADIUS = 16;

    @ModifyVariable(
        method = "locate(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;I)Lnet/minecraft/core/BlockPos;",
        at = @At("HEAD"),
        argsOnly = true,
        ordinal = 0,
        require = 0
    )
    private int pirutcompat$boundEarthLocateRadiusById(
        int radius,
        @Local(argsOnly = true) ServerLevel level
    ) {
        if (EarthCompat.isEarth(level) && radius > EARTH_MAX_LOCATE_RADIUS) {
            return EARTH_MAX_LOCATE_RADIUS;
        }
        return radius;
    }

    @ModifyVariable(
        method = "locate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;ILjava/util/function/Predicate;)Lcom/mojang/datafixers/util/Pair;",
        at = @At("HEAD"),
        argsOnly = true,
        ordinal = 0,
        require = 0
    )
    private int pirutcompat$boundEarthLocateRadiusByPredicate(
        int radius,
        @Local(argsOnly = true) ServerLevel level
    ) {
        if (EarthCompat.isEarth(level) && radius > EARTH_MAX_LOCATE_RADIUS) {
            return EARTH_MAX_LOCATE_RADIUS;
        }
        return radius;
    }
}
