package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.CubicLevel;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class ProtectedBlockStateMixin {
    @Inject(method = "onExplosionHit", at = @At("HEAD"), cancellable = true)
    private void chunks3$protectExplosion(Level level, BlockPos pos, Explosion explosion,
            BiConsumer<ItemStack, BlockPos> drops, CallbackInfo info) {
        if (CubicLevel.readOnlyAt(level, pos)) info.cancel();
    }
}
