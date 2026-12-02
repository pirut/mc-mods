package io.github.pirut.bloodfeud.mixin;

import io.github.pirut.bloodfeud.game.WorkHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player broke a block: what it was, so a pack whose worksite it belonged to knows who did it (see {@link WorkHooks}). */
@Mixin(ServerPlayerGameMode.class)
abstract class PlayerBreakMixin {
    @Shadow
    @Final
    protected ServerPlayer player;
    @Shadow
    protected ServerLevel level;
    @Unique
    private BlockState bloodfeud$was;

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void bloodfeud$before(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        bloodfeud$was = level.getBlockState(pos);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void bloodfeud$after(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        BlockState was = bloodfeud$was;
        bloodfeud$was = null;
        if (Boolean.TRUE.equals(cir.getReturnValue()) && was != null) WorkHooks.broke(player, level, pos.immutable(), was);
    }
}
