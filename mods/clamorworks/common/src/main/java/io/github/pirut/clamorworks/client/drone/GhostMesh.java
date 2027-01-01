package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.machine.BigBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;

/**
 * Some planned blocks as one see-through shape: the real block models, without the faces between two of them. Their corners are worked out
 * once and handed to the game's own buffer every frame.
 */
final class GhostMesh {
    /** x, y, z, u, v, and a colour as bits. */
    private static final int FLOATS = 6;
    private static final Direction[] FACES = Direction.values();
    /** A little smaller than a block, so that a ghost's side doesn't flicker with a real block's. */
    private static final float SHRINK = 0.002f;

    /** Blocks whose look isn't a plain model: chests, beds, signs; and our big machines with their moving parts. */
    record Odd(BlockState state, int x, int y, int z) {}

    private final float[] data;
    final List<Odd> odd;
    final int blocks;

    private GhostMesh(float[] data, List<Odd> odd, int blocks) {
        this.data = data;
        this.odd = odd;
        this.blocks = blocks;
    }

    /** Collects blocks; coordinates may be the world's or any other. */
    static final class Maker {
        private final Long2ObjectOpenHashMap<BlockState> cells = new Long2ObjectOpenHashMap<>();
        private final List<Odd> all = new ArrayList<>();

        void add(int x, int y, int z, BlockState state) {
            if (cells.put(BlockPos.asLong(x, y, z), state) == null) all.add(new Odd(state, x, y, z));
        }

        /** @param ox origin: corners are kept relative to it, as large numbers would lose their fractions */
        GhostMesh make(BlockAndTintGetter level, int ox, int oy, int oz) {
            BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
            RandomSource random = RandomSource.create();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            List<Odd> odd = new ArrayList<>();
            float[] out = new float[Math.max(64, all.size() * 4 * 4 * FLOATS)];
            int n = 0;
            for (Odd c : all) {
                BlockState s = c.state;
                at.set(c.x, c.y, c.z);
                if (s.getRenderShape() != RenderShape.MODEL) {
                    if (s.getRenderShape() != RenderShape.INVISIBLE) odd.add(c);
                    continue;
                }
                if (s.getBlock() instanceof BigBlock) odd.add(c);
                BakedModel model = blocks.getBlockModel(s);
                long seed = s.getSeed(at);
                for (int f = 0; f <= 6; f++) {
                    Direction face = f < 6 ? FACES[f] : null;
                    if (face != null) {
                        BlockState next = cells.get(BlockPos.asLong(c.x + face.getStepX(), c.y + face.getStepY(), c.z + face.getStepZ()));
                        if (next != null && next.isSolidRender(level, at)) continue;
                    }
                    random.setSeed(seed);
                    for (BakedQuad q : model.getQuads(s, face, random)) {
                        if (out.length < n + 4 * FLOATS) out = Arrays.copyOf(out, out.length * 2);
                        int tint = q.isTinted() ? Minecraft.getInstance().getBlockColors().getColor(s, level, at, q.getTintIndex()) : -1;
                        n = quad(out, n, q, tint, c.x - ox, c.y - oy, c.z - oz);
                    }
                }
            }
            return new GhostMesh(Arrays.copyOf(out, n), odd, all.size());
        }

        private static int quad(float[] out, int n, BakedQuad q, int tint, int x, int y, int z) {
            int[] v = q.getVertices();
            int step = v.length / 4;
            float shade = !q.isShade() ? 1 : switch (q.getDirection()) {
                case UP -> 1f;
                case DOWN -> 0.5f;
                case NORTH, SOUTH -> 0.8f;
                default -> 0.6f;
            };
            // A cold light over everything that isn't there yet
            int r = (int) ((tint >> 16 & 255) * shade * 0.72f), g = (int) ((tint >> 8 & 255) * shade * 0.88f), b = (int) ((tint & 255) * shade);
            float color = Float.intBitsToFloat(r << 16 | g << 8 | b);
            for (int i = 0; i < 4; i++) {
                int at = i * step;
                out[n++] = x + inside(Float.intBitsToFloat(v[at]));
                out[n++] = y + inside(Float.intBitsToFloat(v[at + 1]));
                out[n++] = z + inside(Float.intBitsToFloat(v[at + 2]));
                out[n++] = Float.intBitsToFloat(v[at + 4]);
                out[n++] = Float.intBitsToFloat(v[at + 5]);
                out[n++] = color;
            }
            return n;
        }

        private static float inside(float p) {
            return p <= 0 ? p + SHRINK : p >= 1 ? p - SHRINK : p;
        }
    }

    /** Draws it with its origin where the PoseStack is. {@code tint} 0xRRGGBB is multiplied onto it; -1 for none. */
    void draw(PoseStack ps, MultiBufferSource buffers, float alpha, int tint) {
        if (data.length == 0) return;
        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS));
        Matrix4f m = ps.last().pose();
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m20 = m.m20(), m21 = m.m21(), m22 = m.m22(),
                m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        int a = (int) (alpha * 255) << 24;
        for (int i = 0; i < data.length; i += FLOATS) {
            float x = data[i], y = data[i + 1], z = data[i + 2];
            int c = Float.floatToRawIntBits(data[i + 5]) & 0xFFFFFF;
            if (tint != -1) c = (c >> 16 & 255) * (tint >> 16 & 255) / 255 << 16 | (c >> 8 & 255) * (tint >> 8 & 255) / 255 << 8 | (c & 255) * (tint & 255) / 255;
            out.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                    a | c, data[i + 3], data[i + 4], OverlayTexture.NO_OVERLAY, LightTexture.FULL_BRIGHT, 0, 1, 0);
        }
    }

    // ------------------------------------------------------------------ the odd ones

    private static final PartModel.Options PARTS = new PartModel.Options();

    static {
        PARTS.fullBright = true;
        PARTS.tint = 0xB8E0FF;
    }

    /** Draws one block that has no plain model. The PoseStack is at its corner. */
    static void odd(Odd c, PoseStack ps, MultiBufferSource buffers, float alpha) {
        ps.pushPose();
        if (c.state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            ps.translate(0.5, 0, 0.5);
            ps.mulPose(Axis.YP.rotationDegrees(180 - c.state.getValue(HorizontalDirectionalBlock.FACING).toYRot()));
            ps.translate(-0.5, 0, -0.5);
        }
        if (c.state.getBlock() instanceof BigBlock) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(c.state.getBlock());
            if (id.getNamespace().equals(Clamorworks.MOD_ID)) {
                PARTS.alpha = alpha;
                PartModel.get(id.getPath()).render(ps, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, null, 0, PARTS);
            }
        } else {
            int a = (int) (alpha * 255);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(c.state, ps, type -> new Faint(buffers.getBuffer(seeThrough(type)), a),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        }
        ps.popPose();
    }

    /** The see-through twin of what a chest, bed, shulker box or sign is drawn with. Anything else stays solid. */
    private static RenderType seeThrough(RenderType type) {
        if (type == Sheets.chestSheet()) return RenderType.entityTranslucentCull(Sheets.CHEST_SHEET);
        if (type == Sheets.bedSheet()) return RenderType.entityTranslucentCull(Sheets.BED_SHEET);
        if (type == Sheets.shulkerBoxSheet()) return RenderType.entityTranslucentCull(Sheets.SHULKER_SHEET);
        if (type == Sheets.cutoutBlockSheet() || type == Sheets.solidBlockSheet()) return RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS);
        return type;
    }

    /** Passes corners on with less of them. */
    private record Faint(VertexConsumer to, int alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r * 184 / 255, g * 224 / 255, b, a * alpha / 255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }
}
