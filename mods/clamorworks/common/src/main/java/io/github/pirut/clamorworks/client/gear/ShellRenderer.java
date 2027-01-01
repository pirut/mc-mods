package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.gear.Shell;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;

/** Charges and shells in the air: their own icon, facing whoever looks. */
public final class ShellRenderer extends EntityRenderer<Shell> {
    public ShellRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(Shell shell, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        // In the first moment it would fill the thrower's view
        if (shell.tickCount >= 2 || entityRenderDispatcher.camera.getEntity().distanceToSqr(shell) > 9) {
            ps.pushPose();
            ps.mulPose(entityRenderDispatcher.cameraOrientation());
            float size = shell.kind() == Shell.Kind.CANNON || shell.kind() == Shell.Kind.EMBER ? 1.6f : 1.1f;
            ps.scale(size, size, size);
            Minecraft.getInstance().getItemRenderer().renderStatic(shell.look(), ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, ps, buf, shell.level(), shell.getId());
            ps.popPose();
        }
        super.render(shell, entityYaw, partial, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(Shell entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
