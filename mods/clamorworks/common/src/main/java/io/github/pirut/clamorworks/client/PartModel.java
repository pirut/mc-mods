package io.github.pirut.clamorworks.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.Clamorworks;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import org.joml.Matrix4f;

/**
 * An animated model made of bones and quads, read from {@code assets/clamorworks/cw_models/<id>.json} (docs/SPEC.md,
 * section 3). Coordinates handed to the PoseStack are blocks: the controller block is 0..1, the front is north.
 *
 * <p>Instances are shared and can be kept in a field: after a resource reload they read their file again by themselves.
 * Render thread only.
 */
public final class PartModel {
    private static final Map<String, PartModel> ALL = new HashMap<>();
    private static final int ROT = 0, POS = 1, SCALE = 2;
    private static final float TO_RAD = Mth.PI / 180f;

    /** How to draw it. The defaults draw the moving bones only, in full colour. Reuse one instance where you can. */
    public static class Options {
        /** Skarn grade 0..3: textures ending in _g0 are swapped for that grade's. */
        public int grade = 0;
        /** Leave out the bones the chunk already draws as a block model. */
        public boolean skipBaked = true;
        /** Degrees {x, y, z} added to a bone's rotation: turrets, wheels. */
        public Map<String, float[]> extraRot;
        /** Scale {x, y, z} multiplied onto a bone, about its pivot: fluid windows. */
        public Map<String, float[]> extraScale;
        /** A colour (0xRRGGBB) for a bone's quads, on top of {@link #tint}. */
        public Map<String, Integer> boneTint;
        /** Bones not drawn (their children still are). */
        public Set<String> hidden;
        /** What hangs on a hidden bone is hidden with it. */
        public boolean hideBelow;
        /** Below 1 the model is drawn see-through. */
        public float alpha = 1;
        /** 0xRRGGBB, or -1 for none. */
        public int tint = -1;
        /** Ignore the light and the shading: ghosts, previews. */
        public boolean fullBright;
        /** How bright the glowing quads are: 0 = switched off, 1 = lit. Light means working. */
        public float glow = 1;
        /** A second animation to ease into, at {@code mixTime} seconds: 0 is all the first one, 1 is all this one. */
        public String mixAnim;
        public float mixTime;
        public float mix;
        /** The second animation comes on top of the first instead: for two that move different bones, as wheels and a gun. */
        public boolean mixOnTop;
    }

    private static final Options DEFAULTS = new Options();

    private final String id;
    /** The atlas's "missing" sprite when this was read; the atlas makes a new one on every resource reload. */
    private TextureAtlasSprite stamp;
    private Bone[] bones = new Bone[0];
    private Map<String, Integer> boneIndex = Map.of();
    private Map<String, Anim> anims = Map.of();
    private float sizeX = 1, sizeY = 1, sizeZ = 1;

    // Scratch for one draw: animated rot, pos and scale of every bone, and the finished matrices
    private float[] rot, pos, scale, mixRot, mixPos, mixScale;
    private Matrix4f[] mats;

    private static final class Bone {
        String name;
        int parent = -1;
        float px, py, pz, rx, ry, rz;
        boolean baked;
        int quads;
        /** Per quad: 4 corners x 3, in blocks. */
        float[] xyz;
        float[] normal;
        boolean[] glow;
        /** Per grade, per quad: 4 corners x 2, in the atlas. Grades share one array if no texture changes. */
        final float[][] uv = new float[4][];
    }

    private record Channel(int bone, int prop, boolean smooth, float[] time, float[] xyz) {}

    private record Anim(float length, boolean loop, Channel[] channels) {}

    private PartModel(String id) {
        this.id = id;
    }

    /** The model with this id, read on first use. Never null: a missing file gives an empty model and one line in the log. */
    public static PartModel get(String id) {
        PartModel m = ALL.get(id);
        if (m == null) ALL.put(id, m = new PartModel(id));
        return m;
    }

    public boolean hasBone(String name) {
        fresh();
        return boneIndex.containsKey(name);
    }

    public boolean hasAnim(String name) {
        fresh();
        return anims.containsKey(name);
    }

