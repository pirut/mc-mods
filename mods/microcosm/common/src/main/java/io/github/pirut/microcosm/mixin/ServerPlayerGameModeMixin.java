package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.TinyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notes each block a player breaks in the micro-world, so a build taken down is gone from the normal world too. */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    @Shadow protected ServerLevel level;

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void microcosm$broke(BlockPos pos, CallbackInfoReturnable<Boolean> info) {
        if (info.getReturnValue()) TinyWorld.built(level, pos);
    }
}
