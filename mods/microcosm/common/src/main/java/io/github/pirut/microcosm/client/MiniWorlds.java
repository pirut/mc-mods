package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The small worlds, seen in the normal world: on every block near a full-size player stand the trees of its small
 * world, 128 times smaller, right where they are for someone down there. So the small world is there to be seen
 * before the Shrink Ray is used, grows round the player as they shrink, and is what they arrive in.
 *
 * <p>The client makes them itself, with the same terrain code the server makes the small world with, from the
 * blocks it has loaded and the terrain's seed. Each block's trees are one mesh, made once and kept.
 */
public final class MiniWorlds {
    private MiniWorlds() {}

    /** How far from the player, in blocks, tiny worlds are shown: sideways, and up and down. */
    private static final int REACH = 5, REACH_UP = 3;
    /** Blocks whose tiny world is made in one tick. */
    private static final int A_TICK = 2;
    private static final Direction[] SIDES = Direction.values();

    /** One block's tiny world: its mesh (none where nothing stands) and what it was made from. */
    private record Mini(@Nullable VertexBuffer mesh, int stamp) {}

    private static final Long2ObjectOpenHashMap<Mini> MINIS = new Long2ObjectOpenHashMap<>();
    private static boolean known, broken;
    private static long seed;
    private static ClientLevel world;
    private static Cells cells;
    private static MicroTerrain terrain;

    /** The terrain's seed from the server. Client thread. */
    public static void handle(long terrainSeed) {
        seed = terrainSeed;
        known = true;
        clear();
        world = null;
    }

