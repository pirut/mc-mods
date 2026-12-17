package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.client.TinyStructures.Model;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What small players built, seen at full size: a tiny model of it on its block, 128 times smaller than it was built.
 * The server sends each block space's blocks when a full-size player comes near ({@link TinyBuildPayload}).
 */
public final class TinyBuilds {
    private TinyBuilds() {}

    /** How far off, in blocks, a model is still drawn, and kept. */
    private static final double DRAWN = 14;
    static final int KEPT = 24;
    /** The most blocks drawn in a frame, nearest spaces first come first served. */
    private static final int MOST_A_FRAME = 24_000;

    private static final TinyStructures STRUCTURES = new TinyStructures();
    private static final Long2ObjectOpenHashMap<Model> MODELS = STRUCTURES.models;
    /** Goes up with every change to a block space, so that what was drawn of it can be told to be old. */
    private static final Long2IntOpenHashMap VERSIONS = new Long2IntOpenHashMap();
    private static ClientLevel world;

    static {
        InPlace.clientChanges = (level, space, local) -> level == world ? at(space, local) : null;
    }

    /** What was placed or dug at a place of a block space: null where nothing was, air where a small block was dug away. */
    static @Nullable BlockState at(long space, int local) {
        Model model = MODELS.get(space);
        return model == null ? null : model.blocks.get(local);
    }

    static double support(ClientLevel level, MicroTerrain terrain, double x, double y, double z, double rise) {
        return level == world ? STRUCTURES.support(terrain, x, y, z, rise) : Double.NaN;
    }

    /** Whether anything at all was placed or dug in a block space. */
    static boolean any(long space) { return MODELS.containsKey(space); }

    static int version(long space) { return VERSIONS.get(space); }

    /** How many times a block space was sent whole: its cubes are worked out afresh then, where single changes are put into them. */
    static int wholes(long space) { return WHOLES.get(space); }

    private static final Long2IntOpenHashMap WHOLES = new Long2IntOpenHashMap();

    /** Takes every block placed or dug in a block space. */
    static void each(long space, java.util.function.BiConsumer<Integer, BlockState> out) {
        Model model = MODELS.get(space);
        if (model == null) return;
        for (Int2ObjectMap.Entry<BlockState> block : model.blocks.int2ObjectEntrySet()) out.accept(block.getIntKey(), block.getValue());
    }

    /** Shows a change the player has just made, before the server has answered. */
    static void predict(ClientLevel level, long space, int local, @Nullable BlockState state) {
        if (level != world) {
            STRUCTURES.clear();
            world = level;
        }
        change(space, local, state);
        VERSIONS.addTo(space, 1);
        SmallCubes.changed(space, local);
    }

    private static void change(long space, int local, @Nullable BlockState state) {
        Model model = MODELS.get(space);
        if (model == null) {
            if (state == null) return;
            MODELS.put(space, model = new Model(space, 16));
        }
        STRUCTURES.change(model, local, state);
    }

    /** A block space's build from the server. Client thread. */
    public static void handle(TinyBuildPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level != world) {
            STRUCTURES.clear();
            world = level;
        }
        VERSIONS.addTo(payload.pos(), 1);
        if (!payload.whole()) {
            for (int i = 0; i < payload.places().length; i++) {
                change(payload.pos(), payload.places()[i], payload.states()[i] < 0 ? null : Block.stateById(payload.states()[i]));
                SmallCubes.changed(payload.pos(), payload.places()[i]);
            }
            return;
        }
        WHOLES.addTo(payload.pos(), 1);
        Model old = MODELS.remove(payload.pos());
        if (old != null) old.discard();
        if (payload.places().length == 0) return;
        Model model = new Model(payload.pos(), payload.places().length);
        MODELS.put(payload.pos(), model);
        for (int i = 0; i < payload.places().length; i++) {
            int local = payload.places()[i];
            BlockState state = Block.stateById(Math.max(0, payload.states()[i]));
            STRUCTURES.change(model, local, state);
        }
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != world || mc.player == null) {
            STRUCTURES.clear();
            return;
        }
        if (MODELS.isEmpty() || mc.player.tickCount % 40 != 0 || MicroSpace.inZone(mc.player.getX(), mc.player.getZ())) return;
        Vec3 at = mc.player.position();
        MODELS.values().removeIf(model -> {
            long pos = model.pos;
            if (at.distanceToSqr(BlockPos.getX(pos) + 0.5, BlockPos.getY(pos) + 0.5, BlockPos.getZ(pos) + 0.5) <= KEPT * KEPT) return false;
            model.discard();
            return true;
        });
    }

    /** Draws the models round the camera into {@code pose}, which is already turned to the camera's view. */
    static void render(PoseStack pose, Vec3 eye, MultiBufferSource buffers) {
        Minecraft mc = Minecraft.getInstance();
        if (MODELS.isEmpty() || mc.level == null || mc.level != world) return;
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        MicroTerrain terrain = InPlace.terrain(mc.level);
        float size = 1.0F / MicroSpace.SCALE, rise = MiniWorlds.rise();
        STRUCTURES.beginFrame();
        int left = MOST_A_FRAME;
        for (var entry : MODELS.long2ObjectEntrySet()) {
            if (left <= 0) break;
            long pos = entry.getLongKey();
            int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
            if (eye.distanceToSqr(x + 0.5, y + 0.5, z + 0.5) > DRAWN * DRAWN) continue;
            // Drawn as true cubes of blocks, close to a small player.
            if (SmallCubes.covers(pos)) continue;
            if (Depths.beyond(x - eye.x, y - 1 - eye.y, z - eye.z, 2)) continue;
            Model model = entry.getValue();
            SmallLight.Field light = SmallLight.of(mc.level, x, y, z);
            pose.pushPose();
            pose.translate(x - eye.x, y - eye.y, z - eye.z);
            pose.scale(size, size, size);
            try {
                for (Int2ObjectMap.Entry<BlockState> block : model.blocks.int2ObjectEntrySet()) {
                    if (left <= 0) break;
                    BlockState state = block.getValue();
                    if (state.getRenderShape() != RenderShape.MODEL) continue;
                    left--;
                    int place = block.getIntKey();
                    int lx = place & 127, ly = place >> 14 & 127, lz = place >> 7 & 127;
                    double sink = STRUCTURES.sink(model, place, terrain, rise);
                    if (Double.isNaN(sink)) continue;
                    int packed = light.packed((lx + 0.5F) * size, (ly + 0.5F) * size, (lz + 0.5F) * size);
                    pose.pushPose();
                    try {
                        pose.translate(lx, ly - sink, lz);
                        blocks.renderSingleBlock(state, pose, buffers, emittedLight(packed, state.getLightEmission()), OverlayTexture.NO_OVERLAY);
                    } finally {
                        pose.popPose();
                    }
                }
            } catch (RuntimeException failure) {
                Microcosm.LOGGER.warn("A tiny build at {} {} {} could not be drawn; leaving it out", x, y, z, failure);
                MODELS.remove(pos).discard();
                pose.popPose();
                return;
            }
            pose.popPose();
        }
    }

    // The normal light map knows nothing of a lantern built in the small world.
    static int emittedLight(int packed, int emission) {
        return (packed & 0xFFFF0000) | Math.max(packed & 0xFFFF, emission << 4);
    }

    /** How many block spaces have a model, for tests. */
    public static int count() { return MODELS.size(); }
}
