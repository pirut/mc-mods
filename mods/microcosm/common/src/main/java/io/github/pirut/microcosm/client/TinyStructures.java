package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.FieldLanternBlock;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayFIFOQueue;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

/** Face-connected miniature blocks move as one, even across the edges of a normal block. Client thread. */
final class TinyStructures {
    private static final Direction[] SIDES = Direction.values();
    final Long2ObjectOpenHashMap<Model> models = new Long2ObjectOpenHashMap<>();

    static final class Model {
        final long pos;
        final Int2ObjectOpenHashMap<BlockState> blocks;
        private final TinySurface surface = new TinySurface();
        private final Int2ObjectOpenHashMap<Base> bases = new Int2ObjectOpenHashMap<>();

        Model(long pos, int expected) {
            this.pos = pos;
            blocks = new Int2ObjectOpenHashMap<>(expected);
        }

        void discard() {
            for (Base base : bases.values()) base.model = null;
        }
    }

    // The lowest placed block supplies the ground sample. Local keys sort by Y first, then Z
    // and X. Break ties across spaces so the result is independent of packet and drawing order.
    private static final class Base {
        Model model;
        int place;

        void include(Model next, int local) {
            int layer = model == null ? -1 : Integer.compare(BlockPos.getY(next.pos), BlockPos.getY(model.pos));
            if (layer < 0 || layer == 0 && (local < place || local == place && next.pos < model.pos)) {
                model = next;
                place = local;
            }
            next.bases.put(local, this);
        }

        double sink(@Nullable MicroTerrain terrain, double rise) {
            long pos = model.pos;
            return model.surface.columnSink(terrain, BlockPos.getX(pos), BlockPos.getY(pos), BlockPos.getZ(pos), place, rise);
        }
    }

    // One iterative flood at a time. A giant connected build can span many payloads, so resume
    // next frame instead of walking the entire neighbourhood in one render.
    private final ObjectArrayFIFOQueue<Model> spaces = new ObjectArrayFIFOQueue<>();
    private final IntArrayFIFOQueue places = new IntArrayFIFOQueue();
    private Base pending;
    private int left;

    void clear() {
        models.clear();
        spaces.clear();
        places.clear();
        pending = null;
    }

    void beginFrame() {
        left = Builds.MOST;
        if (pending != null) finish();
    }

    // Standing lanterns touch their support, but leave a gap to the wall beside them.
    private static int connections(@Nullable BlockState state) {
        if (state == null || state.getRenderShape() != RenderShape.MODEL) return 0;
        return state.getBlock() instanceof FieldLanternBlock || state.getBlock() instanceof LanternBlock ? 2 : 6;
    }

    void change(Model model, int local, @Nullable BlockState state) {
        BlockState old = state == null ? model.blocks.remove(local) : model.blocks.put(local, state);
        int before = connections(old), after = connections(state);
        if (before == after) return;
        if (before != 0) {
            Base base = model.bases.remove(local);
            if (base != null) base.model = null;
        }
        if (after == 0) return;
        // Receiving a whole space usually needs no neighbour lookups until its first draw.
        int x = local & 127, y = local >> 14, z = local >> 7 & 127;
        if (model.bases.isEmpty() && x > 0 && x < 127 && y > 0 && y < 127 && z > 0 && z < 127) return;
        neighbours(model, local, null);
    }

    private void enqueue(Model model, int local, Base base) {
        base.include(model, local);
        spaces.enqueue(model);
        places.enqueue(local);
    }

    private static final Base UNSEEN = new Base();

    // On placement, extend a known build immediately. A join between two different builds or
    // a split invalidates only the affected labels. Revisit them when they're next drawn.
    private void neighbours(Model model, int local, @Nullable Base flood) {
        int sides = connections(model.blocks.get(local));
        Base adjacent = null;
        for (Direction side : SIDES) {
            int x = (local & 127) + side.getStepX(), y = (local >> 14) + side.getStepY(), z = (local >> 7 & 127) + side.getStepZ();
            Model other = model;
            if (((x | y | z) & ~127) != 0) {
                int by = BlockPos.getY(model.pos) + (y >> 7);
                if (by < MicroSpace.PLACE_MIN_Y || by > MicroSpace.PLACE_MAX_Y) continue;
                other = models.get(BlockPos.offset(model.pos, x >> 7, y >> 7, z >> 7));
                if (other == null) continue;
            }
            int place = Builds.local(x & 127, y & 127, z & 127);
            int links = connections(other.blocks.get(place));
            if (links == 0 || side.getStepY() == 0 && (sides == 2 || links == 2)) continue;
            Base base = other.bases.get(place);
            if (flood != null) {
                if (base != flood) enqueue(other, place, flood);
                continue;
            }
            if (base == null) base = UNSEEN;
            if (adjacent == null) adjacent = base;
            if (base != adjacent || base == pending) {
                adjacent.model = null;
                base.model = null;
            }
        }
        if (adjacent != null && adjacent.model != null) adjacent.include(model, local);
    }

    private void finish() {
        if (pending.model == null) {
            spaces.clear();
            places.clear();
        }
        while (!spaces.isEmpty() && left > 0) {
            left--;
            neighbours(spaces.dequeue(), places.dequeueInt(), pending);
        }
        if (spaces.isEmpty()) pending = null;
    }

    /** Use the model already drawn beneath a visitor's feet. Grass and empty spaces have no label. */
    double support(MicroTerrain terrain, double x, double y, double z, double rise) {
        int iy = (int) Math.ceil(y * MicroSpace.SCALE) - 1;
        int by = iy >> MicroSpace.SHIFT;
        if (by < MicroSpace.PLACE_MIN_Y || by > MicroSpace.PLACE_MAX_Y) return Double.NaN;
        Model model = models.get(BlockPos.asLong((int) Math.floor(x), by, (int) Math.floor(z)));
        if (model == null) return Double.NaN;
        int local = Builds.local(MicroSpace.small(x) & 127, iy & 127, MicroSpace.small(z) & 127);
        Base base = model.bases.get(local);
        return base == null || base.model == null || base == pending ? Double.NaN : base.sink(terrain, rise);
    }

    /** Defer an unfinished build until every block can be drawn at the same offset. */
    double sink(Model model, int local, @Nullable MicroTerrain terrain, double rise) {
        Base base = model.bases.get(local);
        if (base == null || base.model == null) {
            if (left == 0) return Double.NaN;
            pending = new Base();
            enqueue(model, local, pending);
            finish();
            base = model.bases.get(local);
        }
        return base == pending ? Double.NaN : base.sink(terrain, rise);
    }
}
