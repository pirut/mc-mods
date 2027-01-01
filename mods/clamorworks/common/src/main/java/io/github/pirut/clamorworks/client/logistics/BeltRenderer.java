package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltTier;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.logistics.FlowBlock;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * The moving part of a belt: its surface, and what rides on it. The frame is an ordinary block model, which also has an
 * animated surface a hair lower that shows once this one is too far away to be drawn.
 */
public final class BeltRenderer implements BlockEntityRenderer<BeltBlockEntity> {
    private static final float SURFACE_RANGE = 48 * 48, ITEM_RANGE = 64 * 64;
    /** Flat items are wider than the gap between them: each lies a hair higher than the one behind it, so they don't flicker. */
    private static final float STACKING = 0.016f / BeltGraph.UNIT;

    private final Brush brush = new Brush();
    private final PartModel[] dividers = new PartModel[BeltTier.values().length];
    /** Per tier: atlas u0, u1, v0, v1 of the surface. */
    private final float[][] sheet = new float[BeltTier.values().length][];
    private int reloads = -1;
    private final PartModel.Options options = new PartModel.Options();
    private final boolean[] exits = new boolean[3];

    public BeltRenderer(BlockEntityRendererProvider.Context context) {
        for (BeltTier t : BeltTier.values()) dividers[t.ordinal()] = PartModel.get(t.id + "_divider");
    }

    @Override
    public void render(BeltBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        BeltGraph.Cell<ItemStack> cell = be.cell();
        if (cell == null || !(be.getBlockState().getBlock() instanceof FlowBlock block)) return;
        if (reloads != ItemDraw.reloads()) {
            reloads = ItemDraw.reloads();
            Arrays.fill(sheet, null);
        }
        BeltWorld world = be.world();
        Brush b = brush.begin(ps, buf, light, overlay);
        float away = b.distSqr(0.5f, 0.5f, 0.5f);
        int kind = BeltTracks.kind(cell), dir = cell.spec.dir(), tier = block.tier.ordinal();
        boolean divider = cell.spec.kind() == BeltGraph.Kind.DIVIDER;
        if (away < SURFACE_RANGE) {
            double moved = cell.stopped() ? 0 : world.clock(partialTick) * cell.spec.speed() / BeltGraph.UNIT;
            int s = divider ? BeltTracks.CROSSING : kind;
            surface(b, BeltTracks.surface(s, dir), BeltTracks.margin(s), sheet(tier), (float) (moved - Math.floor(moved)));
        }
        int n0 = cell.count(0), n1 = cell.count(1);
        if (n0 + n1 > 0 && away < ITEM_RANGE) {
            float partial = world.partial(partialTick);
            if (divider) lookForExits(be, cell);
            boolean real = false;
            for (int lane = 0; lane < 2; lane++) real |= items(b, cell, kind, lane, lane == 0 ? n0 : n1, partial, null, null);
            if (real) for (int lane = 0; lane < 2; lane++) items(b, cell, kind, lane, lane == 0 ? n0 : n1, partial, ps, buf);
        }
        if (divider) {
            boolean moving = n0 > 0 && cell.moving(0) || n1 > 0 && cell.moving(1);
            float time = be.workTime(world.clock(partialTick), moving) / 20 * (block.tier.speed / 32f);
            ps.pushPose();
            turn(ps, dir);
            options.glow = be.glow();
            dividers[tier].render(ps, buf, light, overlay, "work", time, options);
            ps.popPose();
        }
    }

    /** Turns a model that faces north to a graph direction. */
    static void turn(PoseStack ps, int dir) {
        if (dir == 0) return;
        ps.translate(0.5f, 0, 0.5f);
        ps.mulPose(Axis.YP.rotationDegrees(-90 * dir));
        ps.translate(-0.5f, 0, -0.5f);
    }

    // ------------------------------------------------------------------ surface

