package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.logistics.PostBlock;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.logistics.PostKind;
import io.github.pirut.clamorworks.world.Spot;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** The top of a power pole, and its wires: thin ribbons turned to the camera, hanging in a shallow curve and swaying a little. */
public final class PostRenderer implements BlockEntityRenderer<PostBlockEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("block/white_concrete");
    /** A live wire, and one of a pole that is switched off: that one also hangs this much lower. */
    private static final int WIRE = 0xFF5A4238, DEAD = 0xFF2B2624;
    private static final float SLACK = 1.5f;
    /** The insulators of a pole that is off. */
    private static final int DULL = 0x40464C;
    private static final int MOST_STEPS = 18;

    private final PartModel[] models = new PartModel[PostKind.values().length];
    private final PartModel.Options options = new PartModel.Options();
    private final Map<String, Integer> tint = new HashMap<>();
    private final Brush brush = new Brush();
    private final float[] px = new float[MOST_STEPS + 1], py = new float[MOST_STEPS + 1], pz = new float[MOST_STEPS + 1];
    /** Of the wire being drawn. */
    private int color;
    private float slacker;

    public PostRenderer(BlockEntityRendererProvider.Context context) {
        for (PostKind k : PostKind.values()) models[k.ordinal()] = PartModel.get(k.id);
        options.mixAnim = "off";
        options.boneTint = tint;
    }

    @Override
    public void render(PostBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        PostKind kind = be.kind();
        BlockPos pos = be.getBlockPos();
        int top = LevelRenderer.getLightColor(level, pos.above(kind.height - 1));
        Direction facing = be.getBlockState().getValue(PostBlock.FACING);
        ps.pushPose();
        BeltRenderer.turn(ps, facing.get2DDataValue() + 2 & 3);
        double time = BeltWorld.of(level).clock(partialTick);
        float slack = be.slack(time);
        // Lever down and glass dark, in step with the wires
        options.mix = slack;
        tint.put("glass", shade(0xFFFFFF, DULL, slack));
        models[kind.ordinal()].render(ps, buf, top, overlay, null, 0, slack > 0 ? options : null);
        ps.popPose();
        if (be.wireCount() == 0) return;
        TextureAtlasSprite white = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(WHITE);
        float u = (white.getU0() + white.getU1()) / 2, v = (white.getV0() + white.getV1()) / 2;
        Brush b = brush.begin(ps, buf, top, overlay);
        for (int i = 0; i < be.wireCount(); i++) {
            BlockPos far = be.wire(i);
            // One end draws the wire; the other only when that one isn't here
            boolean there = level.isLoaded(far);
            if (there && Spot.key(pos) > Spot.key(far)) continue;
            PostKind farKind = kind;
            Direction farFacing = facing;
            int farLight = top;
            float hang = slack;
            if (there && level.getBlockEntity(far) instanceof PostBlockEntity other) {
                farKind = other.kind();
                farFacing = other.getBlockState().getValue(PostBlock.FACING);
                farLight = LevelRenderer.getLightColor(level, far.above(farKind.height - 1));
                hang = Math.max(hang, other.slack(time));
            }
            color = 0xFF000000 | shade(WIRE, DEAD, hang);
            slacker = 1 + SLACK * hang;
            wires(b, kind, facing, top, farKind, farFacing, farLight, far.getX() - pos.getX(), far.getY() - pos.getY(), far.getZ() - pos.getZ(),
                    time + (pos.asLong() ^ far.asLong()) % 97, u, v);
        }
    }

    /** From one colour to another, without alpha. */
    private static int shade(int from, int to, float t) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) out |= (int) Mth.lerp(t, from >> s & 255, to >> s & 255) << s;
        return out;
    }

    private void wires(Brush b, PostKind a, Direction aFacing, int aLight, PostKind c, Direction cFacing, int cLight, int dx, int dy, int dz,
                       double time, float u, float v) {
        // Left insulators to left ones, seen along the wire, so the two never cross
        Direction aArm = aFacing.getClockWise(), cArm = cFacing.getClockWise();
        int aSide = aArm.getStepX() * -dz + aArm.getStepZ() * dx >= 0 ? 1 : -1, cSide = cArm.getStepX() * -dz + cArm.getStepZ() * dx >= 0 ? 1 : -1;
        for (int row = 0; row < Math.min(a.insulators.length, c.insulators.length); row++) {
            float[] p = a.insulators[row], q = c.insulators[row];
            for (int side = -1; side <= 1; side += 2) {
                float ao = p[0] / 16 * aSide * side, co = q[0] / 16 * cSide * side;
                wire(b, 0.5f + aArm.getStepX() * ao, p[1] / 16, 0.5f + aArm.getStepZ() * ao, aLight,
                        dx + 0.5f + cArm.getStepX() * co, dy + q[1] / 16, dz + 0.5f + cArm.getStepZ() * co, cLight, time + row * 11 + side * 5, u, v);
            }
        }
    }

    private void wire(Brush b, float x0, float y0, float z0, int light0, float x1, float y1, float z1, int light1, double time, float u, float v) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0, len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        int n = Mth.clamp((int) (len * 1.2f) + 2, 4, MOST_STEPS);
        float sag = (0.05f + len * 0.055f) * slacker, flat = Math.max(0.01f, Mth.sqrt(dx * dx + dz * dz));
        float sway = (float) (Math.sin(time * 0.045) + 0.4 * Math.sin(time * 0.11 + 2)) * 0.008f * len, sx = -dz / flat * sway, sz = dx / flat * sway;
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n, hang = 4 * t * (1 - t);
            px[i] = x0 + dx * t + sx * hang;
            py[i] = y0 + dy * t - sag * hang;
            pz[i] = z0 + dz * t + sz * hang;
        }
        float ox = 0, oy = 0, oz = 0;
        int lit = 0;
        for (int i = 0; i <= n; i++) {
            int from = Math.max(0, i - 1), to = Math.min(n, i + 1);
            float ax = px[to] - px[from], ay = py[to] - py[from], az = pz[to] - pz[from];
            float vx = b.camX - px[i], vy = b.camY - py[i], vz = b.camZ - pz[i];
            float cx = ay * vz - az * vy, cy = az * vx - ax * vz, cz = ax * vy - ay * vx;
            // Never thinner than about a pixel, or it breaks up in the distance
            float half = Math.max(0.018f, 0.0008f * Mth.sqrt(vx * vx + vy * vy + vz * vz));
            float k = half / Math.max(1e-4f, Mth.sqrt(cx * cx + cy * cy + cz * cz));
            cx *= k;
            cy *= k;
            cz *= k;
            int l = blend(light0, light1, i / (float) n);
            if (i > 0) {
                int j = i - 1;
                b.light = lit;
                b.point(px[j] + ox, py[j] + oy, pz[j] + oz, color, u, v);
                b.light = l;
                b.point(px[i] + cx, py[i] + cy, pz[i] + cz, color, u, v);
                b.point(px[i] - cx, py[i] - cy, pz[i] - cz, color, u, v);
                b.light = lit;
                b.point(px[j] - ox, py[j] - oy, pz[j] - oz, color, u, v);
            }
            ox = cx;
            oy = cy;
            oz = cz;
            lit = l;
        }
    }

    /** Block and sky light between the two ends. */
    private static int blend(int a, int b, float t) {
        int block = (int) Mth.lerp(t, a & 0xFFFF, b & 0xFFFF), sky = (int) Mth.lerp(t, a >>> 16, b >>> 16);
        return block | sky << 16;
    }

    /** Wires are seen from where their post isn't. */
    @Override
    public boolean shouldRenderOffScreen(PostBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 160;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(PostBlockEntity be) {
        BlockPos p = be.getBlockPos();
        AABB box = new AABB(p).expandTowards(0, be.kind().height, 0);
        for (int i = 0; i < be.wireCount(); i++) box = box.minmax(new AABB(be.wire(i)).expandTowards(0, 4, 0));
        // The pylon's beam sticks out, wires hang from its ends and sway
        return box.inflate(1);
    }
}
