package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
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
    private static final double DRAWN = 14, KEPT = 24;
    /** The most blocks drawn in a frame, nearest spaces first come first served. */
    private static final int MOST_A_FRAME = 24_000;

    private record Model(int[] places, BlockState[] states) {}

    private static final Long2ObjectOpenHashMap<Model> MODELS = new Long2ObjectOpenHashMap<>();
    private static ClientLevel world;

    /** A block space's build from the server. Client thread. */
    public static void handle(TinyBuildPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level != world) {
            MODELS.clear();
            world = level;
        }
        if (payload.places().length == 0) {
            MODELS.remove(payload.pos());
            return;
        }
        BlockState[] states = new BlockState[payload.states().length];
        for (int i = 0; i < states.length; i++) states[i] = Block.stateById(payload.states()[i]);
        MODELS.put(payload.pos(), new Model(payload.places(), states));
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (MODELS.isEmpty()) return;
        if (mc.level == null || mc.level != world || mc.player == null) {
            MODELS.clear();
            return;
        }
        if (mc.player.tickCount % 40 != 0 || MicroSpace.inZone(mc.player.getX())) return;
        Vec3 at = mc.player.position();
        MODELS.keySet().removeIf(pos -> at.distanceToSqr(BlockPos.getX(pos) + 0.5, BlockPos.getY(pos) + 0.5, BlockPos.getZ(pos) + 0.5) > KEPT * KEPT);
    }

    /** Draws the models round the camera into {@code pose}, which is already turned to the camera's view. */
    static void render(PoseStack pose, Vec3 eye, MultiBufferSource buffers) {
        Minecraft mc = Minecraft.getInstance();
        if (MODELS.isEmpty() || mc.level == null || mc.level != world) return;
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        float size = 1.0F / MicroSpace.SCALE;
        int left = MOST_A_FRAME;
        for (var entry : MODELS.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
            if (eye.distanceToSqr(x + 0.5, y + 0.5, z + 0.5) > DRAWN * DRAWN) continue;
            Model model = entry.getValue();
            int light = LevelRenderer.getLightColor(mc.level, new BlockPos(x, y, z));
            pose.pushPose();
            pose.translate(x - eye.x, y + MiniWorlds.rise() - eye.y, z - eye.z);
            pose.scale(size, size, size);
            try {
                for (int i = 0; i < model.places.length && left > 0; i++) {
                    BlockState state = model.states[i];
                    if (state.getRenderShape() != RenderShape.MODEL) continue;
                    int place = model.places[i];
                    pose.pushPose();
                    pose.translate(place & 127, place >> 14 & 127, place >> 7 & 127);
                    blocks.renderSingleBlock(state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
                    pose.popPose();
                    left--;
                }
            } catch (RuntimeException failure) {
                Microcosm.LOGGER.warn("A tiny build at {} {} {} could not be drawn; leaving it out", x, y, z, failure);
                MODELS.remove(pos);
                pose.popPose();
                return;
            }
            pose.popPose();
        }
    }

    /** How many block spaces have a model, for tests. */
    public static int count() { return MODELS.size(); }
}
