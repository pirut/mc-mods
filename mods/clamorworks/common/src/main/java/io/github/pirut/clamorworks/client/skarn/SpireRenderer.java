package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.SkarnSpire;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

/** A spire: its foot stays as it stands, the trunk above it turns to whom it looks at. There are never many, so each is posed afresh. */
public final class SpireRenderer extends EntityRenderer<SkarnSpire> {
    private static final double FAR = 30;
    private static final float HURT = 0.5f, FADE = 8;
    private final PartModel near = PartModel.get("spire"), far = PartModel.get("spire_far"), cinder = PartModel.get("spire_cinder"), cinderFar = PartModel.get("spire_cinder_far");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] yaw = new float[3], pitch = new float[3];

    public SpireRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 1.1f;
        options.extraRot = Map.of("yaw", yaw, "pitch", pitch);
    }

    @Override
    public void render(SkarnSpire e, float entityYaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        boolean close = entityRenderDispatcher.distanceToSqr(e) < FAR * FAR;
        PartModel model = e.cinder() ? close ? cinder : cinderFar : close ? near : far;
        // The model's yaw is 0 to the north and grows towards west, and its pitch grows upwards
        yaw[1] = 180 - Mth.rotLerp(partialTick, e.yBodyRotO, e.yBodyRot);
        pitch[0] = Mth.clamp(-Mth.lerp(partialTick, e.xRotO, e.getXRot()), -35, 40);
        PartModel.Options o = options;
        o.grade = e.cinder() ? 0 : e.grade();
        o.alpha = 1;
        o.mixAnim = null;
        o.mix = 0;
        String anim = "idle";
        float age = (e.tickCount + partialTick) / 20f, time = age + e.getId() * 7 % 40 / 20f, strike = e.strikeSeconds(partialTick);
        if (e.deathTime > 0) {
            anim = "death";
            time = (e.deathTime + partialTick) / 20f;
            // Its head has to be level again, or the pieces sink into the ground
            pitch[0] *= Math.max(0, 1 - (e.deathTime + partialTick) / 8);
            o.alpha = Mth.clamp((e.kind().deathTicks - e.deathTime - partialTick) / FADE, 0.02f, 1);
        } else if (e.growing()) {
            anim = "grow";
            time = Math.min(age, model.length("grow"));
        } else if (strike >= 0 && strike < model.length("attack")) {
            anim = "attack";
            time = strike;
        }
        if (e.hurtTime > 0 && e.deathTime <= 0 && model.hasAnim("hurt")) {
            o.mixAnim = "hurt";
            o.mixTime = HURT - (e.hurtTime - partialTick) / 20f;
            o.mix = 0.5f;
        }
        ps.pushPose();
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buf, light, OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(e.hurtTime > 0)), anim, time, o);
        ps.popPose();
        if (e.hasCustomName()) super.render(e, entityYaw, partialTick, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SkarnSpire entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
