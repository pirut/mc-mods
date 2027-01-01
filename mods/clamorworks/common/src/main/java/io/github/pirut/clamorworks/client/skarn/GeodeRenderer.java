package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** The moving stones of a geode; the chunk draws its base. */
public final class GeodeRenderer implements BlockEntityRenderer<GeodeBlockEntity> {
    private final PartModel model = PartModel.get("geode");
    private final PartModel.Options options = new PartModel.Options();

    public GeodeRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(GeodeBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(GeodeBlock.FACING)) return;
        options.grade = be.grade();
        float idle = be.idleSeconds(partialTick), hurt = be.hurtSeconds(partialTick), hurtLength = model.length("hurt");
        boolean hit = hurt >= 0 && hurt < hurtLength;
        options.mixAnim = hit ? "hurt" : null;
        options.mixTime = hurt;
        // Takes over at once and lets go gently
        options.mix = hit ? Math.min(1, (hurtLength - hurt) / 0.2f) : 0;
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - state.getValue(GeodeBlock.FACING).toYRot()));
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buf, light, overlay, "idle", idle, options);
        ps.popPose();
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(GeodeBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 1.5, p.getY(), p.getZ() - 1.5, p.getX() + 2.5, p.getY() + 3, p.getZ() + 2.5);
    }
}
