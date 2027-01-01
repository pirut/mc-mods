package io.github.pirut.clamorworks.client.rail;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.rail.StationPostBlock;
import io.github.pirut.clamorworks.rail.StationPostBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A station post's pennant in the station's colour, and its name over it for who is near. */
public final class StationRenderer implements BlockEntityRenderer<StationPostBlockEntity> {
    private static final double NEAR = 28;

    private final Font font;
    private final PartModel model = PartModel.get("station_post");
    private final PartModel.Options options = new PartModel.Options();
    private final Map<String, Integer> tint = new HashMap<>();

    public StationRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
        options.boneTint = tint;
    }

    @Override
    public void render(StationPostBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        int color = be.color().getTextureDiffuseColor() & 0xFFFFFF;
        tint.put("flag", color);
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - be.getBlockState().getValue(StationPostBlock.FACING).toYRot()));
        ps.translate(-0.5, 0, -0.5);
        model.render(ps, buf, light, overlay, "idle", (level.getGameTime() % 24000 + partial) / 20f + (be.getBlockPos().hashCode() & 31) / 16f, options);
        ps.popPose();

        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        if (Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(eye) > NEAR * NEAR) return;
        Component name = Component.literal(be.name());
        ps.pushPose();
        ps.translate(0.5, 2.25, 0.5);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        ps.scale(0.025f, -0.025f, 0.025f);
        float x = -font.width(name) / 2f;
        int back = (int) (mc.options.getBackgroundOpacity(0.25f) * 255) << 24;
        font.drawInBatch(name, x, 0, 0xFF000000 | color, false, ps.last().pose(), buf, Font.DisplayMode.NORMAL, back, light);
        ps.popPose();
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(StationPostBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 2, p.getY(), p.getZ() - 2, p.getX() + 3, p.getY() + 3, p.getZ() + 3);
    }
}
