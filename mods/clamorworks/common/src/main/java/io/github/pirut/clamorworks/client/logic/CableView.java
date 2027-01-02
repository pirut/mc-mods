package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.logic.Cables;
import io.github.pirut.clamorworks.logic.Knotted;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** The signal cables around the player: what the server told of them, and drawing them as thin ribbons that hang a little. */
public final class CableView {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("block/white_concrete");
    private static final int[] COLORS = {0xFF5B93FF, 0xFFFFCC3D}, DARK = {0xFF3A6BDC, 0xFFD9981C};
    /** Block light they have at least, as if the enamel shone a little: the two colours are to be told apart at night too. */
    private static final int GLOW = 8 << 4;
    /** Blocks within which they are drawn, and within which they hang in a curve of many pieces. */
    private static final double RANGE = 72, CLOSE = 20;
    private static final int STEPS = 9;
    /** Half a cable's width, and half a knob's. */
    private static final float HALF = 0.032f, KNOB = 1.5f / 16;

    /** Long ago, but not so long that the time since then is more than a number holds. */
    private static final long NEVER = Long.MIN_VALUE / 2;

    private static final class Cable {
        final BlockPos a, b;
        final int color;
        final Vec3 from, to;
        /** Looked up again once a second: light at both ends, and whether a knob is needed there. */
        int lightA, lightB;
        boolean knobA, knobB;
        long fresh = NEVER;

        Cable(BlockPos a, BlockPos b, int color, int knobA, int knobB) {
            this.a = a;
            this.b = b;
            this.color = color & 1;
            from = spot(a, knobA);
            to = spot(b, knobB);
        }
    }

    private static final Long2ObjectOpenHashMap<Cable[]> CHUNKS = new Long2ObjectOpenHashMap<>();
    private static ClientLevel level;
    /** The end in the player's hand, or null. */
    private static Vec3 held;
    private static int heldColor;

    private static Vec3 spot(BlockPos pos, int knob) {
        int[] p = Cables.place(knob);
        return new Vec3(pos.getX() + p[0] / 16.0, pos.getY() + p[1] / 16.0, pos.getZ() + p[2] / 16.0);
    }

