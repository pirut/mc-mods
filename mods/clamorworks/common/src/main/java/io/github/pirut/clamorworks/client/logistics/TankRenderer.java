package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.logistics.TankBlock;
import io.github.pirut.clamorworks.logistics.TankBlockEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** The upper part of a tank, which is too tall for a block model, and the fluid in it. */
public final class TankRenderer implements BlockEntityRenderer<TankBlockEntity> {
    /** The model's `fluid` bone is one pixel high; this many fill the glass. */
    private static final float FULL = 38;

    private final PartModel model = PartModel.get("tank");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] scale = {1, 1, 1};
    private final Map<String, Integer> tint = new HashMap<>();
    private static final Set<String> FLUID = Set.of("fluid");

    public TankRenderer(BlockEntityRendererProvider.Context context) {
        options.extraScale = Map.of("fluid", scale);
        options.boneTint = tint;
    }

    @Override
    public void render(TankBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        if (be.getLevel() == null) return;
        float level = be.shownLevel(BeltWorld.of(be.getLevel()).clock(partialTick));
        Fluid fluid = be.shownFluid();
        options.hidden = fluid == null || level < 0.002f ? FLUID : null;
        scale[1] = Math.max(0.05f, level * FULL);
        if (fluid != null) tint.put("fluid", fluid.color() & 0xFFFFFF);
        ps.pushPose();
        BeltRenderer.turn(ps, be.getBlockState().getValue(TankBlock.FACING).get2DDataValue() + 2 & 3);
        model.render(ps, buf, light, overlay, null, 0, options);
        ps.popPose();
    }

    @Override
    public int getViewDistance() {
        return 128;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(TankBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 1, p.getY(), p.getZ() - 1, p.getX() + 2, p.getY() + 3.25, p.getZ() + 2);
    }
}
