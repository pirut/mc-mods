package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * LivingEntity.randomTeleport (used by Artifacts Chorus Totem, Chorus Fruit, and Endermen)
 * checks Level.hasChunkAt(pos), which tests vanilla's 2D carrier chunk cache rather than
 * Earth Platform's cubic world. On earthplatform:cubic, accept loaded cubic chunks too.
 * Leaves all non-Earth dimensions untouched.
 */
@Mixin(LivingEntity.class)
public abstract class EarthRandomTeleportMixin {
    @WrapOperation(
        method = "randomTeleport(DDDZ)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;hasChunkAt(Lnet/minecraft/core/BlockPos;)Z"),
        require = 0
    )
    private boolean pirutcompat$earthHasChunkAt(Level level, BlockPos pos, Operation<Boolean> original) {
        if (EarthCompat.isEarth(level)) {
            return EarthCompat.isLoaded(level, pos) || original.call(level, pos);
        }
        return original.call(level, pos);
    }
}
