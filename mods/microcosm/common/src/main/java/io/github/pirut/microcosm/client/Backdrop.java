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
import io.github.pirut.microcosm.gen.Profile;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The normal world, seen from the small one. A shrinking player's client keeps the blocks round them as they were
 * drawn at full size, and goes on drawing them from below, 128 times the size and exactly where they are: so the
 * hills, the water and the flowers that were there before the hand-off are there after it, and nothing is swapped
 * for something else.
 *
 * <p>The blocks themselves are drawn behind everything, like the sky: the small world's own terrain covers them
 * wherever it is loaded, and they fill in wherever it is not. What stands in the open close by, the plants above
 * all, is drawn in place among the small world's own things.
 */
public final class Backdrop {
    private Backdrop() {}

    /** How far from the player, in blocks, the normal world is kept: sideways, up and down. */
    private static final int REACH = 24, REACH_UP = 16, REACH_DOWN = 8;
    /** How far from the player what stands in the open is drawn in place. */
    private static final int CLOSE = 4;
    private static final Direction[] SIDES = Direction.values();

    private static @Nullable VertexBuffer scenery, close;
    private static BlockPos origin = BlockPos.ZERO;
    private static ClientLevel world;
    /** Whether the blocks are kept, and whether the player has been small since they were. */
    private static boolean kept, beenSmall, broken;

    private static void drop() {
        if (scenery != null) scenery.close();
        if (close != null) close.close();
        scenery = close = null;
        kept = beenSmall = false;
    }

