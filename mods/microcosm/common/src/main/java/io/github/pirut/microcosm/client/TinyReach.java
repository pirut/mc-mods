package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.net.TinyEditPayload;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a small player is looking at in the small world, and what their clicks do to it: the small block in reach is
 * outlined, holding the attack button breaks it, and using a block puts one against it. The game's own reach only knows the blocks of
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
    /** Whether the look lands on the upper half of the small block looked at: a slab put against it there goes in at the top. */
    private static boolean upper;
    private static int wait;
    /** How far through the tick the frame being aimed for is. */
    private static float partial = 1.0F;
    /** The small block being broken and how far along it is, 0 to 1; and ticks to rest after one breaks. */
    private static int mx, my, mz, rest;
    private static float progress;
    /** Holds the attack button down whatever the mouse does, for tests. */
    public static volatile boolean held;
    private static @Nullable BlockState breaking;

    /** Whether a small block is in reach, so that clicks are for it and not for the normal world. */
    public static boolean aiming() { return has; }

    static void tick() {
        if (wait > 0) wait--;
        if (rest > 0) rest--;
        aim(1.0F);
    }

    /**
     * Finds the small block looked at, from where the eye is in the frame being drawn. Done each frame as well as each
     * tick, as the game does for its own blocks: at twenty times a second the outline trails behind a turning view.
     */
    public static void aim(float partialTick) {
        partial = partialTick;
        has = false;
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
        Vec3 eye = mc.player.getEyePosition(partial), way = mc.player.getViewVector(partial);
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
            // Anything with an outline is aimed at, as at full size: grass, flowers and bushes too, not only what is solid.
            // What is not solid is aimed at by its own outline, so the ground beside a flower's stalk can still be reached.
            boolean hit = !state.isAir() && state.blocksMotion();
            if (!hit && !state.isAir()) {
                net.minecraft.world.phys.shapes.VoxelShape shape = InPlace.shape(state, x, y, z);
                hit = shape.isEmpty() ? InPlace.changed(mc.level, x, y, z) != null
                        : shape.clip(new Vec3(ox, oy, oz), new Vec3(ox + way.x * (REACH + 2), oy + way.y * (REACH + 2), oz + way.z * (REACH + 2)), new BlockPos(x, y, z)) != null;
            }
            if (hit) {
                has = true;
                double height = oy + way.y * far - y;
                upper = height > 0.5;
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

    /** A click of the attack button on a small block: the breaking of it starts afresh. True when the click was used up here. */
    public static boolean attack() {
        if (!has) return false;
        progress = 0;
        return true;
    }

    /**
     * The attack button, each tick: held on a small block it breaks it, as slowly as the game breaks a block of its
     * kind with what is in hand, and at once in creative. True when the small world took the button.
     */
    public static boolean mine(boolean down) {
        down |= held;
        Minecraft mc = Minecraft.getInstance();
        MicroTerrain terrain = mc.level == null ? null : InPlace.terrain(mc.level);
        if (!down || !has || mc.player == null || terrain == null) {
            progress = 0;
            breaking = null;
            return has;
        }
        if (rest > 0) return true;
        if (tx != mx || ty != my || tz != mz) {
            mx = tx;
            my = ty;
            mz = tz;
            progress = 0;
        }
        BlockState state = InPlace.block(mc.level, terrain, tx, ty, tz);
        if (state == null || state.isAir()) return true;
        breaking = state;
        float pace = mc.player.isCreative() ? 1 : state.getDestroyProgress(mc.player, mc.level, mc.player.blockPosition());
        if (progress == 0 || mc.player.tickCount % 4 == 0) {
            SoundType sound = state.getSoundType();
            mc.getSoundManager().play(new SimpleSoundInstance(sound.getHitSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 8, sound.getPitch() * 0.5F,
                    SoundInstance.createUnseededRandom(), mc.player.blockPosition()));
        }
        progress += pace;
        mc.player.swing(InteractionHand.MAIN_HAND);
        if (progress < 1) SmallBits.hit(state, tx, ty, tz);
        if (progress >= 1) {
            SmallBits.broke(state, tx, ty, tz);
            sound(state.getSoundType().getBreakSound(), state.getSoundType(), tx, ty, tz);
            boolean bare = InPlace.made(terrain, tx, ty, tz).isAir();
            TinyBuilds.predict(mc.level, space(tx, ty, tz), local(tx, ty, tz), bare ? null : Blocks.AIR.defaultBlockState());
            sender.accept(new TinyEditPayload(tx, ty, tz, false));
            progress = 0;
            breaking = null;
            rest = 5;
            has = false;
        }
        return true;
    }

    /** How far along the small block being broken is, 0 to 1, for tests. */
    public static float progress() { return progress; }

    /** A click of the use button with a block in hand: puts it against the small block looked at. True when used up here. */
    public static boolean use() {
        Minecraft mc = Minecraft.getInstance();
        if (!has || mc.player == null || mc.level == null) return false;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        BlockState aimed = terrain == null ? null : InPlace.block(mc.level, terrain, tx, ty, tz);
        // A small crafting table (or stonecutter, anvil and the like) is used, as at full size; sneak to build against it.
        if (aimed != null && !mc.player.isShiftKeyDown() && io.github.pirut.microcosm.SmallBlocks.works(aimed)) {
            if (wait > 0) return true;
            wait = 4;
            sender.accept(new TinyEditPayload(tx, ty, tz, TinyEditPayload.USE, 1, false));
            mc.player.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        if (!(mc.player.getMainHandItem().getItem() instanceof BlockItem)) return false;
        if (wait > 0) return true;
        wait = 4;
        net.minecraft.core.Direction face = net.minecraft.core.Direction.getNearest((float) (px - tx), (float) (py - ty), (float) (pz - tz));
        BlockState state = io.github.pirut.microcosm.SmallBlocks.placed(mc.player.getMainHandItem(), face, upper, mc.player);
        if (state == null) {
            // A chest, a furnace, a door: it would be a dead thing here, so it stays in the hand, and the player is told.
            io.github.pirut.microcosm.SmallBlocks.say(mc.player, io.github.pirut.microcosm.SmallBlocks.WONT_WORK);
            return true;
        }
        // Only into open air, or over what gives way (grass, water), as the server will have it.
        BlockState there = terrain == null ? null : InPlace.block(mc.level, terrain, px, py, pz);
        if (there == null || !(there.isAir() || there.canBeReplaced())) return true;
        // Not into the player's own body, as the game refuses at full size (and the server refuses here): pillaring
        // places the block once the feet have jumped clear of it.
        double size = 1.0 / MicroSpace.SCALE;
        if (state.blocksMotion() && mc.player.getBoundingBox().intersects(px * size, py * size, pz * size, (px + 1) * size, (py + 1) * size, (pz + 1) * size)) {
            wait = 0;
            return false;
        }
        TinyBuilds.predict(mc.level, space(px, py, pz), local(px, py, pz), state);
        sender.accept(new TinyEditPayload(px, py, pz, TinyEditPayload.PLACE, face.get3DDataValue(), upper));
        sound(state.getSoundType().getPlaceSound(), state.getSoundType(), px, py, pz);
        mc.player.swing(InteractionHand.MAIN_HAND);
        has = false;
        return true;
    }

    /** The game's own sound of a block broken or put down, played at once, as the game plays it for its own blocks. */
    private static void sound(net.minecraft.sounds.SoundEvent event, SoundType type, int x, int y, int z) {
        double size = 1.0 / MicroSpace.SCALE;
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(event, SoundSource.BLOCKS, (type.getVolume() + 1.0F) / 2.0F,
                type.getPitch() * 0.8F, SoundInstance.createUnseededRandom(), (x + 0.5) * size, (y + 0.5) * size, (z + 0.5) * size));
    }

    private static long space(int x, int y, int z) { return BlockPos.asLong(x >> 7, y >> 7, z >> 7); }

    private static int local(int x, int y, int z) { return Builds.local(x & 127, y & 127, z & 127); }

    /** Outlines the small block looked at. Says whether anything was drawn. */
    static boolean render(PoseStack pose, Vec3 eye, MultiBufferSource buffers) {
        if (!has) return false;
        double size = 1.0 / MicroSpace.SCALE;
        BlockState cracked = breaking;
        if (progress > 0 && cracked != null && tx == mx && ty == my && tz == mz) {
            // The game's own cracks, on the small block.
            Minecraft mc = Minecraft.getInstance();
            pose.pushPose();
            pose.translate(tx * size - eye.x, ty * size - eye.y, tz * size - eye.z);
            pose.scale((float) size, (float) size, (float) size);
            // On the model where it is drawn: grass and flowers stand a little off the middle of their block.
            Vec3 nudge = InPlace.nudge(cracked, tx, ty, tz);
            pose.translate(nudge.x, nudge.y, nudge.z);
            MultiBufferSource.BufferSource cracks = mc.renderBuffers().crumblingBufferSource();
            int stage = Math.min(9, (int) (progress * 10));
            VertexConsumer crack = new SheetedDecalTextureGenerator(cracks.getBuffer(ModelBakery.DESTROY_TYPES.get(stage)), pose.last(), 1.0F);
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), crack, cracked, mc.getBlockRenderer().getBlockModel(cracked), 1.0F, 1.0F, 1.0F,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            cracks.endBatch();
            pose.popPose();
        }
        // Seen from behind, the camera looks along the player's own line of sight, so the outline would hang round their head.
        if (!Minecraft.getInstance().options.getCameraType().isFirstPerson()) return true;
        // The block's own outline, as the game draws it round a block looked at: a bush or flower gets its own small box.
        BlockState aimed = Minecraft.getInstance().level == null ? null : InPlace.block(Minecraft.getInstance().level, InPlace.terrain(Minecraft.getInstance().level), tx, ty, tz);
        net.minecraft.world.phys.shapes.VoxelShape shape = aimed == null ? net.minecraft.world.phys.shapes.Shapes.block()
                : InPlace.shape(aimed, tx, ty, tz);
        if (shape.isEmpty()) shape = net.minecraft.world.phys.shapes.Shapes.block();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(tx * size - eye.x, ty * size - eye.y, tz * size - eye.z);
        pose.scale((float) size, (float) size, (float) size);
        PoseStack.Pose at = pose.last();
        shape.forAllEdges((x0, y0, z0, x1, y1, z1) -> {
            float nx = (float) (x1 - x0), ny = (float) (y1 - y0), nz = (float) (z1 - z0);
            float length = net.minecraft.util.Mth.sqrt(nx * nx + ny * ny + nz * nz);
            nx /= length;
            ny /= length;
            nz /= length;
            lines.addVertex(at, (float) x0, (float) y0, (float) z0).setColor(0, 0, 0, 0.4F).setNormal(at, nx, ny, nz);
            lines.addVertex(at, (float) x1, (float) y1, (float) z1).setColor(0, 0, 0, 0.4F).setNormal(at, nx, ny, nz);
        });
        pose.popPose();
        return true;
    }

    /** The small block looked at, for tests: null when none is in reach. */
    public static int[] target() { return has ? new int[] {tx, ty, tz} : null; }
}
