package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

/** The thrown stone, tumbling the way it flies. */
public final class ShotRenderer extends EntityRenderer<SkarnShot> {
    private final PartModel model = PartModel.get("skarn_shot");
    private final PartModel.Options options = new PartModel.Options();

    public ShotRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.25f;
    }

    @Override
    public void render(SkarnShot shot, float entityYaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        ps.pushPose();
        // Projectiles measure yaw the other way round from creatures
        ps.mulPose(Axis.YP.rotationDegrees(180 + Mth.rotLerp(partialTick, shot.yRotO, shot.getYRot())));
        ps.translate(-0.5, 0, -0.5);
        options.grade = shot.grade();
        model.render(ps, buf, light, OverlayTexture.NO_OVERLAY, "idle", (shot.tickCount + partialTick) / 20f, options);
        ps.popPose();
        super.render(shot, entityYaw, partialTick, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SkarnShot entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