    static void tick() {
        if (broken) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level != world) {
            drop();
            world = mc.level;
            return;
        }
        if (MicroSpace.inZone(mc.player.getX())) {
            beenSmall = true;
            return;
        }
        if (mc.player.getScale() > 0.999F) {
            if (kept || beenSmall) drop();
        } else if (!kept && !beenSmall) {
            try {
                keep(mc.level, mc.player.blockPosition());
            } catch (RuntimeException failure) {
                broken = true;
                drop();
                Microcosm.LOGGER.warn("The normal world cannot be kept to be seen from below; leaving it out", failure);
            }
        }
    }

    private static void keep(ClientLevel level, BlockPos centre) {
        Minecraft mc = Minecraft.getInstance();
        origin = centre.immutable();
        kept = true;
        RandomSource random = RandomSource.create(42);
        PoseStack pose = new PoseStack();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), beside = new BlockPos.MutableBlockPos();
        TextureAtlasSprite water = sprite("block/water_still"), lava = sprite("block/lava_still");
        try (ByteBufferBuilder farBytes = new ByteBufferBuilder(1 << 22); ByteBufferBuilder closeBytes = new ByteBufferBuilder(1 << 18)) {
            BufferBuilder far = new BufferBuilder(farBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            BufferBuilder near = new BufferBuilder(closeBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (int dy = -REACH_DOWN; dy <= REACH_UP; dy++) for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) {
                pos.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) continue;
                FluidState fluid = state.getFluidState();
                if (!fluid.isEmpty()) fluid(level, pos, beside, fluid, fluid.is(FluidTags.LAVA) ? lava : water, far, dx, dy, dz);
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                boolean open = Math.abs(dx) <= CLOSE && Math.abs(dy) <= CLOSE && Math.abs(dz) <= CLOSE && io.github.pirut.microcosm.gen.Cells.plant(state);
                BufferBuilder builder = open ? near : far;
                BakedModel model = mc.getBlockRenderer().getBlockModel(state);
                Vec3 offset = state.getOffset(level, pos);
                pose.pushPose();
                pose.translate(dx + offset.x, dy + offset.y, dz + offset.z);
                for (Direction side : SIDES) {
                    beside.setWithOffset(pos, side);
                    // A face against a whole block is never seen.
                    if (level.getBlockState(beside).isSolidRender(level, beside)) continue;
                    int light = LevelRenderer.getLightColor(level, beside);
                    random.setSeed(42);
                    for (BakedQuad quad : model.getQuads(state, side, random)) quad(level, pos, state, quad, pose, builder, light);
                }
                int light = LevelRenderer.getLightColor(level, pos);
                random.setSeed(42);
                for (BakedQuad quad : model.getQuads(state, null, random)) quad(level, pos, state, quad, pose, builder, light);
                pose.popPose();
            }
            scenery = upload(far);
            close = upload(near);
        }
    }

    private static TextureAtlasSprite sprite(String path) {
        return Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(ResourceLocation.withDefaultNamespace(path));
    }

    private static void quad(ClientLevel level, BlockPos pos, BlockState state, BakedQuad quad, PoseStack pose, BufferBuilder builder, int light) {
        float shade = level.getShade(quad.getDirection(), quad.isShade()), red = shade, green = shade, blue = shade;
        if (quad.isTinted()) {
            int tint = Minecraft.getInstance().getBlockColors().getColor(state, level, pos, quad.getTintIndex());
            if (tint != -1) {
                red *= (tint >> 16 & 255) / 255.0F;
                green *= (tint >> 8 & 255) / 255.0F;
                blue *= (tint & 255) / 255.0F;
            }
        }
        builder.putBulkData(pose.last(), quad, red, green, blue, 1.0F, light, OverlayTexture.NO_OVERLAY);
    }

    /** Water and lava: the top where it is open, and the sides that face the air. */
    private static void fluid(ClientLevel level, BlockPos pos, BlockPos.MutableBlockPos beside, FluidState fluid, TextureAtlasSprite sprite,
                              BufferBuilder builder, int x, int y, int z) {
        boolean lava = fluid.is(FluidTags.LAVA);
        int tint = lava ? 0xFFFFFF : net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level, pos);
        float red = (tint >> 16 & 255) / 255.0F, green = (tint >> 8 & 255) / 255.0F, blue = (tint & 255) / 255.0F;
        beside.setWithOffset(pos, Direction.UP);
        boolean under = level.getFluidState(beside).getType().isSame(fluid.getType());
        float top = under ? 1 : 0.89F;
        int light = lava ? 0xF000F0 : LevelRenderer.getLightColor(level, beside);
        float u0 = sprite.getU0(), u1 = sprite.getU1(), v0 = sprite.getV0(), v1 = sprite.getV1();
        if (!under && !level.getBlockState(beside).isSolidRender(level, beside)) {
            vertex(builder, x, y + top, z, red, green, blue, u0, v0, light, 0, 1, 0);
            vertex(builder, x, y + top, z + 1, red, green, blue, u0, v1, light, 0, 1, 0);
            vertex(builder, x + 1, y + top, z + 1, red, green, blue, u1, v1, light, 0, 1, 0);
            vertex(builder, x + 1, y + top, z, red, green, blue, u1, v0, light, 0, 1, 0);
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            beside.setWithOffset(pos, side);
            BlockState next = level.getBlockState(beside);
            if (!next.getFluidState().isEmpty() || next.isSolidRender(level, beside)) continue;
            float shade = level.getShade(side, true), r = red * shade, g = green * shade, b = blue * shade;
            int sx = side.getStepX(), sz = side.getStepZ();
            // The side's two bottom corners, counter-clockwise seen from outside.
            float bx = sx > 0 || sz > 0 ? 1 : 0, bz = sz > 0 || sx < 0 ? 1 : 0, ax = sx > 0 || sz < 0 ? 1 : 0, az = sz > 0 || sx > 0 ? 1 : 0;
            vertex(builder, x + ax, y, z + az, r, g, b, u0, v1, light, sx, 0, sz);
            vertex(builder, x + bx, y, z + bz, r, g, b, u1, v1, light, sx, 0, sz);
            vertex(builder, x + bx, y + top, z + bz, r, g, b, u1, v0, light, sx, 0, sz);
            vertex(builder, x + ax, y + top, z + az, r, g, b, u0, v0, light, sx, 0, sz);
        }
    }

    private static void vertex(BufferBuilder builder, float x, float y, float z, float red, float green, float blue, float u, float v, int light,
                               float nx, float ny, float nz) {
        builder.addVertex(x, y, z).setColor(red, green, blue, 1.0F).setUv(u, v).setLight(light).setNormal(nx, ny, nz);
    }

    private static @Nullable VertexBuffer upload(BufferBuilder builder) {
        MeshData mesh = builder.build();
        if (mesh == null) return null;
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh);
        VertexBuffer.unbind();
        return buffer;
    }

    /** Whether there is a kept world to draw for where the player is now: only from inside the small one. */
    private static boolean showing(Minecraft mc) {
        return kept && !broken && mc.player != null && mc.level == world && MicroSpace.inZone(mc.player.getX());
    }

    /** Where the kept blocks' corner is in the small world, from the eye, in small blocks. */
    private static Vec3 corner(Vec3 eye) {
        // Seen from the small world, the normal one lies as far under its true place as the small ground is cut into the blocks.
        return new Vec3(MicroSpace.toMicroX(origin.getX()) - eye.x, MicroSpace.toMicroY(origin.getY()) - Profile.DEEPEST - eye.y,
                MicroSpace.toMicroZ(origin.getZ()) - eye.z);
    }

    /**
     * Draws the kept blocks behind everything. Call when the sky is drawn and nothing else is yet.
     *
     * @param turn the camera's rotation
     */
    public static void sky(Matrix4f turn, Vec3 eye) {
        Minecraft mc = Minecraft.getInstance();
        if (scenery == null || !showing(mc)) return;
        // Drawn at the size they are, from an eye brought as much nearer: the same picture, inside the game's far edge.
        Vec3 corner = corner(eye).scale(1.0 / MicroSpace.SCALE);
        draw(scenery, new Matrix4f(turn).translate((float) corner.x, (float) corner.y, (float) corner.z));
        // Nothing that is drawn after is ever behind them.
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    /** Draws what stands in the open close by, in its place. {@code pose} is turned to the camera's view where the game has not done so. */
    static void close(PoseStack pose, Vec3 eye) {
        Minecraft mc = Minecraft.getInstance();
        if (close == null || !showing(mc)) return;
        Vec3 corner = corner(eye);
        pose.pushPose();
        pose.translate(corner.x, corner.y, corner.z);
        pose.scale(MicroSpace.SCALE, MicroSpace.SCALE, MicroSpace.SCALE);
        Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        pose.popPose();
        draw(close, view);
    }

    private static void draw(VertexBuffer mesh, Matrix4f view) {
        RenderType type = RenderType.cutoutMipped();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        type.setupRenderState();
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return;
            // No fog: the game's fog is for its own loaded world.
            RenderSystem.setShaderFogStart(1.0e7F);
            RenderSystem.setShaderFogEnd(2.0e7F);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            mesh.bind();
            mesh.drawWithShader(view, RenderSystem.getProjectionMatrix(), shader);
            VertexBuffer.unbind();
        } catch (RuntimeException failure) {
            broken = true;
            Microcosm.LOGGER.warn("The normal world cannot be drawn from below; leaving it out", failure);
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            type.clearRenderState();
        }
    }

    /** Whether the normal world is kept, for tests. */
    public static boolean kept() { return kept && scenery != null; }
}