    /** Another world: everything comes anew. */
    private static boolean here() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            CHUNKS.clear();
            held = null;
        }
        return level != null;
    }

    public static void cables(CompoundTag tag) {
        if (!here()) return;
        long[] ends = Spots.in(tag.getLongArray("ends"));
        int[] data = tag.getIntArray("data");
        int n = Math.min(ends.length / 2, data.length / 3);
        Cable[] list = new Cable[n];
        for (int i = 0; i < n; i++) list[i] = new Cable(Spot.of(ends[2 * i]), Spot.of(ends[2 * i + 1]), data[3 * i], data[3 * i + 1], data[3 * i + 2]);
        if (n == 0) CHUNKS.remove(tag.getLong("chunk"));
        else CHUNKS.put(tag.getLong("chunk"), list);
    }

    /** Whether a cable ends at this block. For the label at the crosshair, so only ever asked about one block at a time. */
    public static boolean tied(BlockPos pos) {
        if (!here() || CHUNKS.isEmpty()) return false;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        // A cable is kept with one of its ends, which may be up to a chunk or two away
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                Cable[] list = CHUNKS.get(ChunkPos.asLong(x, z));
                if (list != null) for (Cable c : list) if (c.a.equals(pos) || c.b.equals(pos)) return true;
            }
        }
        return false;
    }

    public static void hold(CompoundTag tag) {
        if (!here()) return;
        held = tag.contains("pos") ? spot(Spot.get(tag, "pos"), tag.getInt("knob")) : null;
        heldColor = tag.getInt("color") & 1;
    }

    // ------------------------------------------------------------------ drawing

    private static final float[] PX = new float[STEPS + 1], PY = new float[STEPS + 1], PZ = new float[STEPS + 1];

    public static void paint(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        if (!here() || CHUNKS.isEmpty() && held == null) return;
        Vec3 cam = camera.getPosition();
        TextureAtlasSprite white = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(WHITE);
        float u = (white.getU0() + white.getU1()) / 2, v = (white.getV0() + white.getV1()) / 2;
        VertexConsumer out = buffers.getBuffer(Sheets.cutoutBlockSheet());
        PoseStack.Pose pose = ps.last();
        long now = level.getGameTime();
        int cx = Mth.floor(cam.x) >> 4, cz = Mth.floor(cam.z) >> 4, far = (int) (RANGE / 16) + 2;
        for (var e : CHUNKS.long2ObjectEntrySet()) {
            long chunk = e.getLongKey();
            if (Math.abs(ChunkPos.getX(chunk) - cx) > far || Math.abs(ChunkPos.getZ(chunk) - cz) > far) continue;
            for (Cable c : e.getValue()) {
                double away = Math.min(c.from.distanceToSqr(cam), c.to.distanceToSqr(cam));
                if (away > RANGE * RANGE || !level.isLoaded(c.a) && !level.isLoaded(c.b)) continue;
                if (now - c.fresh > 20 || now < c.fresh) refresh(c, now);
                hang(out, pose, cam, c.from, c.to, c.lightA, c.lightB, c.color, away < CLOSE * CLOSE ? STEPS : away < 4 * CLOSE * CLOSE ? 4 : 2, u, v);
                if (away > 4 * CLOSE * CLOSE) continue;
                if (c.knobA) knob(out, pose, cam, c.from, c.lightA, c.color, u, v);
                if (c.knobB) knob(out, pose, cam, c.to, c.lightB, c.color, u, v);
            }
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (held == null || player == null) return;
        // To about where the hand is
        Vec3 look = player.getViewVector(partial), side = look.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 hand = player.getEyePosition(partial).add(look.scale(0.7)).add(side.scale(0.35)).add(0, -0.35, 0);
        int light = light(player.blockPosition(), player.getEyePosition(partial));
        hang(out, pose, cam, held, hand, light, light, heldColor, STEPS, u, v);
        knob(out, pose, cam, held, light, heldColor, u, v);
    }

    private static void refresh(Cable c, long now) {
        c.fresh = now;
        c.lightA = light(c.a, c.from);
        c.lightB = light(c.b, c.to);
        c.knobA = level.isLoaded(c.a) && !(level.getBlockState(c.a).getBlock() instanceof Knotted);
        c.knobB = level.isLoaded(c.b) && !(level.getBlockState(c.b).getBlock() instanceof Knotted);
    }

    /** At the cable's end, or around it if that is inside a solid block. */
    private static int light(BlockPos pos, Vec3 at) {
        if (!level.isLoaded(pos)) return LightTexture.FULL_SKY;
        int a = LevelRenderer.getLightColor(level, BlockPos.containing(at)), b = LevelRenderer.getLightColor(level, BlockPos.containing(at).above());
        return Math.max(GLOW, Math.max(a & 0xFFFF, b & 0xFFFF)) | Math.max(a >>> 16, b >>> 16) << 16;
    }

    private static void hang(VertexConsumer out, PoseStack.Pose pose, Vec3 cam, Vec3 from, Vec3 to, int lightA, int lightB, int color, int n, float u, float v) {
        float x0 = (float) (from.x - cam.x), y0 = (float) (from.y - cam.y), z0 = (float) (from.z - cam.z);
        float dx = (float) (to.x - from.x), dy = (float) (to.y - from.y), dz = (float) (to.z - from.z), len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        float sag = 0.03f + len * 0.045f;
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            PX[i] = x0 + dx * t;
            PY[i] = y0 + dy * t - sag * 4 * t * (1 - t);
            PZ[i] = z0 + dz * t;
        }
        float ox = 0, oy = 0, oz = 0;
        int lit = 0;
        for (int i = 0; i <= n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n, i + 1);
            float ax = PX[b] - PX[a], ay = PY[b] - PY[a], az = PZ[b] - PZ[a];
            // Square to the way it runs and to the way it is looked at; the camera is at 0, 0, 0
            float wx = ay * -PZ[i] + az * PY[i], wy = az * -PX[i] + ax * PZ[i], wz = ax * -PY[i] + ay * PX[i];
            float away = Mth.sqrt(PX[i] * PX[i] + PY[i] * PY[i] + PZ[i] * PZ[i]);
            float k = Math.max(HALF, 0.0009f * away) / Math.max(1e-4f, Mth.sqrt(wx * wx + wy * wy + wz * wz));
            wx *= k;
            wy *= k;
            wz *= k;
            int l = blend(lightA, lightB, i / (float) n);
            if (i > 0) {
                int j = i - 1;
                point(out, pose, PX[j] + ox, PY[j] + oy, PZ[j] + oz, COLORS[color], u, v, lit);
                point(out, pose, PX[i] + wx, PY[i] + wy, PZ[i] + wz, COLORS[color], u, v, l);
                point(out, pose, PX[i] - wx, PY[i] - wy, PZ[i] - wz, DARK[color], u, v, l);
                point(out, pose, PX[j] - ox, PY[j] - oy, PZ[j] - oz, DARK[color], u, v, lit);
            }
            ox = wx;
            oy = wy;
            oz = wz;
            lit = l;
        }
    }

    private static int blend(int a, int b, float t) {
        int block = (int) Mth.lerp(t, a & 0xFFFF, b & 0xFFFF), sky = (int) Mth.lerp(t, a >>> 16, b >>> 16);
        return block | sky << 16;
    }

    /** A small cube. */
    private static void knob(VertexConsumer out, PoseStack.Pose pose, Vec3 cam, Vec3 at, int light, int color, float u, float v) {
        float x0 = (float) (at.x - cam.x) - KNOB, y0 = (float) (at.y - cam.y) - KNOB, z0 = (float) (at.z - cam.z) - KNOB;
        float x1 = x0 + 2 * KNOB, y1 = y0 + 2 * KNOB, z1 = z0 + 2 * KNOB;
        int top = COLORS[color], side = DARK[color];
        quad(out, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, top, u, v, light);
        quad(out, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, side, u, v, light);
        quad(out, pose, x0, y1, z0, x1, y1, z0, x1, y0, z0, x0, y0, z0, side, u, v, light);
        quad(out, pose, x1, y1, z1, x0, y1, z1, x0, y0, z1, x1, y0, z1, side, u, v, light);
        quad(out, pose, x0, y1, z1, x0, y1, z0, x0, y0, z0, x0, y0, z1, side, u, v, light);
        quad(out, pose, x1, y1, z0, x1, y1, z1, x1, y0, z1, x1, y0, z0, side, u, v, light);
    }

    private static void quad(VertexConsumer out, PoseStack.Pose pose, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
                             float dx, float dy, float dz, int color, float u, float v, int light) {
        point(out, pose, ax, ay, az, color, u, v, light);
        point(out, pose, bx, by, bz, color, u, v, light);
        point(out, pose, cx, cy, cz, color, u, v, light);
        point(out, pose, dx, dy, dz, color, u, v, light);
    }

    /** The normal points up, where the entity shader leaves colours as they are. */
    private static void point(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int color, float u, float v, int light) {
        out.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
    }

    private CableView() {}
}
