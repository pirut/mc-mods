package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.tiviacz.travelersbackpack.entity.BackpackItemEntity", remap = false)
public abstract class TravelersBackpackItemEntityMixin {
    @WrapOperation(
        method = {"tick()V", "isInWater()Z"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$minBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }
}