    /** An animation's length in seconds; 0 if there is none by that name. */
    public float length(String anim) {
        fresh();
        Anim a = anims.get(anim);
        return a == null ? 0 : a.length;
    }

    /** True if nothing moves, so there is nothing to draw on top of the block model. */
    public boolean allBaked() {
        fresh();
        for (Bone b : bones) if (!b.baked && b.quads > 0) return false;
        return true;
    }

    /** Blocks across, up and deep. */
    public float sizeX() {
        fresh();
        return sizeX;
    }

    public float sizeY() {
        fresh();
        return sizeY;
    }

    public float sizeZ() {
        fresh();
        return sizeZ;
    }

    /**
     * Draws the model at the PoseStack's origin.
     *
     * @param anim the animation to pose it with, or null for the rest pose
     * @param time seconds into it; loops wrap, one-shots stop at the end
     * @param o    null for the defaults
     */
    public void render(PoseStack ps, MultiBufferSource buf, int light, int overlay, String anim, float time, Options o) {
        fresh();
        if (bones.length == 0) return;
        if (o == null) o = DEFAULTS;
        pose(ps.last().pose(), anim, time, o);
        float alpha = Mth.clamp(o.alpha, 0, 1);
        if (alpha <= 0.01f) return;
        VertexConsumer out = buf.getBuffer(alpha < 1 ? RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS)
                : RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        int grade = Mth.clamp(o.grade, 0, 3);
        for (int i = 0; i < bones.length; i++) {
            Bone b = bones[i];
            if (b.quads == 0 || b.baked && o.skipBaked || o.hidden != null && hidden(b, o)) continue;
            int tint = o.tint;
            if (o.boneTint != null) {
                Integer t = o.boneTint.get(b.name);
                if (t != null) tint = multiply(tint, t);
            }
            draw(out, b, mats[i], grade, light, overlay, (int) (alpha * 255) << 24, tint, o.fullBright ? 1 : Mth.clamp(o.glow, 0, 1), o.fullBright);
        }
    }

    private boolean hidden(Bone b, Options o) {
        for (; !o.hidden.contains(b.name); b = bones[b.parent]) if (!o.hideBelow || b.parent < 0) return false;
        return true;
    }

    /** Moves the PoseStack to a bone of a model: see {@link #bone(String, float, String, PoseStack, Options)}. */
    public static boolean bone(String model, String anim, float time, String bone, PoseStack ps) {
        return get(model).bone(anim, time, bone, ps, null);
    }

    /**
     * Moves the PoseStack to an animated bone: its origin goes to the bone's pivot and its axes turn with the bone, so
     * something drawn there hangs on it. Returns false, and leaves the PoseStack alone, if there is no such bone.
     */
    public boolean bone(String anim, float time, String bone, PoseStack ps, Options o) {
        fresh();
        Integer i = boneIndex.get(bone);
        if (i == null) return false;
        IDENTITY.identity();
        pose(IDENTITY, anim, time, o == null ? DEFAULTS : o);
        Bone b = bones[i];
        ps.mulPose(mats[i].translate(b.px, b.py, b.pz));
        return true;
    }

    private static final Matrix4f IDENTITY = new Matrix4f();

    // ------------------------------------------------------------------ posing