    private float[] sheet(int tier) {
        float[] s = sheet[tier];
        if (s != null) return s;
        TextureAtlasSprite t = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS)
                .getSprite(Clamorworks.id("block/" + BeltTier.values()[tier].id + "_surface"));
        return sheet[tier] = new float[] {t.getU0(), t.getU1(), t.getV0(), t.getV1()};
    }

    /** The texture is the 16x16 pattern twice each way, so a window one pattern long can slide over it without a seam. */
    private static void surface(Brush b, float[] rows, float margin, float[] uv, float offset) {
        float u0 = uv[0] + (uv[1] - uv[0]) * margin / 32, u1 = uv[0] + (uv[1] - uv[0]) * (16 - margin) / 32, dv = (uv[3] - uv[2]) / 2;
        for (int i = 0; i + BeltTracks.ROW < rows.length; i += BeltTracks.ROW) {
            int j = i + BeltTracks.ROW;
            float va = uv[2] + dv * (1 - rows[i + 6] + offset), vb = uv[2] + dv * (1 - rows[j + 6] + offset);
            b.point(rows[i], rows[i + 1], rows[i + 2], -1, u0, va);
            b.point(rows[i + 3], rows[i + 4], rows[i + 5], -1, u1, va);
            b.point(rows[j + 3], rows[j + 4], rows[j + 5], -1, u1, vb);
            b.point(rows[j], rows[j + 1], rows[j + 2], -1, u0, vb);
        }
    }

    // ------------------------------------------------------------------ items

    /**
     * One lane. Without a PoseStack draws the simple items and says whether any near ones were left out; with one draws those.
     */
    private boolean items(Brush b, BeltGraph.Cell<ItemStack> cell, int kind, int lane, int n, float partial, PoseStack ps, MultiBufferSource buf) {
        boolean left = false;
        int dir = cell.spec.dir(), from = BeltTracks.from(kind), to = BeltTracks.to(kind);
        boolean divider = cell.spec.kind() == BeltGraph.Kind.DIVIDER;
        // Nobody knows which side it came in from, so it is only seen once it has reached the middle
        if (cell.sideFed()) from = BeltGraph.UNIT / 2 - 32;
        float[] track = BeltTracks.track(kind, dir, lane);
        for (int i = 0; i < n; i++) {
            int prev = cell.prevPos(lane, i), pos = cell.pos(lane, i);
            float at = prev + (pos - prev) * partial;
            if (at < from || at > to) continue;
            ItemStack stack = cell.item(lane, i);
            ItemDraw.Look look = ItemDraw.look(stack);
            if (divider) track = BeltTracks.track(way(cell, lane, i, stack), dir, lane);
            float p = at + BeltTracks.LEAD;
            int k = (int) p, a = k * BeltTracks.POINT, c = a + BeltTracks.POINT;
            float f = p - k;
            float x = track[a] + (track[c] - track[a]) * f, y = track[a + 1] + (track[c + 1] - track[a + 1]) * f,
                    z = track[a + 2] + (track[c + 2] - track[a + 2]) * f;
            if (look.flat) y += STACKING * (at < 0 ? at + BeltGraph.UNIT : at >= BeltGraph.UNIT ? at - BeltGraph.UNIT : at);
            boolean real = ItemDraw.real(look, b.distSqr(x, y, z));
            if (ps == null) {
                if (real) left = true;
                else ItemDraw.simple(b, look, x, y, z, track, a, look.flat ? ItemDraw.FLAT : ItemDraw.CUBE);
            } else if (real) {
                ps.pushPose();
                ps.translate(x, y, z);
                ps.mulPose(Axis.YP.rotation((float) Math.atan2(-track[a + 7], track[a + 6])));
                if (track[a + 4] != 0) ps.mulPose(Axis.XP.rotation((float) Math.asin(track[a + 4])));
                ItemDraw.lying(stack, look, ps, buf, b.light, b.overlay);
                ps.popPose();
            }
        }
        return left;
    }

    /** Which ways lead on from a divider: front, left, right. */
    private void lookForExits(BeltBlockEntity be, BeltGraph.Cell<ItemStack> cell) {
        for (int k = 0; k < 3; k++) exits[k] = FlowBlock.leadsOn(be.getLevel(), be.getBlockPos(), cell.spec.dir() + (k == 0 ? 0 : k == 1 ? 3 : 1));
    }

    /**
     * The way an item in a divider will most likely go: its lane's turns from now on, as the graph deals them out. If a side turns
     * out to be full the item goes elsewhere after all and is seen to jump.
     */
    private int way(BeltGraph.Cell<ItemStack> cell, int lane, int i, ItemStack stack) {
        int only = cell.filter == null ? -1 : cell.filterOut();
        if (only >= 0 && (cell.filter.test(stack) || !exits[(only + 1) % 3] && !exits[(only + 2) % 3])) return turn(only);
        int first = cell.firstOut();
        if (first >= 0 && first != only && exits[first] && i == 0) return turn(first);
        int k = cell.phase() >> 1 + 2 * lane & 3;
        for (int seen = 0, tries = 0; tries < 12; tries++, k++) {
            int e = k % 3;
            if (e != only && exits[e] && seen++ == i) return turn(e);
        }
        return BeltTracks.STRAIGHT;
    }

    private static int turn(int exit) {
        return exit == 0 ? BeltTracks.STRAIGHT : exit == 1 ? BeltTracks.TURN_LEFT : BeltTracks.TURN_RIGHT;
    }

    // ------------------------------------------------------------------ range

    @Override
    public int getViewDistance() {
        return 64;
    }

    /** NeoForge asks for this before drawing; Fabric has no such method. */
    public AABB getRenderBoundingBox(BeltBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 0.25, p.getY(), p.getZ() - 0.25, p.getX() + 1.25, p.getY() + 1.75, p.getZ() + 1.25);
    }
}
