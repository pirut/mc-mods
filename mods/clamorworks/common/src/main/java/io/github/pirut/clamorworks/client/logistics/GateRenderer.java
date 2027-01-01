package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.logistics.GateBlock;
import io.github.pirut.clamorworks.logistics.GateBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;

/** The moving parts of an Echo Gate, the crystals that show how full its battery is, and the veil in the ring with the name of the place behind it. */
public final class GateRenderer implements BlockEntityRenderer<GateBlockEntity> {
    private static final ResourceLocation VEIL = Clamorworks.id("block/echo_veil");
    private static final int UNLIT = 0x2A3236;
    private static final float HALF = (float) GateRules.HALF, LOW = (float) GateRules.FLOOR, HIGH = (float) GateRules.HIGH;
    /** The veil is drawn in tiles of one block that drift: two layers, apart by this much, so that they never flicker. */
    private static final float[][] LAYERS = {{0.012f, 0.006f, -0.03f, 210}, {-0.007f, 0.010f, 0.03f, 150}};
    private static final float NAME_SIZE = 0.022f;
    private static final int NAME_RANGE = 32;

    private final PartModel model = PartModel.get("echo_gate");
    private final PartModel.Options options = new PartModel.Options();
    private final Map<String, Integer> tint = new HashMap<>();
    private final Font font;

    public GateRenderer(BlockEntityRendererProvider.Context context) {
        font = context.getFont();
        options.boneTint = tint;
        options.mixAnim = "work";
    }

    @Override
    public void render(GateBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        if (be.getLevel() == null) return;
        float veil = be.veil(partialTick), wound = be.wound(partialTick);
        double time = BeltWorld.of(be.getLevel()).clock(partialTick);
        for (int i = 0; i < GateBlockEntity.CRYSTALS; i++) tint.put("crystal" + i, i < be.lit() ? 0xFFFFFF : UNLIT);
        tint.put("plate", be.color().getTextureDiffuseColor() & 0xFFFFFF);
        // The jaws close on the ring, then the veil comes and the crystals breathe
        options.mix = veil;
        options.mixTime = (float) (time / 20 % 3600);
        options.glow = be.lit() == 0 ? 0 : 1;
        ps.pushPose();
        BeltRenderer.turn(ps, be.getBlockState().getValue(GateBlock.FACING).get2DDataValue() + 2 & 3);
        model.render(ps, buf, light, overlay, "open", wound, options);
        if (veil > 0) {
            ps.translate(0.5, 0, 0.5);
            veil(ps, buf, be.goalColor().getTextureDiffuseColor() & 0xFFFFFF, veil, time);
            double away = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(be.getBlockPos().getCenter());
            if (veil > 0.5f && away < NAME_RANGE * NAME_RANGE) name(ps, buf, be);
        }
        ps.popPose();
    }

    private void veil(PoseStack ps, MultiBufferSource buf, int color, float up, double time) {
        TextureAtlasSprite s = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(VEIL);
        VertexConsumer out = buf.getBuffer(RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS));
        PoseStack.Pose pose = ps.last();
        // Opens from the middle
        float half = HALF * up, mid = (LOW + HIGH) / 2, low = mid - (mid - LOW) * up, high = mid + (HIGH - mid) * up;
        for (float[] layer : LAYERS) {
            float sx = Mth.frac((float) (time * layer[0] % 1 + 1)), sy = Mth.frac((float) (time * layer[1] % 1 + 1)), z = layer[2];
            int argb = (int) (layer[3] * up) << 24 | color;
            for (int i = Mth.floor(-half - sx); i < half - sx; i++) {
                for (int j = Mth.floor(low - sy); j < high - sy; j++) {
                    float x0 = Math.max(-half, i + sx), x1 = Math.min(half, i + 1 + sx), y0 = Math.max(low, j + sy), y1 = Math.min(high, j + 1 + sy);
                    if (x0 >= x1 || y0 >= y1) continue;
                    float u0 = s.getU(x0 - i - sx), u1 = s.getU(x1 - i - sx), v0 = s.getV(1 - (y0 - j - sy)), v1 = s.getV(1 - (y1 - j - sy));
                    point(out, pose, x0, y0, z, argb, u0, v0);
                    point(out, pose, x1, y0, z, argb, u1, v0);
                    point(out, pose, x1, y1, z, argb, u1, v1);
                    point(out, pose, x0, y1, z, argb, u0, v1);
                }
            }
        }
    }

    private static void point(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int argb, float u, float v) {
        out.addVertex(pose, x, y, z).setColor(argb).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    /** In the ring, readable from both sides. */
    private void name(PoseStack ps, MultiBufferSource buf, GateBlockEntity be) {
        String text = be.goal();
        if (text.isEmpty()) return;
        float size = Math.min(NAME_SIZE, (2 * HALF - 0.4f) / font.width(text));
        for (int side = 0; side < 2; side++) {
            ps.pushPose();
            ps.translate(0, 3.1, 0);
            if (side == 0) ps.mulPose(Axis.YP.rotationDegrees(180));
            ps.translate(0, 0, 0.09);
            ps.scale(size, -size, size);
            font.drawInBatch(text, -font.width(text) / 2f, -4, 0xFFFFFFFF, false, ps.last().pose(), buf, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
            ps.popPose();
        }
    }

    @Override
    public boolean shouldRenderOffScreen(GateBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(GateBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 2, p.getY(), p.getZ() - 2, p.getX() + 3, p.getY() + 6, p.getZ() + 3);
    }
}
