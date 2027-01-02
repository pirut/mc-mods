package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.client.PartModel;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.inventory.InventoryMenu;
import org.joml.Matrix4f;

/**
 * A Skarn's model with its bones already worked out, once for each twentieth of a second of each animation. Drawing one is then only
 * turning corners and writing them down, so a crowd costs what its corners cost. Farther off there is a model of its own, of a few faces
 * and two poses (docs/art/skarn.md).
 *
 * <p>Frames are made from {@link PartModel} the first time they are needed. Render thread only.
 */
final class SkarnMesh {
    /** Frames a second. */
    private static final int RATE = 20;
    /** Share of the model's whole surface that is left when only its large faces are drawn. */
    private static final double LARGE_SHARE = 0.86;
    /** Faces this far turned away (blocks behind their own plane) are left out. A little slack for a swaying view. */
    private static final float TURNED = 0.1f;

    /** Blocks squared: a far model's faces below this belong to the step it is not making, which is shrunk to nothing. */
    private static final double SHRUNK = 1e-3;

    /** By model; those without their cracks have a {@code -} behind its name. */
    private static final Map<String, SkarnMesh> ALL = new HashMap<>();
    private static TextureAtlasSprite stamp;

    /** One pose: 4 corners of 3 numbers, and a normal, for each face. Faces with no normal are not drawn. */
    private record Frame(float[] xyz, float[] normal) {}

    private final PartModel model;
    private final boolean far, whole;
    private final Map<String, Frame[]> frames = new HashMap<>();
    /** Per grade, 4 corners of 2 for each face: the same in every pose. */
    private final float[][] uv = new float[4][];
    private boolean[] glow = new boolean[0];
    private int[] all = new int[0], large = new int[0];

    private SkarnMesh(String id, boolean far, boolean whole) {
        model = PartModel.get(id);
        this.far = far;
        this.whole = whole;
    }

    /** @param whole the bones called {@link #CRACKS}, if it has any, are left out */
    static SkarnMesh of(String model, boolean whole) {
        return ALL.computeIfAbsent(whole ? model + "-" : model, k -> new SkarnMesh(model, false, whole));
    }

    /** The one for {@link #drawFar}. */
    static SkarnMesh far(String model) {
        return ALL.computeIfAbsent(model + "_far", k -> new SkarnMesh(k, true, true));
    }

    /** What only shows on one that is badly hurt. */
    static final Set<String> CRACKS = Set.of("cracks");

    /** Once a client tick: after a resource reload, everything is made anew. */
    static void check() {
        TextureAtlasSprite now = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(MissingTextureAtlasSprite.getLocation());
        if (now == stamp) return;
        stamp = now;
        ALL.clear();
    }

    float length(String anim) {
        return model.length(anim);
    }

    /**
     * @param time  seconds into the animation; {@code loops}: it starts over at the end
     * @param every draws only each so many frames, for those far away
     * @param some  only the large faces
     */
    void draw(PoseStack ps, VertexConsumer out, String anim, float time, boolean loops, int every, boolean some, int grade, int light, int overlay) {
        Frame[] row = frames.computeIfAbsent(anim, a -> new Frame[Math.max(1, Math.round(model.length(a) * RATE))]);
        int i = Math.max(0, (int) (time * RATE));
        i = loops ? i % row.length : Math.min(i, row.length - 1);
        i -= i % every;
        ready(row, i, anim, i / (float) RATE, grade);
        write(ps.last().pose(), out, row[i], uv[grade], some ? large : all, light, overlay);
    }

    /** The far model: one foot, then the other. {@code walk}: seconds into the walk, or below 0 if it stands. */
    void drawFar(PoseStack ps, VertexConsumer out, float walk, int grade, int light, int overlay) {
        String anim = walk < 0 ? "idle" : "walk";
        Frame[] row = frames.computeIfAbsent(anim, a -> new Frame[2]);
        float half = model.length(anim) / 2;
        int i = walk < 0 || half <= 0 ? 0 : (int) (walk / half) % 2;
        ready(row, i, anim, i * half, grade);
        write(ps.last().pose(), out, row[i], uv[grade], all, light, overlay);
    }

    private void ready(Frame[] row, int i, String anim, float time, int grade) {
        if (uv[grade] != null && row[i] != null) return;
        Frame f = make(anim, time, grade);
        if (row[i] == null) row[i] = f;
    }

    // ------------------------------------------------------------------ making

