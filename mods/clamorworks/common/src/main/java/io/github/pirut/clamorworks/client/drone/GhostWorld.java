package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.drone.ChunkFeed;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.clamorworks.plan.Parts;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Everything planned near the player, as the server told: ghosts, drawn section by section, and the marks on blocks to be taken down or changed. */
final class GhostWorld {
    private static final double VIEW = 80, ODD_VIEW = 40, MARK_VIEW = 48;
    private static final int ODD_MOST = 160, MARKS_MOST = 900;
    /** Sections built anew in one frame. */
    private static final int PER_FRAME = 3;
    private static final int DOWN = 0xFFD0563A, UP = 0xFF6FB093;

    final ChunkFeed.Mirror ghosts = new ChunkFeed.Mirror(), marks = new ChunkFeed.Mirror();
    private final Map<Long, GhostMesh> sections = new LinkedHashMap<>();
    private final Set<Long> dirty = new LinkedHashSet<>();

    GhostWorld() {
        ghosts.onChange((chunk, section) -> {
            int cx = ChunkPos.getX(chunk), cz = ChunkPos.getZ(chunk);
            if (section != ChunkFeed.Mirror.ALL) {
                // And its neighbours, whose faces this one may have hidden
                for (int d = -1; d <= 1; d++) {
                    long key = SectionPos.asLong(cx, section + d, cz);
                    if (d == 0 || sections.containsKey(key)) dirty.add(key);
                }
                return;
            }
            for (long key : sections.keySet()) if (SectionPos.x(key) == cx && SectionPos.z(key) == cz) dirty.add(key);
            Int2IntLinkedOpenHashMap now = ghosts.chunks().get(chunk);
            if (now != null) for (int p : now.keySet()) dirty.add(SectionPos.asLong(cx, ChunkFeed.unpackY(p) >> 4, cz));
        });
    }

    void clear() {
        ghosts.clear();
        marks.clear();
        sections.clear();
        dirty.clear();
    }

    /** The state planned at a place, or null. */
    @Nullable
    BlockState at(BlockPos pos) {
        int id = ghosts.get(pos);
        return id == 0 ? null : Block.stateById(id);
    }

