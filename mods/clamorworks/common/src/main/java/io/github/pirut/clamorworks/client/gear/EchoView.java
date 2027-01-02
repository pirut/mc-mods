package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.gear.EchoSight;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Sight through rock, for some seconds after a strike of the tuning fork: the sound runs outwards, and what it meets lights up. All of it is land and
 * creatures that this client knows already; the server only says when.
 */
final class EchoView {
    private static final int SKARN = 0x8FF0DF, GUARD = 0xE8A25A, NEST = 0xE05AD0;
    /** Blocks the sound runs in a tick. */
    private static final double RUNS = 1.6;
    /** Pieces of 16 blocks looked through in a tick, and the most blocks that are shown. */
    private static final int PIECES = 6, MOST = 1500;

    private static int age = 10_000;
    private static Level level;
    private static BlockPos from = BlockPos.ZERO;
    private static final List<int[]> TO_DO = new ArrayList<>();
    /** What was found, and its colour. */
    private static final Map<BlockPos, Integer> LODES = new HashMap<>();
    private static final List<BlockPos> NESTS = new ArrayList<>();

    static void strike() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        level = mc.level;
        from = mc.player.blockPosition();
        age = 0;
        LODES.clear();
        NESTS.clear();
        TO_DO.clear();
        int r = EchoSight.SEES / 16 + 1, x = from.getX() >> 4, y = from.getY() >> 4, z = from.getZ() >> 4;
        for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) for (int c = -r; c <= r; c++) if (a * a + b * b + c * c <= r * r + 2) TO_DO.add(new int[]{x + a, y + b, z + c});
        // The nearest last: they are taken from the end
        TO_DO.sort((p, q) -> Double.compare(far(q), far(p)));
    }

    private static double far(int[] piece) {
        double x = piece[0] * 16 + 8 - from.getX(), y = piece[1] * 16 + 8 - from.getY(), z = piece[2] * 16 + 8 - from.getZ();
        return x * x + y * y + z * z;
    }

    static void tick() {
        if (age > EchoSight.LASTS) {
            if (!LODES.isEmpty() || level != null) {
                LODES.clear();
                NESTS.clear();
                TO_DO.clear();
                level = null;
            }
            return;
        }
        age++;
        if (Minecraft.getInstance().level != level) {
            age = 10_000;
            return;
        }
        // Those without a lode in them cost next to nothing
        for (int looked = 0; looked < PIECES && !TO_DO.isEmpty(); ) if (look(TO_DO.remove(TO_DO.size() - 1))) looked++;
    }

    private static boolean wanted(BlockState s) {
        return s.getBlock() instanceof LodeBlock || s.getBlock() instanceof SeepBlock || s.getBlock() instanceof GeodeBlock;
    }

    /** One piece of 16 x 16 x 16. True if it had to be gone through block by block. */
    private static boolean look(int[] piece) {
        LevelChunkSection section = null;
        if (!Lands.cubic(level)) {
            LevelChunk chunk = Chunks.now(level, piece[0], piece[2]);
            int i = chunk == null ? -1 : chunk.getSectionIndexFromSectionY(piece[1]);
            if (chunk == null || i < 0 || i >= chunk.getSections().length) return false;
            section = chunk.getSections()[i];
            if (section.hasOnlyAir() || !section.maybeHas(EchoView::wanted)) return false;
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, y = i >> 8, z = i >> 4 & 15;
            p.set(piece[0] * 16 + x, piece[1] * 16 + y, piece[2] * 16 + z);
            BlockState s = section != null ? section.getBlockState(x, y, z) : Chunks.state(level, p);
            if (s == null || !wanted(s) || p.distSqr(from) > EchoSight.SEES * EchoSight.SEES) continue;
            if (s.getBlock() instanceof GeodeBlock) NESTS.add(p.immutable());
            else if (LODES.size() < MOST) LODES.put(p.immutable(), colour(s.getBlock()));
        }
        return true;
    }

    private static int colour(Block b) {
        return switch (BuiltInRegistries.BLOCK.getKey(b).getPath()) {
            case "lode_iron" -> 0xE0B090;
            case "lode_copper" -> 0xE8804E;
            case "lode_coal" -> 0x707078;
            case "lode_stone" -> 0xA8A8A8;
            case "lode_ember" -> 0xFF6A2A;
            case "lode_quartz" -> 0xFFF4EA;
            case "lode_glow" -> 0xFFD860;
            case "lode_ancient" -> 0xB07850;
            case "seep" -> 0x6A58A8;
            default -> SKARN;
        };
    }

    /** {@link io.github.pirut.clamorworks.client.WorldDraw.Painter} */
    static void paint(PoseStack ps, MultiBufferSource buf, Camera camera, float partial) {
        if (age > EchoSight.LASTS || level == null || Minecraft.getInstance().level != level) return;
        float now = age + partial, left = Mth.clamp((EchoSight.LASTS - now) / 30, 0, 1);
        double reached = now * RUNS;
        Vec3 cam = camera.getPosition();
        VertexConsumer out = buf.getBuffer(RenderType.textBackgroundSeeThrough());
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = ps.last().pose();
        for (Map.Entry<BlockPos, Integer> e : LODES.entrySet()) {
            BlockPos p = e.getKey();
            float k = glow(reached - Math.sqrt(p.distSqr(from))) * left;
            if (k <= 0.01f) continue;
            // Only the outside of a lode, and of that only what looks this way
            for (Direction d : Direction.values()) {
                if (LODES.containsKey(p.relative(d))) continue;
                face(out, m, p, d, cam, e.getValue(), 0.34f * k);
            }
        }
        for (BlockPos p : NESTS) {
            float k = glow(reached - Math.sqrt(p.distSqr(from))) * left;
            if (k > 0.01f) box(out, m, BigBlock.box(p, 1, 2), cam, NEST, k);
        }
        for (Entity e : Minecraft.getInstance().level.entitiesForRendering()) {
            if (!(e instanceof SkarnEntity s) || !s.isAlive()) continue;
            double far = Math.sqrt(e.distanceToSqr(Vec3.atCenterOf(from)));
            if (far > EchoSight.SEES) continue;
            float k = glow(reached - far) * left;
            if (k > 0.01f) box(out, m, e.getBoundingBox().move(e.getPosition(partial).subtract(e.position())), cam, e instanceof SkarnEntity stone && stone.tuned() ? GUARD : SKARN, k);
        }
        ps.popPose();
    }

    /** What the sound has just reached flares up. {@code past}: how far beyond it the sound is. */
    private static float glow(double past) {
        return past < 0 ? 0 : (float) (0.75 + 0.6 * Math.max(0, 1 - past / 10));
    }

    private static void face(VertexConsumer out, Matrix4f m, BlockPos p, Direction d, Vec3 cam, int rgb, float alpha) {
        double x = p.getX() + 0.5 + d.getStepX() * 0.5, y = p.getY() + 0.5 + d.getStepY() * 0.5, z = p.getZ() + 0.5 + d.getStepZ() * 0.5;
        if ((cam.x - x) * d.getStepX() + (cam.y - y) * d.getStepY() + (cam.z - z) * d.getStepZ() <= 0) return;
        Vec3 c = new Vec3(x, y, z), u = d.getAxis() == Direction.Axis.X ? new Vec3(0, 0, 0.5) : new Vec3(0.5, 0, 0), v = d.getAxis() == Direction.Axis.Y ? new Vec3(0, 0, 0.5) : new Vec3(0, 0.5, 0);
        quad(out, m, c.subtract(u).subtract(v), c.add(u).subtract(v), c.add(u).add(v), c.subtract(u).add(v), cam, rgb, alpha);
    }

    /** The edges of a box, about a finger wide and never thinner than one can see. */
    private static void box(VertexConsumer out, Matrix4f m, AABB b, Vec3 cam, int rgb, float alpha) {
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 0; i < 4; i++) {
                boolean p = (i & 1) != 0, q = (i & 2) != 0;
                Vec3 a = switch (axis) {
                    case 0 -> new Vec3(b.minX, p ? b.maxY : b.minY, q ? b.maxZ : b.minZ);
                    case 1 -> new Vec3(p ? b.maxX : b.minX, b.minY, q ? b.maxZ : b.minZ);
                    default -> new Vec3(p ? b.maxX : b.minX, q ? b.maxY : b.minY, b.minZ);
                };
                Vec3 to = a.add(axis == 0 ? b.getXsize() : 0, axis == 1 ? b.getYsize() : 0, axis == 2 ? b.getZsize() : 0);
                Vec3 side = to.subtract(a).cross(cam.subtract(a));
                if (side.lengthSqr() < 1e-9) continue;
                side = side.normalize().scale(0.02 + cam.distanceTo(a) * 0.0016);
                quad(out, m, a.subtract(side), to.subtract(side), to.add(side), a.add(side), cam, rgb, alpha * 0.9f);
            }
        }
    }

    /** Turned so that the camera sees its front, whichever way round its corners were given. */
    private static void quad(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 cam, int rgb, float alpha) {
        int color = (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | rgb;
        boolean front = b.subtract(a).cross(c.subtract(a)).dot(cam.subtract(a)) > 0;
        for (Vec3 p : front ? new Vec3[]{a, b, c, d} : new Vec3[]{d, c, b, a}) out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(color).setLight(LightTexture.FULL_BRIGHT);
    }

    private EchoView() {}
}
