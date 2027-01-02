package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.gear.TinHopper;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;

/** The wind-up toy. */
public final class HopperRenderer extends EntityRenderer<TinHopper> {
    private final PartModel model = PartModel.get("tin_hopper");
    private final PartModel.Options options = new PartModel.Options();

    public HopperRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.2f;
        options.skipBaked = false;
    }

    @Override
    public void render(TinHopper h, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partial, h.yRotO, h.getYRot())));
        ps.translate(-0.5, 0, -0.5);
        if (model.hasBone("body")) model.render(ps, buf, light, OverlayTexture.NO_OVERLAY, "hop", (h.tickCount + partial) / 20 + h.getId() * 0.17f, options);
        else Glow.box(ps, buf, new AABB(0.3, 0.1, 0.3, 0.7, 0.5, 0.7), 0xB8B4AA, 1);
        ps.popPose();
        super.render(h, entityYaw, partial, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(TinHopper entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