    private void pose(Matrix4f root, String anim, float time, Options o) {
        int n = bones.length;
        sampleAll(anim, time, rot, pos, scale);
        float mix = o.mixAnim == null ? 0 : Mth.clamp(o.mix, 0, 1);
        if (mix > 0) {
            sampleAll(o.mixAnim, o.mixTime, mixRot, mixPos, mixScale);
            for (int i = 0; i < n * 3; i++) {
                if (o.mixOnTop) {
                    rot[i] += mixRot[i] * mix;
                    pos[i] += mixPos[i] * mix;
                    scale[i] *= 1 + (mixScale[i] - 1) * mix;
                    continue;
                }
                rot[i] += (mixRot[i] - rot[i]) * mix;
                pos[i] += (mixPos[i] - pos[i]) * mix;
                scale[i] += (mixScale[i] - scale[i]) * mix;
            }
        }
        for (int i = 0; i < n; i++) {
            Bone b = bones[i];
            int k = i * 3;
            float rx = b.rx + rot[k], ry = b.ry + rot[k + 1], rz = b.rz + rot[k + 2];
            float sx = scale[k], sy = scale[k + 1], sz = scale[k + 2];
            if (o.extraRot != null) {
                float[] e = o.extraRot.get(b.name);
                if (e != null) {
                    rx += e[0];
                    ry += e[1];
                    rz += e[2];
                }
            }
            if (o.extraScale != null) {
                float[] e = o.extraScale.get(b.name);
                if (e != null) {
                    sx *= e[0];
                    sy *= e[1];
                    sz *= e[2];
                }
            }
            // Parents come before their children (see read())
            Matrix4f m = mats[i].set(b.parent < 0 ? root : mats[b.parent]);
            m.translate(b.px + pos[k] / 16f, b.py + pos[k + 1] / 16f, b.pz + pos[k + 2] / 16f);
            if (rx != 0 || ry != 0 || rz != 0) m.rotateZYX(rz * TO_RAD, ry * TO_RAD, rx * TO_RAD);
            if (sx != 1 || sy != 1 || sz != 1) m.scale(sx, sy, sz);
            m.translate(-b.px, -b.py, -b.pz);
        }
    }

    /** One animation's values for every bone; bones it leaves alone get the rest pose. */
    private void sampleAll(String anim, float time, float[] rot, float[] pos, float[] scale) {
        Arrays.fill(rot, 0);
        Arrays.fill(pos, 0);
        Arrays.fill(scale, 1);
        Anim a = anim == null ? null : anims.get(anim);
        if (a == null) return;
        float t = a.length <= 0 ? 0 : a.loop ? time - a.length * Mth.floor(time / a.length) : Mth.clamp(time, 0, a.length);
        for (Channel c : a.channels) sample(c, t, c.prop == ROT ? rot : c.prop == POS ? pos : scale, c.bone * 3);
    }

    private static void sample(Channel c, float t, float[] out, int at) {
        float[] time = c.time, v = c.xyz;
        int last = time.length - 1;
        if (last < 0) return;
        int i = 0;
        while (i < last && time[i + 1] <= t) i++;
        if (i == last || t <= time[i]) {
            out[at] = v[i * 3];
            out[at + 1] = v[i * 3 + 1];
            out[at + 2] = v[i * 3 + 2];
            return;
        }
        float f = (t - time[i]) / (time[i + 1] - time[i]);
        if (c.smooth) f = f * f * (3 - 2 * f);
        for (int k = 0; k < 3; k++) out[at + k] = v[i * 3 + k] + (v[i * 3 + 3 + k] - v[i * 3 + k]) * f;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Shades each quad the way the chunk shades blocks (by which way it faces in the world), so moving parts match the
     * baked ones. The normal sent to the entity shader points straight up, where its own lighting leaves colours alone.
     */
    private static void draw(VertexConsumer out, Bone b, Matrix4f m, int grade, int light, int overlay, int alpha, int tint, float glow, boolean bright) {
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(),
                m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float tr = tint == -1 ? 1 : (tint >> 16 & 255) / 255f, tg = tint == -1 ? 1 : (tint >> 8 & 255) / 255f, tb = tint == -1 ? 1 : (tint & 255) / 255f;
        float[] p = b.xyz, n = b.normal, uv = b.uv[grade];
        // A lamp that is off is a dull pane; on the way it lights up its own pixels only
        int lit = glow >= 1 ? LightTexture.FULL_BRIGHT
                : LightTexture.pack(Math.max(LightTexture.block(light), (int) (glow * 15)), LightTexture.sky(light));
        for (int q = 0; q < b.quads; q++) {
            float shade = 1;
            int l = light;
            if (bright) {
                l = LightTexture.FULL_BRIGHT;
            } else if (b.glow[q]) {
                l = lit;
                shade = 0.2f + 0.8f * glow;
            } else {
                float nx = n[q * 3], ny = n[q * 3 + 1], nz = n[q * 3 + 2];
                float wx = m00 * nx + m10 * ny + m20 * nz, wy = m01 * nx + m11 * ny + m21 * nz, wz = m02 * nx + m12 * ny + m22 * nz;
                float len = wx * wx + wy * wy + wz * wz;
                if (len > 1e-8f) shade = (wx * wx * 0.6f + wy * wy * (wy > 0 ? 1f : 0.5f) + wz * wz * 0.8f) / len;
            }
            int color = alpha | (int) (255 * shade * tr) << 16 | (int) (255 * shade * tg) << 8 | (int) (255 * shade * tb);
            for (int v = q * 4; v < q * 4 + 4; v++) {
                float x = p[v * 3], y = p[v * 3 + 1], z = p[v * 3 + 2];
                out.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                        color, uv[v * 2], uv[v * 2 + 1], overlay, l, 0f, 1f, 0f);
            }
        }
    }

