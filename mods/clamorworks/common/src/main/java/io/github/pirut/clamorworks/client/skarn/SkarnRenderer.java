package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

/** Draws any Skarn: standing eases into walking by pace, strikes and the fall play once. */
public final class SkarnRenderer extends EntityRenderer<SkarnEntity> {
    private static final float EASE_IN = 0.12f, EASE_OUT = 0.18f;
    /** Ticks over which a body fades at the end. */
    private static final float FADE = 8;

    private final SkarnKind kind;
    private final PartModel model;
    private final PartModel.Options options = new PartModel.Options();

    public SkarnRenderer(EntityRendererProvider.Context context, SkarnKind kind) {
        super(context);
        this.kind = kind;
        this.model = PartModel.get(kind.id);
        this.shadowRadius = kind.width * 0.55f;
        // A hovering thing throws a fainter shadow
        this.shadowStrength = kind == SkarnKind.LOBBER ? 0.6f : 1;
    }

    @Override
    public void render(SkarnEntity e, float entityYaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        PartModel.Options o = options;
        o.grade = e.grade();
        o.alpha = 1;
        o.mixAnim = null;
        o.mix = 0;
        float idle = (e.tickCount + partialTick) / 20f + (e.getId() * 7 % 40) / 20f, walk = e.walkSeconds(partialTick), pace = e.pace(partialTick);
        String anim;
        float time;
        float strike = e.strikeSeconds(partialTick), strikeLength = model.length("attack");
        if (e.deathTime > 0) {
            anim = "death";
            time = (e.deathTime + partialTick) / 20f;
            o.alpha = Mth.clamp((kind.deathTicks - e.deathTime - partialTick) / FADE, 0.02f, 1);
        } else if (strike >= 0 && strike < strikeLength) {
            anim = "attack";
            time = strike;
            // In from, and back to, whatever it was doing
            float in = Math.min(strike / EASE_IN, (strikeLength - strike) / EASE_OUT);
            if (in < 1) {
                boolean walking = pace > 0.5f;
                o.mixAnim = walking ? "walk" : "idle";
                o.mixTime = walking ? walk : idle;
                o.mix = 1 - Mth.clamp(in, 0, 1);
            }
        } else {
            anim = "idle";
            time = idle;
            if (pace > 0.01f) {
                o.mixAnim = "walk";
                o.mixTime = walk;
                o.mix = pace;
            }
        }
        ps.pushPose();
        // The model looks north; a body yaw of 0 looks south
        ps.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partialTick, e.yBodyRotO, e.yBodyRot)));
        ps.translate(-0.5, 0, -0.5);
        int overlay = OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(e.hurtTime > 0));
        model.render(ps, buf, light, overlay, anim, time, o);
        ps.popPose();
        super.render(e, entityYaw, partialTick, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SkarnEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