    /** Where the planned block is that would take up a place: there, or beside it if it is two blocks big or a big machine. Null for none. */
    @Nullable
    private BlockPos owner(BlockPos pos) {
        if (ghosts.get(pos) != 0) return pos.immutable();
        for (Direction d : Direction.values()) {
            BlockPos p = pos.relative(d);
            BlockState s = at(p);
            if (s != null && pos.equals(Parts.second(s, p))) return p;
        }
        for (int y = 0; y < 6; y++) {
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    int id = ghosts.get(pos.getX() + x, pos.getY() - y, pos.getZ() + z);
                    if (id == 0 || !(Block.stateById(id).getBlock() instanceof BigBlock big)) continue;
                    if (Math.max(Math.abs(x), Math.abs(z)) <= big.footRadius() && y < big.footHeight()) return pos.offset(x, -y, z);
                }
            }
        }
        return null;
    }

    /** The first planned block somebody looks at, as far as what they really see; null for none. One they stand in doesn't count. */
    @Nullable
    BlockPos seen(Vec3 eye, HitResult hit) {
        if (ghosts.isEmpty()) return null;
        BlockPos in = owner(BlockPos.containing(eye));
        BlockPos found = BlockGetter.traverseBlocks(eye, hit.getLocation(), in, (not, at) -> {
            BlockPos p = owner(at);
            return p == null || p.equals(not) ? null : p;
        }, not -> null);
        if (found != null || hit.getType() != HitResult.Type.BLOCK) return found;
        BlockPos last = owner(((BlockHitResult) hit).getBlockPos());
        return last == null || last.equals(in) ? null : last;
    }

    private void build(ClientLevel level, long key) {
        int x0 = SectionPos.x(key) * 16, y0 = SectionPos.y(key) * 16, z0 = SectionPos.z(key) * 16;
        GhostMesh.Maker m = new GhostMesh.Maker();
        boolean any = false;
        for (int y = y0; y < y0 + 16; y++) {
            for (int z = z0; z < z0 + 16; z++) {
                for (int x = x0; x < x0 + 16; x++) {
                    int id = ghosts.get(x, y, z);
                    if (id == 0) continue;
                    m.add(x, y, z, Block.stateById(id));
                    any = true;
                }
            }
        }
        if (any) sections.put(key, m.make(level, x0, y0, z0));
        else sections.remove(key);
    }

    void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Iterator<Long> next = dirty.iterator();
        for (int i = 0; i < PER_FRAME && next.hasNext(); i++) {
            long key = next.next();
            next.remove();
            build(level, key);
        }
        Vec3 eye = camera.getPosition(), look = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        int odd = 0;
        for (Map.Entry<Long, GhostMesh> e : sections.entrySet()) {
            double x = SectionPos.x(e.getKey()) * 16, y = SectionPos.y(e.getKey()) * 16, z = SectionPos.z(e.getKey()) * 16;
            double dx = x + 8 - eye.x, dy = y + 8 - eye.y, dz = z + 8 - eye.z;
            if (dx * dx + dy * dy + dz * dz > VIEW * VIEW || dx * look.x + dy * look.y + dz * look.z < -14) continue;
            ps.pushPose();
            ps.translate(x - eye.x, y - eye.y, z - eye.z);
            e.getValue().draw(ps, buffers, 0.55f, -1);
            ps.popPose();
            odd += odd(e.getValue(), 0, 0, 0, ps, buffers, eye, 0.55f, ODD_MOST - odd);
        }
        marks(level, ps, buffers, eye);
    }

    /** The blocks of a shape that need drawing one by one, if they are near. Returns how many that were. */
    static int odd(GhostMesh mesh, int ox, int oy, int oz, PoseStack ps, MultiBufferSource buffers, Vec3 eye, float alpha, int most) {
        int n = 0;
        for (GhostMesh.Odd o : mesh.odd) {
            if (n >= most) break;
            double dx = ox + o.x() - eye.x, dy = oy + o.y() - eye.y, dz = oz + o.z() - eye.z;
            if (dx * dx + dy * dy + dz * dz > ODD_VIEW * ODD_VIEW) continue;
            ps.pushPose();
            ps.translate(dx, dy, dz);
            GhostMesh.odd(o, ps, buffers, alpha);
            ps.popPose();
            n++;
        }
        return n;
    }

    private void marks(ClientLevel level, PoseStack ps, MultiBufferSource buffers, Vec3 eye) {
        if (marks.isEmpty()) return;
        // Sides first, edges after: the two kinds share no buffer, and switching back and forth would cost a draw each time
        for (int pass = 0; pass < 2; pass++) {
            int n = 0;
            for (Long2ObjectMap.Entry<Int2IntLinkedOpenHashMap> c : marks.chunks().long2ObjectEntrySet()) {
                int x0 = ChunkPos.getX(c.getLongKey()) * 16, z0 = ChunkPos.getZ(c.getLongKey()) * 16;
                if (Math.abs(x0 + 8 - eye.x) > MARK_VIEW + 8 || Math.abs(z0 + 8 - eye.z) > MARK_VIEW + 8) continue;
                for (Int2IntMap.Entry e : c.getValue().int2IntEntrySet()) {
                    if (n++ > MARKS_MOST) break;
                    int p = e.getIntKey(), x = x0 + ChunkFeed.unpackX(p), y = ChunkFeed.unpackY(p), z = z0 + ChunkFeed.unpackZ(p);
                    int color = e.getIntValue() == Ghosts.TAKE_DOWN ? DOWN : UP, r = 0, h = 1;
                    if (level.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof BigBlock big) {
                        r = big.footRadius();
                        h = big.footHeight();
                    }
                    double g = 0.01;
                    if (pass == 0) Boxed.sides(ps, buffers, eye, x - r - g, y - g, z - r - g, x + r + 1 + g, y + h + g, z + r + 1 + g, color & 0xFFFFFF | 0x40000000, true);
                    else Boxed.edges(ps, buffers, eye, x - r - g, y - g, z - r - g, x + r + 1 + g, y + h + g, z + r + 1 + g, color);
                }
            }
        }
    }
}
