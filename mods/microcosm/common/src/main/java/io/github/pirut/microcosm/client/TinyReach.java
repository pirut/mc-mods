package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.net.TinyEditPayload;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a small player is looking at in the small world, and what their clicks do to it: the small block in reach is
 * outlined, a click breaks it, and using a block puts one against it. The game's own reach only knows the blocks of
 * the normal world, each a cliff 128 small blocks high.
 */
public final class TinyReach {
    private TinyReach() {}

    /** How far a small player reaches, in small blocks. */
    private static final double REACH = 5;

    /** How a click reaches the server: set by the loader. */
    public static Consumer<TinyEditPayload> sender = payload -> {};

    private static boolean has;
    /** The small block looked at, and the empty one in front of it. */
    private static int tx, ty, tz, px, py, pz;
    private static int wait;

    /** Whether a small block is in reach, so that clicks are for it and not for the normal world. */
    public static boolean aiming() { return has; }

    static void tick() {
        has = false;
        if (wait > 0) wait--;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.getScale() > InPlace.WALKS || mc.player.isSpectator()) return;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        if (terrain == null) return;
        try {
            look(mc, terrain);
        } catch (RuntimeException failure) {
            has = false;
        }
    }

    /** Walks the line of sight one small block at a time to the first one that is something. */
    private static void look(Minecraft mc, MicroTerrain terrain) {
        int scale = MicroSpace.SCALE;
        Vec3 eye = mc.player.getEyePosition(), way = mc.player.getLookAngle();
        double ox = eye.x * scale, oy = eye.y * scale, oz = eye.z * scale;
        int x = (int) Math.floor(ox), y = (int) Math.floor(oy), z = (int) Math.floor(oz);
        int sx = way.x > 0 ? 1 : -1, sy = way.y > 0 ? 1 : -1, sz = way.z > 0 ? 1 : -1;
        double never = Double.POSITIVE_INFINITY;
        double dx = way.x == 0 ? never : Math.abs(1 / way.x), dy = way.y == 0 ? never : Math.abs(1 / way.y), dz = way.z == 0 ? never : Math.abs(1 / way.z);
        double nx = way.x == 0 ? never : (way.x > 0 ? x + 1 - ox : ox - x) * dx, ny = way.y == 0 ? never : (way.y > 0 ? y + 1 - oy : oy - y) * dy,
                nz = way.z == 0 ? never : (way.z > 0 ? z + 1 - oz : oz - z) * dz;
        for (int steps = 0; steps < 32; steps++) {
            int lx = x, ly = y, lz = z;
            double far;
            if (nx <= ny && nx <= nz) {
                far = nx;
                nx += dx;
                x += sx;
            } else if (ny <= nz) {
                far = ny;
                ny += dy;
                y += sy;
            } else {
                far = nz;
                nz += dz;
                z += sz;
            }
            if (far > REACH) return;
            BlockState state = InPlace.block(mc.level, terrain, x, y, z);
            // A block of the normal world is in the way: that is the game's own to deal with.
            if (state == null) return;
            if (state.blocksMotion() || !state.isAir() && InPlace.changed(mc.level, x, y, z) != null) {
                has = true;
                tx = x;
                ty = y;
                tz = z;
                px = lx;
                py = ly;
                pz = lz;
                return;
            }
        }
    }

    /** A click of the attack button: breaks the small block looked at. True when the click was used up here. */
    public static boolean attack() {
        Minecraft mc = Minecraft.getInstance();
        if (!has || mc.player == null || mc.level == null) return false;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        if (terrain == null) return false;
        boolean bare = InPlace.made(terrain, tx, ty, tz).isAir();
        TinyBuilds.predict(mc.level, space(tx, ty, tz), local(tx, ty, tz), bare ? null : Blocks.AIR.defaultBlockState());
        sender.accept(new TinyEditPayload(tx, ty, tz, false));
        mc.player.swing(InteractionHand.MAIN_HAND);
        has = false;
        return true;
    }

    /** A click of the use button with a block in hand: puts it against the small block looked at. True when used up here. */
    public static boolean use() {
        Minecraft mc = Minecraft.getInstance();
        if (!has || mc.player == null || mc.level == null || !(mc.player.getMainHandItem().getItem() instanceof BlockItem item)) return false;
        if (wait > 0) return true;
        wait = 4;
        BlockState state = item.getBlock().defaultBlockState();
        if (state.getRenderShape() != RenderShape.MODEL) return true;
        TinyBuilds.predict(mc.level, space(px, py, pz), local(px, py, pz), state);
        sender.accept(new TinyEditPayload(px, py, pz, true));
        mc.player.swing(InteractionHand.MAIN_HAND);
        has = false;
        return true;
    }

    private static long space(int x, int y, int z) { return BlockPos.asLong(x >> 7, y >> 7, z >> 7); }

    private static int local(int x, int y, int z) { return Builds.local(x & 127, y & 127, z & 127); }

    /** Outlines the small block looked at. Says whether anything was drawn. */
    static boolean render(PoseStack pose, Vec3 eye, MultiBufferSource buffers) {
        if (!has) return false;
        double size = 1.0 / MicroSpace.SCALE, grow = size * 0.01;
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), tx * size - grow - eye.x, ty * size - grow - eye.y, tz * size - grow - eye.z,
                (tx + 1) * size + grow - eye.x, (ty + 1) * size + grow - eye.y, (tz + 1) * size + grow - eye.z, 0.0F, 0.0F, 0.0F, 0.4F);
        return true;
    }

    /** The small block looked at, for tests: null when none is in reach. */
    public static int[] target() { return has ? new int[] {tx, ty, tz} : null; }
}
