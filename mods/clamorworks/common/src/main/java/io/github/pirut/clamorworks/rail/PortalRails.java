package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.rail.Portals;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Finds out which rails at nether portals go on at which on the other side, and tells the track. Two portals count as linked if each is the one a player
 * who walks into the other would come out of: the game's own rule, looked up the way the game does, only bit by bit, as its notes may have to come from the
 * disk. What is found stays as it is while either side isn't loaded, and is looked at again now and then while both are.
 *
 * <p>Everything starts from the side that is not the Nether: from a portal in the Nether the one above is looked for first. Where both are parts of one
 * level ({@link Lands#stacked}), the way goes on at another height of it.
 */
final class PortalRails {
    /** How far the game looks for the other portal, in blocks: in the Nether and elsewhere. */
    private static final int REACH_NETHER = 16, REACH = 128;
    /** The largest portal there can be. */
    private static final int LARGEST = 21;
    /** Ticks between two looks at a portal: if nothing was found, more each time; with a way through it; and if somebody asks because there is a rail without one. */
    private static final int AGAIN = 200, LONGEST = 6000, SETTLED = 2400, ASKED = 100;
    /** How long the land on the other side is waited for. */
    private static final int WAIT = 300;

    private final Railway rails;
    private final Map<Id, Portal> known = new LinkedHashMap<>();
    /** From portals in the Nether to those above they belong to, whose land then has to come first; and when each was last looked for. */
    private final List<Way> ways = new ArrayList<>();
    private final Map<Id, Long> asked = new HashMap<>();
    private long time;

    private record Id(RailWorld world, BlockPos pos) {}

    private record Way(RailWorld to, Search search, long until) {}

    /** The blocks inside the frame, counted from the lowest one in the north or west. */
    private record Shape(BlockPos corner, Direction.Axis axis, int width, int height) {
        Direction along() {
            return axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        }

        boolean has(BlockPos p) {
            int along = axis == Direction.Axis.X ? p.getX() - corner.getX() : p.getZ() - corner.getZ(), off = axis == Direction.Axis.X ? p.getZ() - corner.getZ() : p.getX() - corner.getX();
            int up = p.getY() - corner.getY();
            return off == 0 && along >= 0 && along < width && up >= 0 && up < height;
        }

        /** Where a rail before it lies. */
        BlockPos at(Portals.Rail r) {
            return corner.relative(along(), r.column()).above(r.height()).relative(face(r));
        }

        /** The side of the portal it is on. */
        Direction face(Portals.Rail r) {
            return axis == Direction.Axis.X ? r.face() == 0 ? Direction.NORTH : Direction.SOUTH : r.face() == 0 ? Direction.WEST : Direction.EAST;
        }
    }

    private static final class Portal {
        final RailWorld world;
        final Shape shape;
        long next, last = Long.MIN_VALUE / 2, waits = -1;
        int pause = AGAIN;
        /** The look that is under way: for the portal on the other side, then, once that is found and there, for the one that leads back to. */
        @Nullable
        Search there, back;

        Portal(RailWorld world, Shape shape) {
            this.world = world;
            this.shape = shape;
        }
    }

    PortalRails(Railway rails) {
        this.rails = rails;
    }

    // ------------------------------------------------------------------ what starts a look

    void tick(long time) {
        this.time = time;
        if (time % 20 == 0) {
            for (RailGraph.Cell c : List.copyOf(rails.net.graph.gates())) {
                RailWorld w = rails.world(c.w);
                BlockPos p = new BlockPos(c.x, c.y, c.z);
                if (w == null || !Chunks.there(w.level, p)) continue;
                if (!w.level.getBlockState(p).is(Blocks.NETHER_PORTAL)) out(c);
                else if (!under(w, p)) see(w, p);
            }
            ways.removeIf(w -> {
                if (time > w.until) return true;
                if (!w.search.done) return false;
                BlockPos p = w.search.found;
                if (p != null && Chunks.there(w.to.level, p)) ask(w.to, p, true);
                else if (p != null) Railway.load(w.to.level, p);
                return p == null || Chunks.there(w.to.level, p);
            });
            if (time % 1200 == 0) asked.values().removeIf(t -> t < time - LONGEST);
        }
        // One at a time: looking for the other portal is work
        for (Way w : ways) {
            if (w.search.done) continue;
            w.search.go();
            return;
        }
        Portal first = null;
        for (Portal p : known.values()) if (p.next <= time && (first == null || p.next < first.next)) first = p;
        if (first != null) look(first);
    }

    /** The portal a half of a way belongs to is out: nobody goes through any more, now. */
    void out(RailGraph.Cell c) {
        int side = c.mouth();
        rails.net.graph.unjoin(c.w, c.x + Sides.direction(side).getStepX(), c.y, c.z + Sides.direction(side).getStepZ(), side + 2 & 3);
        rails.setDirty();
    }

    /**
     * There is a rail that leads into a portal, and no way on for it yet.
     *
     * @param news it was not there a moment ago
     */
    void ask(RailWorld w, BlockPos block, boolean news) {
        if (!under(w, block)) {
            Portal p = see(w, block);
            if (p == null || !news) return;
            p.pause = AGAIN;
            p.next = Math.min(p.next, Math.max(time + 1, p.last + ASKED));
            return;
        }
        Shape s = shape(w.level, block);
        ServerLevel above = Lands.stacked(w.level) ? w.level : w.level.getServer().getLevel(Level.OVERWORLD);
        if (s == null || above == null) return;
        Id id = new Id(w, s.corner);
        Long last = asked.get(id);
        if (last != null && time < last + (news ? AGAIN : LONGEST)) return;
        asked.put(id, time);
        RailWorld to = rails.at(above);
        ways.add(new Way(to, new Search(w, s, to), time + WAIT));
    }

    /** A portal outside of the Nether, known from now on. */
    @Nullable
    private Portal see(RailWorld w, BlockPos block) {
        for (Portal p : known.values()) if (p.world == w && p.shape.has(block)) return p;
        Shape s = shape(w.level, block);
        if (s == null) return null;
        Portal p = new Portal(w, s);
        p.next = time + 1;
        known.put(new Id(w, s.corner), p);
        return p;
    }

    // ------------------------------------------------------------------ one look

    private void look(Portal p) {
        p.last = time;
        p.next = time + p.pause;
        ServerLevel level = p.world.level;
        Shape now = there(level, p.shape) ? shape(level, p.shape.corner) : null;
        if (now == null || !now.equals(p.shape)) {
            // Not there just now, out, or built anew: the rails that lead into it ask again
            known.remove(new Id(p.world, p.shape.corner));
            return;
        }
        ServerLevel nether = Lands.stacked(level) ? level : level.getServer().getLevel(Level.NETHER);
        if (nether == null || !open(p.world, now)) {
            p.there = p.back = null;
            leave(p);
            p.next = time + AGAIN;
            return;
        }
        RailWorld far = rails.at(nether);
        List<RailGraph.Cell> has = gates(p);
        // A way that is known is good until both sides can be seen
        for (RailGraph.Cell c : has) if (!Chunks.there(nether, new BlockPos(c.twin().x, c.twin().y, c.twin().z))) return;
        if (p.there == null) p.there = new Search(p.world, now, far);
        if (!p.there.go()) {
            p.next = time + 1;
            return;
        }
        BlockPos there = p.there.found;
        if (there == null) {
            nothing(p);
            return;
        }
        if (!Chunks.there(nether, there, 8)) {
            if (!has.isEmpty()) {
                p.there = null;
                return;
            }
            if (p.waits < 0) p.waits = time + WAIT;
            if (time < p.waits) {
                Railway.load(nether, there);
                p.next = time + 20;
            } else {
                nothing(p);
            }
            return;
        }
        p.waits = -1;
        Shape other = shape(nether, there);
        if (other != null && p.back == null) p.back = new Search(far, other, p.world);
        if (p.back != null && !p.back.go()) {
            p.next = time + 1;
            return;
        }
        if (other == null || p.back.found == null || !now.has(p.back.found)) {
            nothing(p);
            return;
        }
        p.there = p.back = null;
        if (there(nether, other)) join(p, far, other);
        if (!joined(p)) {
            later(p);
            return;
        }
        p.pause = AGAIN;
        p.next = time + SETTLED;
    }

    /** Linked to no portal that leads back here. */
    private void nothing(Portal p) {
        p.waits = -1;
        p.there = p.back = null;
        leave(p);
        later(p);
    }

    private void later(Portal p) {
        p.next = time + p.pause;
        p.pause = Math.min(LONGEST, p.pause * 2);
    }

    /** Whether trains may go through it: if the team of whoever laid one of the rails before it has found out how. */
    private static boolean open(RailWorld w, Shape s) {
        for (Portals.Rail r : before(w, s)) if (Teams.research(w.level, s.at(r)).bonus(NetherBook.PORTAL_RAIL) > 0) return true;
        return false;
    }

    /** Makes the ways as the rails on both sides want them. A way that a train is on stays as long as that is so. */
    private void join(Portal p, RailWorld far, Shape other) {
        RailGraph g = rails.net.graph;
        List<Portals.Rail> a = before(p.world, p.shape), b = before(far, other);
        List<Portals.Pair> pairs = Portals.match(a, b);
        boolean first = p.world.level.dimension() == Level.OVERWORLD;
        for (Portals.Rail r : a) {
            RailGraph.Cell c = gate(p.world, p.shape, r);
            if (c != null && !free(c)) return;
        }
        for (Portals.Rail r : b) {
            RailGraph.Cell c = gate(far, other, r);
            // The Nether's portals lead to the Overworld first of all; other worlds may have what that leaves over
            if (c != null && (!free(c) || c.twin().w != p.world.w && !first)) return;
        }
        boolean news = false;
        for (RailGraph.Cell c : gates(p)) {
            boolean good = false;
            for (Portals.Pair pair : pairs) good |= gate(p.world, p.shape, pair.a()) == c && gate(far, other, pair.b()) == c.twin();
            if (good) continue;
            out(c);
            news = true;
        }
        for (Portals.Pair pair : pairs) {
            BlockPos x = p.shape.at(pair.a()), y = other.at(pair.b());
            news |= g.join(p.world.w, x.getX(), x.getY(), x.getZ(), Sides.side(p.shape.face(pair.a())) + 2 & 3, far.w, y.getX(), y.getY(), y.getZ(), Sides.side(other.face(pair.b())) + 2 & 3);
            p.world.explore(x);
            far.explore(y);
        }
        if (news) rails.setDirty();
    }

    /** The ways through it are no more, but for those a train is in the middle of. */
    private void leave(Portal p) {
        for (RailGraph.Cell c : gates(p)) if (free(c)) out(c);
    }

    private static boolean free(RailGraph.Cell c) {
        return c.user() == null && c.twin().user() == null;
    }

    private boolean joined(Portal p) {
        return !gates(p).isEmpty();
    }

    /** The near halves of all ways through a portal. */
    private List<RailGraph.Cell> gates(Portal p) {
        List<RailGraph.Cell> out = new ArrayList<>(2);
        for (RailGraph.Cell c : rails.net.graph.gates()) if (c.w == p.world.w && p.shape.has(new BlockPos(c.x, c.y, c.z))) out.add(c);
        return out;
    }

    @Nullable
    private RailGraph.Cell gate(RailWorld w, Shape s, Portals.Rail r) {
        BlockPos p = s.at(r);
        return rails.net.graph.gate(w.w, p.getX(), p.getY(), p.getZ(), Sides.side(s.face(r)) + 2 & 3);
    }

    // ------------------------------------------------------------------ the world

    /** Whether a place is in the Nether, as a world of its own or as a part of one. */
    private static boolean under(RailWorld w, BlockPos p) {
        return w.level.dimension() == Level.NETHER || Lands.at(w.level, p) == Lands.BELOW;
    }

    /** Whether all of a portal is there, and what stands before it. */
    private static boolean there(ServerLevel level, Shape s) {
        return Chunks.there(level, s.corner, 2) && Chunks.there(level, s.corner.relative(s.along(), s.width - 1).above(s.height - 1), 2);
    }

    /** The portal a block belongs to, or null if it is none. */
    @Nullable
    private static Shape shape(ServerLevel level, BlockPos block) {
        BlockState state = Chunks.state(level, block);
        if (state == null || !state.is(Blocks.NETHER_PORTAL)) return null;
        Direction.Axis axis = state.getValue(NetherPortalBlock.AXIS);
        Direction on = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        BlockPos corner = block;
        for (int i = 0; i < LARGEST && part(level, corner.below(), axis); i++) corner = corner.below();
        for (int i = 0; i < LARGEST && part(level, corner.relative(on.getOpposite()), axis); i++) corner = corner.relative(on.getOpposite());
        int width = 1, height = 1;
        while (width < LARGEST && part(level, corner.relative(on, width), axis)) width++;
        while (height < LARGEST && part(level, corner.above(height), axis)) height++;
        return new Shape(corner, axis, width, height);
    }

    private static boolean part(ServerLevel level, BlockPos p, Direction.Axis axis) {
        BlockState s = Chunks.state(level, p);
        return s != null && s.is(Blocks.NETHER_PORTAL) && s.getValue(NetherPortalBlock.AXIS) == axis;
    }

    /**
     * Looks for the portal somebody comes out of who walks into another one, as the game does: the nearest in its notes of where portals are. Those are read
     * from disk if they have to be, so only for a few chunks a tick. The land itself is not.
     */
    private static final class Search {
        /** Chunks looked through in one go. */
        private static final int AT_ONCE = 8;

        private final ServerLevel level;
        private final BlockPos at;
        private final int reach, x, z, across;
        private int next;
        boolean done;
        /** A block of it; null if there is none. */
        @Nullable
        BlockPos found;

        Search(RailWorld from, Shape s, RailWorld to) {
            level = to.level;
            BlockPos middle = s.corner.relative(s.along(), s.width / 2);
            double scale = DimensionType.getTeleportationScale(from.level.dimensionType(), level.dimensionType());
            at = level.getWorldBorder().clampToBounds((middle.getX() + 0.5) * scale, middle.getY(), (middle.getZ() + 0.5) * scale);
            reach = level.dimension() == Level.NETHER ? REACH_NETHER : REACH;
            x = at.getX() - reach >> 4;
            z = at.getZ() - reach >> 4;
            // One more than fits, whichever way it lies over the chunks' edges
            across = (2 * reach >> 4) + 2;
            if (from == to) found = Lands.linked(level, s.corner);
            else if (Lands.cubic(level)) found = Lands.portal(level, at, reach);
            else return;
            done = true;
        }

        /** One step further. True if there is no more to do. */
        boolean go() {
            for (int n = AT_ONCE; n > 0 && !done; n--) {
                ChunkPos c = new ChunkPos(x + next % across, z + next / across);
                level.getPoiManager().getInChunk(type -> type.is(PoiTypes.NETHER_PORTAL), c, PoiManager.Occupancy.ANY).map(PoiRecord::getPos).forEach(this::see);
                done = ++next >= across * across;
            }
            return done;
        }

        private void see(BlockPos p) {
            if (Math.abs(p.getX() - at.getX()) > reach || Math.abs(p.getZ() - at.getZ()) > reach || !level.getWorldBorder().isWithinBounds(p)) return;
            if (found == null || p.distSqr(at) < found.distSqr(at) || p.distSqr(at) == found.distSqr(at) && p.getY() < found.getY()) found = p.immutable();
        }
    }

    /** The rails that lead into a portal. */
    private static List<Portals.Rail> before(RailWorld w, Shape s) {
        List<Portals.Rail> out = new ArrayList<>();
        for (int face = 0; face < 2; face++) {
            for (int up = 0; up < s.height; up++) {
                for (int i = 0; i < s.width; i++) {
                    Portals.Rail r = new Portals.Rail(face, up, i);
                    if (w.leads(s.at(r), s.face(r).getOpposite())) out.add(r);
                }
            }
        }
        return out;
    }

    /** For the label of a rail: how it is with the portal it leads into. Null if it leads into none. */
    @Nullable
    static Component say(RailWorld w, BlockPos rail) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = rail.relative(d);
            if (!w.level.getBlockState(p).is(Blocks.NETHER_PORTAL) || !w.leads(rail, d)) continue;
            if (w.net.graph.gate(w.w, rail.getX(), rail.getY(), rail.getZ(), Sides.side(d)) != null) return Txt.of("look.now.rail_portal", "Goes on through the portal");
            Shape s = shape(w.level, p);
            return s != null && !open(w, s) ? Txt.of("look.now.rail_closed", "Trains can't pass portals yet: that takes research")
                    : Txt.of("look.now.rail_end", "No rail leads out of the portal on the other side");
        }
        return null;
    }
}
