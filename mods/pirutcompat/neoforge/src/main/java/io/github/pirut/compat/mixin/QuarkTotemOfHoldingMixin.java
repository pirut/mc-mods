package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Quark clamps Totem of Holding spawn Y to {@code level.getMinBuildHeight() + 3}, which on Earth
 * ({@code earthplatform:cubic}) returns the vanilla carrier floor (-64 -> -61) instead of Earth's
 * real cubic floor (-16384). Wrap {@code getMinBuildHeight} so deep Earth deaths spawn the totem
 * at the actual death position.
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.addons.oddities.module.TotemOfHoldingModule", remap = false)
public abstract class QuarkTotemOfHoldingMixin {
    @WrapOperation(
        method = "onPlayerDrops(Lorg/violetmoon/zeta/event/play/entity/living/ZLivingDrops$Lowest;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$minBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }
}
