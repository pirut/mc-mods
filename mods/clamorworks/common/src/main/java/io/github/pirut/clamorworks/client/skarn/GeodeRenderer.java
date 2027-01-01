package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The moving stones of a geode; the chunk draws its base. There are three shapes, and from far off a few faces do (docs/art/skarn.md). */
public final class GeodeRenderer implements BlockEntityRenderer<GeodeBlockEntity> {
    private static final double FAR = 32;
    private static final PartModel[] SHAPES = shapes(""), SHAPES_FAR = shapes("_far"), CINDERS = shapes("_cinder"), CINDERS_FAR = shapes("_cinder_far");

    private static PartModel[] shapes(String more) {
        return new PartModel[] {PartModel.get("geode" + more), PartModel.get("geode_small" + more), PartModel.get("geode_tall" + more)};
    }

    private final PartModel.Options options = new PartModel.Options();

    public GeodeRenderer(BlockEntityRendererProvider.Context context) {}

    /** Which of the equally likely shapes the chunk shows at a place: the pick of vanilla's {@code WeightedBakedModel}. */
    private static int shape(BlockPos pos) {
        return Math.max(0, Math.abs((int) RandomSource.create(Mth.getSeed(pos)).nextLong()) % SHAPES.length);
    }

    @Override
    public void render(GeodeBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(GeodeBlock.FACING)) return;
        BlockPos pos = be.getBlockPos();
        boolean far = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(Vec3.atCenterOf(pos)) > FAR * FAR;
        boolean cinder = be.grade() == SkarnEntity.CINDERS;
        PartModel model = (cinder ? far ? CINDERS_FAR : CINDERS : far ? SHAPES_FAR : SHAPES)[shape(pos)];
        options.grade = cinder ? 0 : be.grade();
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
        return new AABB(p.getX() - 1.5, p.getY(), p.getZ() - 1.5, p.getX() + 2.5, p.getY() + 4, p.getZ() + 2.5);
    }
}
