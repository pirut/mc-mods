package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

/** The thrown stone, tumbling the way it flies; and the spire's shard, point first. */
public final class ShotRenderer extends EntityRenderer<SkarnShot> {
    private final PartModel model, cinder;
    private final boolean straight;
    private final PartModel.Options options = new PartModel.Options();

    public ShotRenderer(EntityRendererProvider.Context context) {
        this(context, "skarn_shot", false);
    }

    /** @param straight the model points north, lies round the middle of its block, and is to point where it flies */
    public ShotRenderer(EntityRendererProvider.Context context, String model, boolean straight) {
        super(context);
        this.model = PartModel.get(model);
        cinder = PartModel.get(model + "_cinder");
        this.straight = straight;
        shadowRadius = 0.25f;
    }

    @Override
    public void render(SkarnShot shot, float entityYaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        ps.pushPose();
        // Projectiles measure yaw the other way round from creatures
        ps.mulPose(Axis.YP.rotationDegrees(180 + Mth.rotLerp(partialTick, shot.yRotO, shot.getYRot())));
        if (straight) {
            ps.translate(0, shot.getBbHeight() * 0.5, 0);
            ps.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, shot.xRotO, shot.getXRot())));
        }
        ps.translate(-0.5, straight ? -0.5 : 0, -0.5);
        boolean burns = shot.skin() == SkarnEntity.CINDERS;
        options.grade = burns ? 0 : shot.skin();
        (burns ? cinder : model).render(ps, buf, light, OverlayTexture.NO_OVERLAY, "idle", (shot.tickCount + partialTick) / 20f, options);
        ps.popPose();
        super.render(shot, entityYaw, partialTick, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SkarnShot entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
