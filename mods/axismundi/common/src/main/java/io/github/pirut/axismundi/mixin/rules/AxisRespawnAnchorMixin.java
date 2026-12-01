package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Charged respawn anchors set spawn only in the Nether band and explode everywhere else. */
@Mixin(RespawnAnchorBlock.class)
abstract class AxisRespawnAnchorMixin {
    @WrapOperation(method = "useWithoutItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/RespawnAnchorBlock;canSetSpawn(Lnet/minecraft/world/level/Level;)Z"))
    private boolean axismundi$anchorsByBand(Level level, Operation<Boolean> original, @Local(argsOnly = true) BlockPos pos) {
        return AxisRules.applies(level) ? AxisBands.respawnAnchorsWork(pos.getY()) : original.call(level);
    }
}
