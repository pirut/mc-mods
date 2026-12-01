package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.CubicLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class ProtectedInteractionMixin {
    @Shadow protected ServerLevel level;

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void chunks3$protectMining(BlockPos pos, CallbackInfoReturnable<Boolean> info) {
        if (CubicLevel.readOnlyAt(level, pos)) info.setReturnValue(false);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void chunks3$protectInteraction(ServerPlayer player, Level world, ItemStack stack, InteractionHand hand,
            BlockHitResult hit, CallbackInfoReturnable<InteractionResult> info) {
        if (CubicLevel.readOnlyAt(world, hit.getBlockPos()) || CubicLevel.readOnlyAt(world, hit.getBlockPos().relative(hit.getDirection())))
            info.setReturnValue(InteractionResult.FAIL);
    }
}