    private static void clear() {
        for (Mini mini : MINIS.values()) if (mini.mesh != null) mini.mesh.close();
        MINIS.clear();
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!known || broken) return;
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            if (!MINIS.isEmpty()) clear();
            if (level == null) known = false;
            return;
        }
        if (level != world) {
            clear();
            world = level;
            cells = new Cells((x, y, z) -> level.getBlockState(new BlockPos(x, y, z)));
            terrain = new MicroTerrain(cells, seed);
        }
        if (MicroSpace.inZone(mc.player.getX())) {
            if (!MINIS.isEmpty()) clear();
            return;
        }
        BlockPos feet = mc.player.blockPosition();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        try {
            for (int made = 0; made < A_TICK; made++) {
                long best = 0;
                int bestFar = Integer.MAX_VALUE, bestStamp = 0;
                for (int dy = -REACH_UP; dy <= REACH_UP; dy++) for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) {
                    pos.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || !MicroSpace.covers(pos.getX(), pos.getY(), pos.getZ())) continue;
                    int stamp = stamp(level, pos, state);
                    Mini mini = MINIS.get(pos.asLong());
                    if (mini != null && mini.stamp == stamp) continue;
                    int far = dx * dx + dy * dy + dz * dz;
                    if (far < bestFar) {
                        bestFar = far;
                        best = pos.asLong();
                        bestStamp = stamp;
                    }
                }
                if (bestFar == Integer.MAX_VALUE) break;
                Mini old = MINIS.remove(best);
                if (old != null && old.mesh != null) old.mesh.close();
                // Whatever was worked out about this block before may be of an older block.
                cells.changed(BlockPos.getX(best), BlockPos.getY(best), BlockPos.getZ(best));
                MINIS.put(best, new Mini(make(level, BlockPos.of(best)), bestStamp));
            }
            if (mc.player.tickCount % 40 == 0) {
                var each = MINIS.long2ObjectEntrySet().iterator();
                while (each.hasNext()) {
                    var entry = each.next();
                    long at = entry.getLongKey();
                    if (Math.abs(BlockPos.getX(at) - feet.getX()) <= REACH + 3 && Math.abs(BlockPos.getZ(at) - feet.getZ()) <= REACH + 3
                            && Math.abs(BlockPos.getY(at) - feet.getY()) <= REACH_UP + 3) continue;
                    if (entry.getValue().mesh != null) entry.getValue().mesh.close();
                    each.remove();
                }
            }
        } catch (RuntimeException failure) {
            broken = true;
            clear();
            Microcosm.LOGGER.warn("The tiny worlds cannot be shown here; leaving them out", failure);
        }
    }

    /** What a block's tiny world depends on: the block, what is on it, and the light it stands in. */
    private static int stamp(ClientLevel level, BlockPos.MutableBlockPos pos, BlockState state) {
        int stamp = Block.getId(state) * 31;
        pos.move(0, 1, 0);
        stamp = (stamp + Block.getId(level.getBlockState(pos))) * 31 + LevelRenderer.getLightColor(level, pos);
        pos.move(0, -1, 0);
        return stamp;
    }

    private static int key(int x, int y, int z) { return x | z << 7 | y << 14; }

    private static @Nullable VertexBuffer make(ClientLevel level, BlockPos block) {
        Int2ObjectOpenHashMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
        terrain.trees(block.getX(), block.getY(), block.getZ(), (x, up, z, state) -> blocks.put(key(x, up, z), state));
        if (blocks.isEmpty()) return null;
        Minecraft mc = Minecraft.getInstance();
        int light = LevelRenderer.getLightColor(level, block.above());
        RandomSource random = RandomSource.create(42);
        PoseStack pose = new PoseStack();
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 18)) {
            BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (Int2ObjectMap.Entry<BlockState> entry : blocks.int2ObjectEntrySet()) {
                BlockState state = entry.getValue();
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                int at = entry.getIntKey(), x = at & 127, z = at >> 7 & 127, y = at >> 14;
                BakedModel model = mc.getBlockRenderer().getBlockModel(state);
                pose.pushPose();
                pose.translate(x, y, z);
                for (Direction side : SIDES) {
                    int bx = x + side.getStepX(), by = y + side.getStepY(), bz = z + side.getStepZ();
                    // A face against another block of the tree is never seen; the ground hides the undersides.
                    if (by < 0 || bx >= 0 && bx < 128 && bz >= 0 && bz < 128 && blocks.containsKey(key(bx, by, bz))) continue;
                    random.setSeed(42);
                    for (BakedQuad quad : model.getQuads(state, side, random)) quad(level, block, state, quad, pose, builder, light);
                }
                random.setSeed(42);
                for (BakedQuad quad : model.getQuads(state, null, random)) quad(level, block, state, quad, pose, builder, light);
                pose.popPose();
            }
            MeshData mesh = builder.build();
            if (mesh == null) return null;
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(mesh);
            VertexBuffer.unbind();
            return buffer;
        }
    }

    private static void quad(ClientLevel level, BlockPos block, BlockState state, BakedQuad quad, PoseStack pose, BufferBuilder builder, int light) {
        float shade = level.getShade(quad.getDirection(), quad.isShade()), red = shade, green = shade, blue = shade;
        if (quad.isTinted()) {
            // Leaves take the colour of the place the block is in.
            int tint = Minecraft.getInstance().getBlockColors().getColor(state, level, block, quad.getTintIndex());
            if (tint != -1) {
                red *= (tint >> 16 & 255) / 255.0F;
                green *= (tint >> 8 & 255) / 255.0F;
                blue *= (tint & 255) / 255.0F;
            }
        }
        builder.putBulkData(pose.last(), quad, red, green, blue, 1.0F, light, OverlayTexture.NO_OVERLAY);
    }

    /** Draws the tiny worlds round the camera. {@code pose} is already turned to the camera's view where the game has not done so. */
    static void render(PoseStack pose, Vec3 eye) {
        if (MINIS.isEmpty() || broken) return;
        RenderType type = RenderType.cutoutMipped();
        type.setupRenderState();
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return;
            float size = 1.0F / MicroSpace.SCALE;
            for (var entry : MINIS.long2ObjectEntrySet()) {
                VertexBuffer mesh = entry.getValue().mesh;
                if (mesh == null) continue;
                long at = entry.getLongKey();
                pose.pushPose();
                pose.translate(BlockPos.getX(at) - eye.x, BlockPos.getY(at) + 1 - eye.y, BlockPos.getZ(at) - eye.z);
                pose.scale(size, size, size);
                Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
                pose.popPose();
                mesh.bind();
                mesh.drawWithShader(view, RenderSystem.getProjectionMatrix(), shader);
            }
            VertexBuffer.unbind();
        } catch (RuntimeException failure) {
            broken = true;
            Microcosm.LOGGER.warn("The tiny worlds cannot be drawn here; leaving them out", failure);
        } finally {
            type.clearRenderState();
        }
    }

    /** How many blocks have a tiny world with something standing in it, for tests. */
    public static int count() {
        int count = 0;
        for (Mini mini : MINIS.values()) if (mini.mesh != null) count++;
        return count;
    }
}
