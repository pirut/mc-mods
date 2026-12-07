package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.InPlace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A small player does not reach the blocks of the normal world: a full-size block beside them is a cliff they aim at
 * small block by small block, so the game's own aim at the whole block (its outline, mining it) is taken away.
 */
@Mixin(GameRenderer.class)
abstract class PickMixin {
    @Inject(method = "pick(F)V", at = @At("TAIL"))
    private void microcosm$noFullSizeBlocks(float partialTick, CallbackInfo info) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getScale() > InPlace.WALKS) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        mc.hitResult = BlockHitResult.miss(hit.getLocation(), hit.getDirection(), hit.getBlockPos());
    }
}
