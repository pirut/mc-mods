package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Items as they ride on belts (flat pictures on their back, blocks as small cubes) and hang from arms (upright). Close by it is
 * the item's real model; further off one quad or a plain cube with the model's particle texture, which looks the same from there.
 */
public final class ItemDraw {
    /** Edge of a flat item and of a block, in blocks. Items on a belt are a quarter of a block apart. */
    static final float FLAT = 6 / 16f, CUBE = 0.225f;
    /** The same in an arm's hand, whose fingers close on a block this wide. */
    private static final float HELD_FLAT = 8 / 16f, HELD_CUBE = 6 / 16f;
    /** Directions for {@link #simple}, laid out like a belt track's: a block facing north, and a picture standing up, from either side. */
    private static final float[] NORTH = {0, 0, 0, 0, 0, -1, 1, 0}, FACE = {0, 0, 0, 0, 1, 0, 1, 0}, BACK = {0, 0, 0, 0, 1, 0, -1, 0};
    /** Real models are drawn up to this far away, or less if that would be too many. */
    private static final float NEAR = 14, NEAR_MIN = 4;
    private static final int TOO_MANY = 700;
    private static final float[] SIDE_SHADE = new float[101];

    static {
        // Like the chunk's: 0.6 facing east and west, 0.8 facing north and south
        for (int i = 0; i <= 100; i++) SIDE_SHADE[i] = 0.8f - 0.2f * (i / 100f) * (i / 100f);
    }

    /** What is worth remembering about an item. */
    static final class Look {
        final BakedModel model;
        final boolean flat;
        final float u0, u1, v0, v1;

        private Look(Item item) {
            model = renderer().getModel(new ItemStack(item), null, null, 0);
            flat = !model.isGui3d();
            TextureAtlasSprite s = model.getParticleIcon();
            // A hair inside the sprite, or its neighbours in the atlas show at the edges
            float du = (s.getU1() - s.getU0()) * 0.01f, dv = (s.getV1() - s.getV0()) * 0.01f;
            u0 = s.getU0() + du;
            u1 = s.getU1() - du;
            v0 = s.getV0() + dv;
            v1 = s.getV1() - dv;
        }
    }

    private static final Reference2ObjectOpenHashMap<Item, Look> LOOKS = new Reference2ObjectOpenHashMap<>();
    private static Item lastItem;
    private static Look lastLook;
    private static BakedModel stamp;
    private static int reloads;
    private static float near = NEAR;
    private static int drawn;

    private static ItemRenderer renderer() {
        return Minecraft.getInstance().getItemRenderer();
    }

    static Look look(ItemStack stack) {
        Item item = stack.getItem();
        if (item == lastItem) return lastLook;
        Look l = LOOKS.get(item);
        if (l == null) LOOKS.put(item, l = new Look(item));
        lastItem = item;
        lastLook = l;
        return l;
    }

    /** Counts resource reloads. Forgets the models one replaced. Call it before drawing. */
    static int reloads() {
        BakedModel now = Minecraft.getInstance().getModelManager().getMissingModel();
        if (now != stamp) {
            stamp = now;
            reloads++;
            LOOKS.clear();
            lastItem = null;
            lastLook = null;
        }
        return reloads;
    }

    /** Once a tick: keeps the number of real models in hand. */
    public static void tick() {
        int perFrame = drawn * 20 / Math.max(20, Minecraft.getInstance().getFps());
        drawn = 0;
        if (perFrame > TOO_MANY) near = Math.max(NEAR_MIN, near * 0.9f);
        else if (perFrame < TOO_MANY / 2) near = Math.min(NEAR, near * 1.03f);
    }

    /** Whether an item this far away gets its real model. Flat ones lose nothing but their thickness sooner. */
    static boolean real(Look look, float distSqr) {
        float d = look.flat ? near * 0.6f : near;
        return distSqr < d * d;
    }

    /** Draws the real model lying on the PoseStack's origin, its top towards -z if it is flat. */
    static void lying(ItemStack stack, Look look, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        ps.pushPose();
        if (look.flat) {
            ps.translate(0, FLAT / 32 + 0.002f, 0);
            ps.mulPose(Axis.XP.rotationDegrees(-90));
        } else {
            ps.translate(0, CUBE / 2, 0);
        }
        model(stack, look, look.flat ? FLAT : CUBE, ps, buf, light, overlay);
        ps.popPose();
    }

