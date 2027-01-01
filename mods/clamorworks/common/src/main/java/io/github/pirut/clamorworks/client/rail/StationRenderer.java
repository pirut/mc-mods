package io.github.pirut.clamorworks.client.rail;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.rail.StationPostBlock;
import io.github.pirut.clamorworks.rail.StationPostBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** A station post's pennant in the station's colour, and its name over it for who is near: white, with a mark in that colour before it. */
public final class StationRenderer implements BlockEntityRenderer<StationPostBlockEntity> {
    private static final double NEAR = 32;
    /** From here on the name grows with the distance, or nobody could read it. */
    private static final double CLOSE = 9, MOST = 2.5;
    private static final int PLATE = 0xC0141418, HEIGHT = 9;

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
        double far = Math.sqrt(Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(eye));
        if (far > NEAR) return;
        Component name = Component.empty().append(Component.literal("\u25A0 ").withStyle(s -> s.withColor(color))).append(be.name());
        ps.pushPose();
        // Its lower edge stays right above the lantern
        ps.translate(0.5, 2.05, 0.5);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float size = 0.025f * (float) Mth.clamp(far / CLOSE, 1, MOST);
        ps.scale(size, -size, size);
        int w = font.width(name);
        float x = -w / 2f;
        // The plate by itself and the letters in front of it, as the game draws its text displays: in one go they lie at the same depth and cover each
        // other. As bright at night as by day: it is there to be read
        Matrix4f at = ps.last().pose();
        VertexConsumer plate = buf.getBuffer(RenderType.textBackground());
        plate.addVertex(at, x - 2, -HEIGHT - 2, 0).setColor(PLATE).setLight(LightTexture.FULL_BRIGHT);
        plate.addVertex(at, x - 2, 1, 0).setColor(PLATE).setLight(LightTexture.FULL_BRIGHT);
        plate.addVertex(at, x + w + 1, 1, 0).setColor(PLATE).setLight(LightTexture.FULL_BRIGHT);
        plate.addVertex(at, x + w + 1, -HEIGHT - 2, 0).setColor(PLATE).setLight(LightTexture.FULL_BRIGHT);
        font.drawInBatch(name, x, -HEIGHT, 0xFFFFFFFF, false, at, buf, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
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
