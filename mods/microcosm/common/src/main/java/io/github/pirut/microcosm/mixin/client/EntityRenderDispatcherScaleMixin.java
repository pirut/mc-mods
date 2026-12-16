package io.github.pirut.microcosm.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.Sized;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A thing from a small hand (a dropped item, a snowball, an arrow) is drawn as small as it is. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherScaleMixin {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private <E extends Entity> void microcosm$small(E entity, double x, double y, double z, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light,
            CallbackInfo info) {
        if (entity instanceof Sized sized) {
            float size = sized.microcosm$size();
            if (size < 0.999F) pose.scale(size, size, size);
        }
    }
}