    private static int multiply(int a, int b) {
        if (a == -1) return b;
        if (b == -1) return a;
        return (a >> 16 & 255) * (b >> 16 & 255) / 255 << 16 | (a >> 8 & 255) * (b >> 8 & 255) / 255 << 8 | (a & 255) * (b & 255) / 255;
    }

    // ------------------------------------------------------------------ reading

    /** Reads the file if this is the first use, or if resources were reloaded since (the atlas's sprites are new then). */
    private void fresh() {
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS);
        TextureAtlasSprite now = atlas.getSprite(MissingTextureAtlasSprite.getLocation());
        if (now == stamp) return;
        stamp = now;
        bones = new Bone[0];
        boneIndex = Map.of();
        anims = Map.of();
        Optional<Resource> file = Minecraft.getInstance().getResourceManager().getResource(Clamorworks.id("cw_models/" + id + ".json"));
        if (file.isEmpty()) {
            Clamorworks.LOG.warn("No model file for {}", id);
        } else {
            try (Reader in = file.get().openAsReader()) {
                read(GsonHelper.parse(in), atlas);
            } catch (Exception e) {
                Clamorworks.LOG.error("The model file for {} is broken", id, e);
                bones = new Bone[0];
                boneIndex = Map.of();
                anims = Map.of();
            }
        }
        rot = new float[bones.length * 3];
        pos = new float[bones.length * 3];
        scale = new float[bones.length * 3];
        mixRot = new float[bones.length * 3];
        mixPos = new float[bones.length * 3];
        mixScale = new float[bones.length * 3];
        mats = new Matrix4f[bones.length];
        for (int i = 0; i < mats.length; i++) mats[i] = new Matrix4f();
    }

    private void read(JsonObject json, TextureAtlas atlas) {
        float[] size = floats(json.getAsJsonArray("size"));
        sizeX = size[0];
        sizeY = size[1];
        sizeZ = size[2];
        // Parents first, whatever order the file has them in
        Map<String, JsonObject> byName = new HashMap<>();
        List<JsonObject> left = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("bones")) {
            JsonObject b = e.getAsJsonObject();
            byName.put(b.get("name").getAsString(), b);
            left.add(b);
        }
        Map<String, Integer> index = new HashMap<>();
        List<Bone> out = new ArrayList<>();
        while (!left.isEmpty()) {
            int before = left.size();
            for (int i = 0; i < left.size(); i++) {
                JsonObject b = left.get(i);
                String parent = b.has("parent") && !b.get("parent").isJsonNull() ? b.get("parent").getAsString() : null;
                if (parent != null && byName.containsKey(parent) && !index.containsKey(parent)) continue;
                Bone bone = bone(b, atlas);
                bone.parent = parent == null ? -1 : index.getOrDefault(parent, -1);
                index.put(bone.name, out.size());
                out.add(bone);
                left.remove(i--);
            }
            if (left.size() == before) throw new IllegalStateException("bones are each other's parents");
        }
        Map<String, Anim> found = new HashMap<>();
        if (json.has("anims")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("anims").entrySet()) {
                JsonObject a = e.getValue().getAsJsonObject();
                List<Channel> channels = new ArrayList<>();
                for (JsonElement ce : a.getAsJsonArray("channels")) {
                    JsonObject c = ce.getAsJsonObject();
                    Integer bone = index.get(c.get("bone").getAsString());
                    JsonArray keys = c.getAsJsonArray("keys");
                    if (bone == null || keys.isEmpty()) continue;
                    float[] time = new float[keys.size()], xyz = new float[keys.size() * 3];
                    for (int i = 0; i < time.length; i++) {
                        float[] k = floats(keys.get(i).getAsJsonArray());
                        time[i] = k[0];
                        System.arraycopy(k, 1, xyz, i * 3, 3);
                    }
                    int prop = switch (c.get("prop").getAsString()) {
                        case "pos" -> POS;
                        case "scale" -> SCALE;
                        default -> ROT;
                    };
                    channels.add(new Channel(bone, prop, c.has("ease") && "smooth".equals(c.get("ease").getAsString()), time, xyz));
                }
                found.put(e.getKey(), new Anim(a.get("length").getAsFloat(), !a.has("loop") || a.get("loop").getAsBoolean(), channels.toArray(new Channel[0])));
            }
        }
        bones = out.toArray(new Bone[0]);
        boneIndex = index;
        anims = found;
    }

    private static Bone bone(JsonObject json, TextureAtlas atlas) {
        Bone b = new Bone();
        b.name = json.get("name").getAsString();
        b.baked = json.has("baked") && json.get("baked").getAsBoolean();
        float[] pivot = floats(json.getAsJsonArray("pivot")), rot = json.has("rot") ? floats(json.getAsJsonArray("rot")) : new float[3];
        b.px = pivot[0] / 16f;
        b.py = pivot[1] / 16f;
        b.pz = pivot[2] / 16f;
        b.rx = rot[0];
        b.ry = rot[1];
        b.rz = rot[2];
        JsonArray quads = json.getAsJsonArray("quads");
        b.quads = quads.size();
        b.xyz = new float[b.quads * 12];
        b.normal = new float[b.quads * 3];
        b.glow = new boolean[b.quads];
        String[] tex = new String[b.quads];
        float[] raw = new float[b.quads * 8];
        boolean graded = false;
        for (int q = 0; q < b.quads; q++) {
            JsonObject o = quads.get(q).getAsJsonObject();
            tex[q] = o.get("t").getAsString();
            graded |= tex[q].endsWith("_g0");
            b.glow[q] = o.has("g") && o.get("g").getAsInt() == 1;
            System.arraycopy(floats(o.getAsJsonArray("n")), 0, b.normal, q * 3, 3);
            float[] v = floats(o.getAsJsonArray("v"));
            for (int c = 0; c < 4; c++) {
                for (int k = 0; k < 3; k++) b.xyz[q * 12 + c * 3 + k] = v[c * 5 + k] / 16f;
                raw[q * 8 + c * 2] = v[c * 5 + 3];
                raw[q * 8 + c * 2 + 1] = v[c * 5 + 4];
            }
        }
        for (int g = 0; g < 4; g++) {
            if (g > 0 && !graded) {
                b.uv[g] = b.uv[0];
                continue;
            }
            float[] uv = new float[raw.length];
            for (int q = 0; q < b.quads; q++) {
                String t = tex[q].endsWith("_g0") ? tex[q].substring(0, tex[q].length() - 1) + g : tex[q];
                TextureAtlasSprite s = atlas.getSprite(Clamorworks.id("block/" + t));
                atlasUv(s, raw, uv, q * 8);
            }
            b.uv[g] = uv;
        }
        return b;
    }

    /** Texture units 0..16 to atlas coordinates, pulled in a hair like vanilla's baked faces so neighbours don't bleed in. */
    private static void atlasUv(TextureAtlasSprite s, float[] raw, float[] uv, int at) {
        float mu = 0, mv = 0;
        for (int c = 0; c < 4; c++) {
            uv[at + c * 2] = s.getU0() + (s.getU1() - s.getU0()) * raw[at + c * 2] / 16f;
            uv[at + c * 2 + 1] = s.getV0() + (s.getV1() - s.getV0()) * raw[at + c * 2 + 1] / 16f;
            mu += uv[at + c * 2] / 4;
            mv += uv[at + c * 2 + 1] / 4;
        }
        float f = s.uvShrinkRatio();
        for (int c = 0; c < 4; c++) {
            uv[at + c * 2] = Mth.lerp(f, uv[at + c * 2], mu);
            uv[at + c * 2 + 1] = Mth.lerp(f, uv[at + c * 2 + 1], mv);
        }
    }

    private static float[] floats(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsFloat();
        return out;
    }
}
