package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.core.PoleGraph;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.logistics.ArmBlockEntity;
import io.github.pirut.clamorworks.logistics.PostBlock;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.logistics.PostKind;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.PowerNode;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * With a power pole in hand: the ground it would power from where the crosshair points, the wires it would string, the ground the poles
 * around power now, and the machines that have none. Worked out a few times a second, and only then; a frame just draws it.
 */
public final class PoleRange {
    private static final int NEW = 0x8FC8FF, ON = 0xFFD070, OFF = 0x8C949C, LACKS = 0xFF7A4A;
    /** How strong the tint is: of the new pole, and of those that stand. */
    private static final int STRONG = 0x70000000, FAINT = 0x38000000, LINE = 0xFF000000;
    /** Ticks between two looks at the crosshair, and at everything else. */
    private static final int AIM = 3, LOOK = 20;
    /** Chunks around the player that are searched, and blocks around them in which the ground is tinted and machines are marked. */
    private static final int CHUNKS = 4, NEAR = 32;
    private static final double FAR_AIM = 16;

    /** A pole, or the one that isn't there yet. */
    private static final class Seen implements PoleGraph.Pole {
        final BlockPos pos;
        final PostKind kind;
        @Nullable
        final PostBlockEntity be;
        Object net;

        Seen(BlockPos pos, PostKind kind, @Nullable PostBlockEntity be) {
            this.pos = pos;
            this.kind = kind;
            this.be = be;
        }

        boolean covers(Needs m) {
            return PoleGraph.covers(pos.getX(), pos.getY(), pos.getZ(), kind.supply, m.pos.getX(), m.pos.getY(), m.pos.getZ(), m.radius, m.height);
        }

        Vec3 top() {
            return new Vec3(pos.getX() + 0.5, pos.getY() + kind.height - 0.35, pos.getZ() + 0.5);
        }

        @Override
        public int poleX() {
            return pos.getX();
        }

        @Override
        public int poleY() {
            return pos.getY();
        }

        @Override
        public int poleZ() {
            return pos.getZ();
        }

        @Override
        public int reach() {
            return kind.reach;
        }

        @Override
        public int wireCount() {
            return be == null ? 0 : be.wireCount();
        }

        @Override
        public boolean wiredTo(PoleGraph.Pole other) {
            return be != null && other instanceof Seen s && s.be != null && be.wiredTo(s.be);
        }

        /** A new pole has no such past: see {@link PostBlockEntity}. */
        @Override
        public boolean cutFrom(PoleGraph.Pole other) {
            return false;
        }

        @Override
        public boolean tiedTo(PoleGraph.Pole other) {
            return false;
        }

        @Override
        public boolean conducts() {
            return be == null || !be.off();
        }

        @Override
        public Object net() {
            return net;
        }
    }

    /** A machine that runs on power or makes some. */
    private record Needs(BlockPos pos, int radius, int height) {}

    /** A strip of tinted ground, one block wide. */
    private record Strip(int x0, int x1, int z, double y, int color) {}

    private record Mark(AABB box, int color) {}

    private final List<Seen> poles = new ArrayList<>();
    private final List<Needs> machines = new ArrayList<>();
    private final List<Strip> ground = new ArrayList<>();
    private final List<Mark> marks = new ArrayList<>();
    private final List<Vec3> wires = new ArrayList<>();
    private Level level;
    private BlockPos placing;
    private PostKind kind;
    private int age;
    /** The player's height: {@code taken} counts sixteenths of a block from there. */
    private int middle;

    private void clear() {
        poles.clear();
        machines.clear();
        ground.clear();
        marks.clear();
        wires.clear();
        placing = null;
        kind = null;
    }

    public void tick() {
        LocalPlayer p = Minecraft.getInstance().player;
        PostKind now = p == null ? null : held(p);
        if (now == null || p.level() != level) {
            if (kind != null) clear();
            level = p == null ? null : p.level();
            if (now == null) return;
        }
        boolean fresh = now != kind || age % LOOK == 0, aim = fresh || age % AIM == 0;
        age++;
        if (!aim) return;
        kind = now;
        BlockPos at = aimed(p);
        if (!fresh && (at == null ? placing == null : at.equals(placing))) return;
        placing = at;
        if (fresh) look(p.blockPosition());
        work(p.blockPosition());
    }

