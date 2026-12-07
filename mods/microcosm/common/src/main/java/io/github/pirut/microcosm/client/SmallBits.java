package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Bits of a small block flying off as it is hit and broken: little cubes of the block itself, thrown, tumbling and
 * landing on the small world's ground. Drawn here with the small world rather than by the game's particles, which a
 * camera this small does not show.
 */
public final class SmallBits {
    private SmallBits() {}

    private static final double SIZE = 1.0 / MicroSpace.SCALE;
    /** Most bits at once: a broken block throws 16. */
    private static final int MOST = 400;
    /** How many bits have been made, for tests. */
    public static int made;

    private static final List<Bit> BITS = new ArrayList<>();
    private static ClientLevel world;

    /** One bit, in small blocks of the small world (world units times 128). */
    private static final class Bit {
        final BlockState state;
        final float size, spinX, spinY;
        double x, y, z, ox, oy, oz, xd, yd, zd;
        int age;
        final int life;
        boolean landed;

        Bit(BlockState state, double x, double y, double z, double xd, double yd, double zd, float size, RandomSource random) {
            this.state = state;
            this.x = this.ox = x;
            this.y = this.oy = y;
            this.z = this.oz = z;
            this.xd = xd;
            this.yd = yd;
            this.zd = zd;
            this.size = size;
            this.spinX = random.nextFloat() * 360;
            this.spinY = random.nextFloat() * 360;
            this.life = 20 + random.nextInt(25);
        }
    }

    private static void add(Bit bit) {
        if (BITS.size() >= MOST) BITS.remove(0);
        BITS.add(bit);
        made++;
    }

    /** A bit or two off the face of a small block being hit. */
    public static void hit(BlockState state, int ix, int iy, int iz) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || state.getRenderShape() != RenderShape.MODEL) return;
        world = mc.level;
        RandomSource random = mc.level.random;
        add(new Bit(state, ix + 0.15 + random.nextDouble() * 0.7, iy + 1.02, iz + 0.15 + random.nextDouble() * 0.7,
                (random.nextDouble() - 0.5) * 0.08, 0.06 + random.nextDouble() * 0.06, (random.nextDouble() - 0.5) * 0.08, 0.10F + random.nextFloat() * 0.05F, random));
    }

    /** The bits of a broken small block, thrown out as the game throws them off a broken block. */
    public static void broke(BlockState state, int ix, int iy, int iz) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || state.isAir() || state.getRenderShape() != RenderShape.MODEL) return;
        world = mc.level;
        RandomSource random = mc.level.random;
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
            double dx = (i + 0.5) / 4, dz = (j + 0.5) / 4, dy = 0.3 + random.nextDouble() * 0.5;
            add(new Bit(state, ix + dx, iy + dy, iz + dz, (dx - 0.5) * 0.25 + (random.nextDouble() - 0.5) * 0.05, 0.08 + random.nextDouble() * 0.1,
                    (dz - 0.5) * 0.25 + (random.nextDouble() - 0.5) * 0.05, 0.12F + random.nextFloat() * 0.08F, random));
        }
    }

    /** Run once a client tick: the bits fly, fall and settle on the small ground (at the game's own pace, in small blocks). */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (BITS.isEmpty()) return;
        if (mc.level == null || mc.level != world) {
            BITS.clear();
            return;
        }
        if (mc.isPaused()) return;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        for (Iterator<Bit> it = BITS.iterator(); it.hasNext();) {
            Bit bit = it.next();
            bit.ox = bit.x;
            bit.oy = bit.y;
            bit.oz = bit.z;
            if (++bit.age > bit.life || terrain == null) {
                it.remove();
                continue;
            }
            if (bit.landed) continue;
            bit.yd -= 0.04;
            double nx = bit.x + bit.xd, ny = bit.y + bit.yd, nz = bit.z + bit.zd;
            if (InPlace.solid(mc.level, terrain, Mth.floor(nx), Mth.floor(ny), Mth.floor(nz))) {
                if (!InPlace.solid(mc.level, terrain, Mth.floor(nx), Mth.floor(bit.y), Mth.floor(nz)) && bit.yd < 0) {
                    // Lands: lies on the top of the small block under it.
                    bit.x = nx;
                    bit.z = nz;
                    bit.y = Mth.floor(ny) + 1 + bit.size / 2;
                    bit.landed = true;
                } else {
                    bit.xd *= -0.3;
                    bit.zd *= -0.3;
                }
                continue;
            }
            bit.x = nx;
            bit.y = ny;
            bit.z = nz;
            bit.xd *= 0.98;
            bit.yd *= 0.98;
            bit.zd *= 0.98;
        }
    }

    /** Draws the bits. Says whether anything was drawn. */
    static boolean render(PoseStack pose, Vec3 eye, MultiBufferSource buffers, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (BITS.isEmpty() || mc.level == null || mc.level != world) return false;
        var blocks = mc.getBlockRenderer();
        for (Bit bit : BITS) {
            double x = Mth.lerp(partialTick, bit.ox, bit.x) * SIZE, y = Mth.lerp(partialTick, bit.oy, bit.y) * SIZE, z = Mth.lerp(partialTick, bit.oz, bit.z) * SIZE;
            float shrink = bit.age > bit.life - 6 ? (bit.life - bit.age + 1) / 7.0F : 1.0F;
            float size = (float) (bit.size * shrink * SIZE);
            float spin = bit.landed ? 0 : (bit.age + partialTick) * 25;
            pose.pushPose();
            pose.translate(x - eye.x, y - eye.y, z - eye.z);
            pose.mulPose(Axis.YP.rotationDegrees(bit.spinY + spin));
            pose.mulPose(Axis.XP.rotationDegrees(bit.spinX + spin * 0.7F));
            pose.scale(size, size, size);
            pose.translate(-0.5, -0.5, -0.5);
            try {
                blocks.renderSingleBlock(bit.state, pose, buffers, LevelRenderer.getLightColor(mc.level, BlockPos.containing(x, y, z)), OverlayTexture.NO_OVERLAY);
            } catch (RuntimeException ignored) {
                // A block whose model cannot be drawn this way is left out.
            }
            pose.popPose();
        }
        return true;
    }
}
