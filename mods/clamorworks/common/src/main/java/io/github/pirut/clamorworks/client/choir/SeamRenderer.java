package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.choir.MotherSeamBlock;
import io.github.pirut.clamorworks.choir.MotherSeamBlockEntity;
import io.github.pirut.clamorworks.client.PartModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** What moves on the Mother Seam: its lips, and what beats between them. */
public final class SeamRenderer implements BlockEntityRenderer<MotherSeamBlockEntity> {
    private final PartModel model = PartModel.get("mother_seam");
    private final PartModel.Options options = new PartModel.Options();

    public SeamRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MotherSeamBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(MotherSeamBlock.SHUT)) return;
        boolean shut = state.getValue(MotherSeamBlock.SHUT);
        float since = be.changedSeconds(partial), hurt = be.hurtSeconds(partial);
        String anim = shut ? "shut" : since < model.length("open") ? "open" : "idle";
        float time = shut || anim.equals("open") ? since : be.idleSeconds(partial);
        options.mixAnim = null;
        options.mix = 0;
        if (hurt >= 0 && hurt < model.length("hurt")) {
            options.mixAnim = "hurt";
            options.mixTime = hurt;
            options.mix = 1;
            options.mixOnTop = true;
        }
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - state.getValue(MotherSeamBlock.FACING).toYRot()));
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buf, light, overlay, anim, time, options);
        ps.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(MotherSeamBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(MotherSeamBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(3, 5, 3);
    }
}
