package io.github.pirut.chunks3.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.chunks3.VerticalView;
import io.github.pirut.chunks3.client.ViewHeights;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side render culling for block entities outside the active {@link VerticalView} (covering both cube-rendered
 * and vanilla/global block entities, while preserving tall visuals like beacon beams whose render bounds overlap the
 * visible window).
 */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class CubicBlockEntityViewMixin {
    @Shadow public Camera camera;

    @Shadow @Nullable public abstract <E extends BlockEntity> BlockEntityRenderer<E> getRenderer(E blockEntity);

    @Inject(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"), cancellable = true)
    private <E extends BlockEntity> void chunks3$verticalView(E blockEntity, float partialTick, PoseStack poseStack,
                                                              MultiBufferSource bufferSource, CallbackInfo ci) {
        if (camera == null) return;
        VerticalView view = ViewHeights.near(camera.getPosition().y);
        if (view == null) return;
        BlockEntityRenderer<E> renderer = getRenderer(blockEntity);
        if (renderer != null && !ViewHeights.blockEntityVisible(view, blockEntity, renderer)) {
            ci.cancel();
        }
    }
}
