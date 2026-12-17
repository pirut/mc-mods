package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.gen.MicroGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells Microcosm of every block change the server sends to clients, so the micro-world follows the normal world. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Inject(method = "save", at = @At("RETURN"))
    private void microcosm$save(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        if (skipSave) return;
        MicroGenerator generator = Microcosm.generator((ServerLevel) (Object) this);
        if (generator != null) generator.save();
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void microcosm$blockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (oldState != newState) Microcosm.blockChanged((ServerLevel) (Object) this, pos, newState);
    }
}