    /** Writes down what a model draws. */
    private static final class Pen implements VertexConsumer {
        float[] xyz = new float[4096], uv = new float[4096];
        boolean[] glow = new boolean[1024];
        int n;

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            if (n * 3 + 3 > xyz.length) xyz = Arrays.copyOf(xyz, xyz.length * 2);
            if (n * 2 + 2 > uv.length) uv = Arrays.copyOf(uv, uv.length * 2);
            if (n / 4 >= glow.length) glow = Arrays.copyOf(glow, glow.length * 2);
            xyz[n * 3] = x;
            xyz[n * 3 + 1] = y;
            xyz[n * 3 + 2] = z;
            uv[n * 2] = u;
            uv[n * 2 + 1] = v;
            glow[n / 4] = light == LightTexture.FULL_BRIGHT;
            n++;
        }

        // PartModel writes whole corners; these are never called

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    private Frame make(String anim, float time, int grade) {
        Pen pen = new Pen();
        PartModel.Options o = new PartModel.Options();
        o.grade = grade;
        if (whole) o.hidden = CRACKS;
        model.render(new PoseStack(), type -> pen, 0, OverlayTexture.NO_OVERLAY, anim, time, o);
        int faces = pen.n / 4;
        float[] xyz = Arrays.copyOf(pen.xyz, faces * 12), normal = new float[faces * 3];
        double[] area = new double[faces];
        double whole = 0;
        for (int f = 0; f < faces; f++) {
            int a = f * 12;
            // From the diagonals, which also serve when two corners fall together
            float ux = xyz[a + 6] - xyz[a], uy = xyz[a + 7] - xyz[a + 1], uz = xyz[a + 8] - xyz[a + 2];
            float vx = xyz[a + 9] - xyz[a + 3], vy = xyz[a + 10] - xyz[a + 4], vz = xyz[a + 11] - xyz[a + 5];
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx, len = Math.sqrt(nx * nx + ny * ny + nz * nz);
            area[f] = len / 2;
            whole += area[f];
            if (len < 1e-9 || far && area[f] < SHRUNK) continue;
            normal[f * 3] = (float) (nx / len);
            normal[f * 3 + 1] = (float) (ny / len);
            normal[f * 3 + 2] = (float) (nz / len);
        }
        uv[grade] = Arrays.copyOf(pen.uv, faces * 8);
        if (all.length != faces) {
            glow = Arrays.copyOf(pen.glow, faces);
            all = new int[faces];
            Integer[] order = new Integer[faces];
            for (int f = 0; f < faces; f++) {
                all[f] = f;
                order[f] = f;
            }
            // Eyes and seams are small, but they are what one sees at night
            Arrays.sort(order, (p, q) -> glow[p] != glow[q] ? (glow[p] ? -1 : 1) : Double.compare(area[q], area[p]));
            double left = whole * LARGE_SHARE;
            int n = 0;
            while (n < faces && left > 0) left -= area[order[n++]];
            large = new int[n];
            for (int k = 0; k < n; k++) large[k] = order[k];
            Arrays.sort(large);
        }
        return new Frame(xyz, normal);
    }

    // ------------------------------------------------------------------ drawing

    /** For a PoseStack that has the eye at its origin, as it is for entities. Shaded by which way a face looks in the world, like {@link PartModel} and the blocks around. */
    private void write(Matrix4f m, VertexConsumer out, Frame frame, float[] uv, int[] faces, int light, int overlay) {
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(),
                m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float[] p = frame.xyz, n = frame.normal;
        for (int f : faces) {
            if (f * 12 + 12 > p.length || f * 8 + 8 > uv.length) continue;
            float nx = n[f * 3], ny = n[f * 3 + 1], nz = n[f * 3 + 2];
            float wx = m00 * nx + m10 * ny + m20 * nz, wy = m01 * nx + m11 * ny + m21 * nz, wz = m02 * nx + m12 * ny + m22 * nz;
            if (nx == 0 && ny == 0 && nz == 0) continue;
            // The eye is at 0, 0, 0: about half the faces look away from it. The far model has holes one sees the other side through
            float ax = p[f * 12], ay = p[f * 12 + 1], az = p[f * 12 + 2];
            if (!far && (m00 * ax + m10 * ay + m20 * az + m30) * wx + (m01 * ax + m11 * ay + m21 * az + m31) * wy + (m02 * ax + m12 * ay + m22 * az + m32) * wz > TURNED) continue;
            int l = light, c = 255;
            if (glow[f]) {
                l = LightTexture.FULL_BRIGHT;
            } else {
                c = (int) (255 * Math.min(1, wx * wx * 0.6f + wy * wy * (wy > 0 ? 1f : 0.5f) + wz * wz * 0.8f));
            }
            int color = 0xff000000 | c << 16 | c << 8 | c;
            for (int v = f * 4; v < f * 4 + 4; v++) {
                float x = p[v * 3], y = p[v * 3 + 1], z = p[v * 3 + 2];
                out.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                        color, uv[v * 2], uv[v * 2 + 1], overlay, l, 0f, 1f, 0f);
            }
        }
    }
}
