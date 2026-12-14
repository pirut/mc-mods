package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.TinyWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notes each block a player places in the micro-world, so the normal world can show what was built. */
@Mixin(BlockItem.class)
abstract class BlockItemMixin {
    @Inject(method = "place", at = @At("RETURN"))
    private void microcosm$placed(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> info) {
        if (info.getReturnValue().consumesAction() && context.getLevel() instanceof ServerLevel level) {
            TinyWorld.built(level, context.getClickedPos(), context.getPlayer());
        }
    }
}