    @Nullable
    private static PostKind held(LocalPlayer p) {
        for (ItemStack s : List.of(p.getMainHandItem(), p.getOffhandItem())) if (s.getItem() instanceof BlockItem b && b.getBlock() instanceof PostBlock post) return post.kind;
        return null;
    }

    /** Where a pole would stand, or null if it can't. */
    @Nullable
    private BlockPos aimed(LocalPlayer p) {
        HitResult hit = p.pick(FAR_AIM, 1, false);
        if (!(hit instanceof BlockHitResult b) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos at = level.getBlockState(b.getBlockPos()).canBeReplaced() ? b.getBlockPos() : b.getBlockPos().relative(b.getDirection());
        if (b.getDirection() == Direction.DOWN) at = at.below(kind.height - 1);
        return BigBlock.fits(level, at, 0, kind.height) ? at.immutable() : null;
    }

    private void look(BlockPos me) {
        poles.clear();
        machines.clear();
        Map<BlockPos, Seen> byPos = new HashMap<>();
        int cx = me.getX() >> 4, cz = me.getZ() >> 4;
        for (int x = cx - CHUNKS; x <= cx + CHUNKS; x++) {
            for (int z = cz - CHUNKS; z <= cz + CHUNKS; z++) {
                for (BlockEntity be : Chunks.things(level, x, z, me.getY(), Chunks.ALL)) {
                    if (be instanceof PostBlockEntity post) {
                        Seen s = new Seen(post.getBlockPos(), post.kind(), post);
                        poles.add(s);
                        byPos.put(s.pos, s);
                    } else if (be instanceof PowerNode && near(me, be.getBlockPos(), 0) && wants(be)) {
                        BigBlock big = be.getBlockState().getBlock() instanceof BigBlock b ? b : null;
                        machines.add(new Needs(be.getBlockPos(), big == null ? 0 : big.footRadius(), big == null ? 1 : big.footHeight()));
                    }
                }
            }
        }
        for (List<Seen> net : PoleGraph.nets(poles, s -> {
            List<Seen> ends = new ArrayList<>();
            for (int i = 0; i < s.be.wireCount(); i++) {
                Seen other = byPos.get(s.be.wire(i));
                if (other != null) ends.add(other);
            }
            return ends;
        })) for (Seen s : net) s.net = net;
    }

    private static boolean near(BlockPos me, BlockPos pos, int more) {
        return Math.abs(pos.getX() - me.getX()) <= NEAR + more && Math.abs(pos.getZ() - me.getZ()) <= NEAR + more && Math.abs(pos.getY() - me.getY()) <= NEAR + more;
    }

    /** Whether it has anything to do with power: some machines and one arm don't. */
    private static boolean wants(BlockEntity be) {
        if (be instanceof ArmBlockEntity arm) return !arm.kind().burns();
        return !(be instanceof MachineBlockEntity m) || m.spec().powerUse() > 0 || m.spec().powerMake() > 0 || m.spec().store() > 0;
    }

    private void work(BlockPos me) {
        ground.clear();
        marks.clear();
        wires.clear();
        Seen mine = placing == null ? null : new Seen(placing, kind, null);
        LongOpenHashSet taken = new LongOpenHashSet();
        middle = me.getY();
        if (mine != null) {
            tint(mine, taken, NEW | STRONG);
            for (Seen s : PoleGraph.string(mine, poles)) {
                wires.add(mine.top());
                wires.add(s.top());
            }
        }
        for (Seen s : poles) if (s.conducts() && near(me, s.pos, s.kind.supply)) tint(s, taken, ON | FAINT);
        for (Seen s : poles) if (!s.conducts() && near(me, s.pos, s.kind.supply)) tint(s, taken, OFF | FAINT);
        next:
        for (Needs m : machines) {
            for (Seen s : poles) if (s.conducts() && s.covers(m)) continue next;
            marks.add(new Mark(BigBlock.box(m.pos, m.radius, m.height).inflate(0.03), (mine != null && mine.covers(m) ? NEW : LACKS) | LINE));
        }
    }

    /** The ground in a pole's square, as far as no other has tinted it. */
    private void tint(Seen s, LongOpenHashSet taken, int color) {
        int r = s.kind.supply;
        for (int z = s.pos.getZ() - r; z <= s.pos.getZ() + r; z++) {
            int from = 0, to = 0;
            double y = Double.NaN;
            for (int x = s.pos.getX() - r; x <= s.pos.getX() + r + 1; x++) {
                double here = x <= s.pos.getX() + r ? surface(x, s.pos.getY(), z, r) : Double.NaN;
                if (!Double.isNaN(here) && !taken.add(Spots.key(x, Mth.floor((here - middle) * 16), z))) here = Double.NaN;
                if (here == y) {
                    to = x + 1;
                    continue;
                }
                if (!Double.isNaN(y)) ground.add(new Strip(from, to, z, y, color));
                from = x;
                to = x + 1;
                y = here;
            }
        }
    }

    /** The top of what one would stand on there, or of the lava or water one would look at, near a height; NaN if there is nothing within reach up or down. */
    private double surface(int x, int y, int z, int reach) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, y, z);
        VoxelShape here = level.getBlockState(at).getCollisionShape(level, at);
        if (here.isEmpty()) {
            boolean dry = level.getFluidState(at).isEmpty();
            for (int i = 1; i <= reach + 1; i++) {
                at.setY(y - i);
                FluidState fluid = level.getFluidState(at);
                if (dry && !fluid.isEmpty()) return at.getY() + fluid.getHeight(level, at);
                here = level.getBlockState(at).getCollisionShape(level, at);
                if (!here.isEmpty()) return at.getY() + here.max(Direction.Axis.Y);
            }
            return Double.NaN;
        }
        for (int i = 1; i <= reach + 1; i++) {
            at.setY(y + i);
            VoxelShape above = level.getBlockState(at).getCollisionShape(level, at);
            if (above.isEmpty()) return y + i - 1 + here.max(Direction.Axis.Y);
            here = above;
        }
        return Double.NaN;
    }

    public void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        if (kind == null) return;
        Vec3 eye = camera.getPosition();
        if (!ground.isEmpty()) {
            VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
            Matrix4f m = ps.last().pose();
            for (Strip s : ground) {
                // Further off a little higher, or it flickers on the ground
                double away = Math.abs(s.x0 - eye.x) + Math.abs(s.z - eye.z);
                float x0 = (float) (s.x0 - eye.x), x1 = (float) (s.x1 - eye.x), y = (float) (s.y - eye.y + 0.015 + away * 0.0008), z0 = (float) (s.z - eye.z), z1 = z0 + 1;
                out.addVertex(m, x0, y, z0).setColor(s.color);
                out.addVertex(m, x0, y, z1).setColor(s.color);
                out.addVertex(m, x1, y, z1).setColor(s.color);
                out.addVertex(m, x1, y, z0).setColor(s.color);
            }
        }
        if (marks.isEmpty() && wires.isEmpty()) return;
        VertexConsumer out = buffers.getBuffer(RenderType.lines());
        for (Mark k : marks) {
            AABB b = k.box;
            LevelRenderer.renderLineBox(ps, out, b.minX - eye.x, b.minY - eye.y, b.minZ - eye.z, b.maxX - eye.x, b.maxY - eye.y, b.maxZ - eye.z,
                    (k.color >> 16 & 255) / 255f, (k.color >> 8 & 255) / 255f, (k.color & 255) / 255f, 1);
        }
        PoseStack.Pose pose = ps.last();
        for (int i = 0; i < wires.size(); i += 2) {
            Vec3 a = wires.get(i).subtract(eye), b = wires.get(i + 1).subtract(eye), n = b.subtract(a).normalize();
            for (Vec3 v : new Vec3[] {a, b}) {
                out.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(NEW | LINE).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
            }
        }
    }
}