    /** Draws an item upright with its middle on the PoseStack's origin: the real model close by, the cheap one further off. */
    static void held(ItemStack stack, Look look, Brush b, PoseStack ps, MultiBufferSource buf) {
        float size = look.flat ? HELD_FLAT : HELD_CUBE;
        if (real(look, b.distSqr(0, 0, 0))) {
            ps.pushPose();
            model(stack, look, size, ps, buf, b.light, b.overlay);
            ps.popPose();
        } else if (look.flat) {
            simple(b, look, 0, 0, 0, FACE, 0, size);
            simple(b, look, 0, 0, 0, BACK, 0, size);
        } else {
            simple(b, look, 0, -size / 2, 0, NORTH, 0, size);
        }
    }

    /** The real model, {@code size} blocks across, about the PoseStack's origin. */
    private static void model(ItemStack stack, Look look, float size, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        drawn++;
        BakedModel model = stack.getComponentsPatch().isEmpty() ? look.model : renderer().getModel(stack, Minecraft.getInstance().level, null, 0);
        ps.scale(size, size, size);
        renderer().render(stack, ItemDisplayContext.NONE, false, ps, buf, light, overlay, model);
    }

    /**
     * The cheap one, standing at x, y, z.
     *
     * @param p    a {@link BeltTracks} table or anything laid out like it
     * @param at   where in it the directions are
     * @param size its edge, in blocks
     */
    static void simple(Brush b, Look l, float x, float y, float z, float[] p, int at, float size) {
        float fx = p[at + 3], fy = p[at + 4], fz = p[at + 5], rx = p[at + 6], rz = p[at + 7];
        // Up = right x forward
        float ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
        float h = size / 2, top = l.flat ? size / 32 : size;
        float fX = fx * h, fY = fy * h, fZ = fz * h, rX = rx * h, rZ = rz * h;
        float tx = x + ux * top, ty = y + uy * top, tz = z + uz * top;
        b.point(tx - fX - rX, ty - fY, tz - fZ - rZ, -1, l.u0, l.v1);
        b.point(tx - fX + rX, ty - fY, tz - fZ + rZ, -1, l.u1, l.v1);
        b.point(tx + fX + rX, ty + fY, tz + fZ + rZ, -1, l.u1, l.v0);
        b.point(tx + fX - rX, ty + fY, tz + fZ - rZ, -1, l.u0, l.v0);
        if (l.flat) return;
        // Of each two opposite sides only one can face the camera
        float cx = b.camX - x, cy = b.camY - y, cz = b.camZ - z;
        float ahead = cx * fx + cy * fy + cz * fz, aside = cx * rx + cz * rz;
        if (ahead > h) side(b, l, x + fX, y + fY, z + fZ, -rX, 0, -rZ, ux * top, uy * top, uz * top, fx);
        else if (ahead < -h) side(b, l, x - fX, y - fY, z - fZ, rX, 0, rZ, ux * top, uy * top, uz * top, fx);
        if (aside > h) side(b, l, x + rX, y, z + rZ, fX, fY, fZ, ux * top, uy * top, uz * top, rx);
        else if (aside < -h) side(b, l, x - rX, y, z - rZ, -fX, -fY, -fZ, ux * top, uy * top, uz * top, rx);
    }

    /** One side: the middle of its lower edge, half that edge to the right as seen from outside, and its height. */
    private static void side(Brush b, Look l, float x, float y, float z, float ex, float ey, float ez, float ux, float uy, float uz, float east) {
        int color = Brush.grey(SIDE_SHADE[(int) (Math.min(1, Math.abs(east)) * 100)]);
        b.point(x - ex, y - ey, z - ez, color, l.u0, l.v1);
        b.point(x + ex, y + ey, z + ez, color, l.u1, l.v1);
        b.point(x + ex + ux, y + ey + uy, z + ez + uz, color, l.u1, l.v0);
        b.point(x - ex + ux, y - ey + uy, z - ez + uz, color, l.u0, l.v0);
    }

    private ItemDraw() {}
}
