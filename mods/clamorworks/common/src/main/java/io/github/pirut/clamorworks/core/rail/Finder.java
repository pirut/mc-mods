package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Piece;
import io.github.pirut.clamorworks.core.rail.RailGraph.Section;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Finds the cheapest way from a place on the track to any post of a station. What a way costs is the time it takes, counted in blocks of plain rail at full
 * speed, plus something for every section that is taken, for running through stations, and for posts that others are on their way to already.
 */
final class Finder {
    private static final double ROLLING = 25, WAITING = 60, LOADING = 90, PARKED = 400, THROUGH_STATION = 25, TURN = 2, BOOKED = 60, TURN_ROUND = 40, KEEP_RIGHT = 14, SPEED_UP = 20;
    private static final double B = RailGraph.BLOCK;

    /** {@code goal} is set for a post reached; {@code near} if it is ahead in the very piece the way starts in. */
    private record Node(double cost, long order, Piece piece, int in, Station goal, boolean near) implements Comparable<Node> {
        @Override
        public int compareTo(Node o) {
            int c = Double.compare(cost, o.cost);
            return c != 0 ? c : Long.compare(order, o.order);
        }
    }

    private final RailGraph graph;
    private PriorityQueue<Node> open;
    private long order;
    // The search at hand
    private Train train;
    private String name;
    private boolean anyLimit, body, back;
    /** Set to look only for ways that lead out of a jam: as far as this, no section may be taken. 0 for any way. */
    long clearFor;
    private Piece firstPiece;
    private int firstIn, firstCell;
    /** What a block of high-speed rail costs. */
    double fast = Train.PLAIN / Train.FAST;
    /** How the last search failed: whether there is a post by that name at all, and one that is not full. */
    boolean known, free;

    Finder(RailGraph graph) {
        this.graph = graph;
    }

    /** From where its track ends, or also back from its tail if it may turn round. Null if there is no way. */
    Route find(Train t, String name, boolean turn, boolean anyLimit) {
        look(name, t, anyLimit);
        if (!free) return null;
        int last = t.size() - 1;
        Route on = search(t, t.cellOf(last), t.outOf(last), name, anyLimit, true, false);
        if (!turn) return on;
        Route round = search(t, t.cellOf(0), t.inOf(0), name, anyLimit, true, true);
        return on == null || round != null && round.cost + TURN_ROUND < on.cost ? round : on;
    }

    /** From the end of a route, as if the train stood there. */
    Route after(Train t, Route r, String name) {
        look(name, t, true);
        if (!free) return null;
        Piece p = r.pieces[r.pieces.length - 1];
        boolean fwd = r.in[r.in.length - 1] == 0;
        Cell c = p.cells[r.last];
        Route on = search(t, c, fwd ? p.fore[r.last] : p.back[r.last], name, true, false, false);
        // The other way out starts at the tail, one train's length back along the way it came
        long left = t.length;
        for (int k = r.pieces.length - 1; k >= 0; k--) {
            Piece q = r.pieces[k];
            boolean f = q.junction || r.in[k] == 0;
            int from = k == r.pieces.length - 1 ? r.last : q.junction || !f ? 0 : q.cells.length - 1, to = k == 0 ? r.first : q.junction || f ? 0 : q.cells.length - 1;
            for (int i = from; f ? i >= to : i <= to; i += f ? -1 : 1) {
                int in = q.junction ? r.in[k] : f ? q.back[i] : q.fore[i], out = q.junction ? r.out[k] : f ? q.fore[i] : q.back[i];
                left -= q.cells[i].length(in, out);
                if (left > 0) continue;
                Route round = search(t, q.cells[i], in, name, true, false, true);
                return on == null || round != null && round.cost + TURN_ROUND < on.cost ? round : on;
            }
        }
        return on;
    }

    private void look(String name, Train t, boolean anyLimit) {
        known = free = false;
        for (Station s : graph.stations.values()) {
            if (s.cell == null || s.cell.piece.junction || !s.name.equals(name)) continue;
            known = true;
            if (anyLimit || !s.shut && !s.full(t)) free = true;
        }
    }

    private Route search(Train t, Cell c, int out, String name, boolean anyLimit, boolean body, boolean back) {
        train = t;
        this.name = name;
        this.anyLimit = anyLimit;
        this.body = body;
        this.back = back;
        graph.search++;
        order = 0;
        open = new PriorityQueue<>();
        firstPiece = null;
        Piece p = c.piece;
        if (p == null) return null;
        if (p.junction) {
            cross(p, -1, out, 0, 0);
        } else {
            int end = p.fore[c.at] == out ? 1 : 0;
            int next = c.at + (end == 1 ? 1 : -1);
            if (next < 0 || next >= p.cells.length) {
                cross(p, -1, end, 0, 0);
            } else {
                firstPiece = p;
                firstIn = 1 - end;
                firstCell = next;
                long skipped = end == 1 ? p.starts[next] : p.length() - p.starts[next + 1];
                goals(p, firstIn, next, 0);
                cross(p, -2, end, p.length() - skipped, part(p, firstIn, next, end == 1 ? p.cells.length - 1 : 0));
            }
        }
        for (Node n; (n = open.poll()) != null; ) {
            if (n.goal != null) return trace(n);
            Piece q = n.piece;
            if (q.done[n.in]) continue;
            q.done[n.in] = true;
            long way = q.way[n.in];
            int in = n.in & 3;
            goals(q, n.in, -1, n.cost);
            double on = n.cost + (q.stations.isEmpty() ? 0 : THROUGH_STATION * q.stations.size());
            if (!q.junction) {
                cross(q, n.in, 1 - in, way + q.length(), on + whole(q, in));
                continue;
            }
            for (int e = 0; e < 4; e++) {
                if (e == in || q.next[e] == null) continue;
                cross(q, n.in, e, way + q.length(in, e), on + over(q, in, e) + turn(q, in, e));
            }
        }
        return null;
    }

    /** What getting up to speed on a stretch of high-speed rail, and down again, costs: it does not go fast before all of it is there. */
    private double speedUp() {
        return SPEED_UP + train.length / B * (1 - fast);
    }

    /** What it costs to run through a stretch that is entered by an end. */
    private double whole(Piece p, int in) {
        double all = p.length() / B;
        if (p.fast() == 0) return all;
        int first = in == 0 ? 0 : p.cells.length - 1;
        return Math.min(all, all - p.fast() / B * (1 - fast) + (p.runs() - (fromFast(p, in, first) ? 1 : 0)) * speedUp());
    }

    private double over(Piece junction, int in, int out) {
        return junction.length(in, out) / B * (junction.cells[0].fast ? fast : 1);
    }

    /** The same as {@link #whole} from one cell to another, both counted, in the order they are passed. */
    private double part(Piece p, int in, int from, int to) {
        double all = 0, quick = 0;
        int runs = 0, step = from <= to ? 1 : -1;
        boolean was = fromFast(p, in, from);
        for (int i = from; i != to + step; i += step) {
            double length = (p.starts[i + 1] - p.starts[i]) / B;
            all += length;
            if (p.cells[i].fast) {
                quick += length;
                if (!was) runs++;
            }
            was = p.cells[i].fast;
        }
        return Math.min(all, all - quick * (1 - fast) + runs * speedUp());
    }

    /** Whether a cell and the one before it, for a train that comes from an end, are both high-speed rail. */
    private static boolean fromFast(Piece p, int in, int cell) {
        Cell c = p.cells[cell], before = c.link[in == 0 ? p.back[cell] : p.fore[cell]];
        return c.fast && before != null && before.fast;
    }

    /** Offers the stations in a piece that is entered by an end, from a cell on. */
    private void goals(Piece p, int state, int from, double cost) {
        int in = state & 3;
        for (Station s : p.stations) {
            if (!s.name.equals(name) || !anyLimit && (s.shut || s.full(train))) continue;
            int i = s.cell.at;
            if (from >= 0 && (in == 0 ? i < from : i > from)) continue;
            int enter = in == 0 ? p.back[i] : p.fore[i], leave = in == 0 ? p.fore[i] : p.back[i];
            if (s.dir != leave && s.dir != (enter + 2 & 3)) continue;
            double extra = part(p, in, from >= 0 ? from : in == 0 ? 0 : p.cells.length - 1, i);
            for (Train t : s.booked) if (t != train) extra += BOOKED;
            open.add(new Node(cost + extra, order++, p, state, s, from >= 0));
        }
    }

    /** Goes on through an end into the next piece. {@code in}: how the piece was entered; -1 if it wasn't (the way starts behind its end), -2 if it starts inside. */
    private void cross(Piece p, int in, int e, long way, double cost) {
        Piece q = p.next[e];
        if (q == null || p.closed[e]) return;
        int end = p.nextEnd[e], into = way < clearFor ? end : end + 4;
        if (q.search != graph.search) {
            q.search = graph.search;
            for (int i = 0; i < 8; i++) q.seen[i] = q.done[i] = false;
        }
        if (q.done[into]) return;
        if (body && way < clearFor && q.section.taken(train) && !q.section.has(train)) return;
        if (q.section != p.section) cost += toll(q.section);
        if (q.seen[into] && q.cost[into] <= cost) return;
        if (body && !clears(q, end, way)) return;
        q.seen[into] = true;
        q.cost[into] = cost;
        q.way[into] = way;
        q.from[into] = in == -1 ? null : p;
        q.fromIn[into] = in;
        open.add(new Node(cost, order++, q, into, null, false));
    }

    /** Turning costs a little, and where a line for both ways splits, trains keep to the right: so they don't pick the same side of a passing place. */
    private static double turn(Piece q, int in, int out) {
        double cost = (out ^ in) == 2 ? 0 : TURN;
        if (!twoWay(q, out)) return cost;
        // Seen by a train that comes in by `in`, its right is the next side back round the clock
        for (int s = in + 3 & 3; s != out; s = s + 3 & 3) if (s != in && q.next[s] != null && twoWay(q, s)) return cost + KEEP_RIGHT;
        return cost;
    }

    private static boolean twoWay(Piece q, int end) {
        Piece n = q.next[end];
        return !q.closed[end] && !n.closed[q.nextEnd[end]];
    }

    private double toll(Section s) {
        if (s.in.isEmpty() || s.has(train)) return 0;
        double sum = 0;
        for (Train t : s.in) sum += !t.auto || t.locked ? PARKED : t.state != Train.State.GOING ? LOADING : t.waited > 20 ? WAITING : ROLLING;
        return sum;
    }

    /** False if the train would run into its own tail there, {@code way} after where its track ends. */
    private boolean clears(Piece q, int in, long way) {
        if (!q.section.has(train)) return true;
        for (int i = 0; i < q.cells.length; i++) {
            Cell c = q.cells[i];
            if (c.user != train) continue;
            long at = way + (q.junction ? 0 : in == 0 ? q.starts[i] : q.length() - q.starts[i + 1]);
            if (!back) {
                if (train.end() + at < c.lastEnd + train.length) return false;
            } else {
                for (int k = 0; k < train.size(); k++) if (train.cellOf(k) == c && at < train.nose() - train.startOf(k)) return false;
            }
        }
        return true;
    }

    private Route trace(Node goal) {
        List<Piece> pieces = new ArrayList<>();
        List<Integer> ins = new ArrayList<>();
        Piece p = goal.piece;
        int in = goal.in, first = -1;
        boolean here = goal.near;
        while (true) {
            pieces.add(p);
            ins.add(in & 3);
            if (here) {
                first = firstCell;
                break;
            }
            Piece from = p.from[in];
            int by = p.fromIn[in];
            if (from == null) break;
            p = from;
            if (by == -2) {
                in = firstIn;
                here = true;
            } else {
                in = by;
            }
        }
        int n = pieces.size();
        Piece[] way = new Piece[n];
        int[] in2 = new int[n], out = new int[n];
        for (int i = 0; i < n; i++) {
            way[i] = pieces.get(n - 1 - i);
            in2[i] = ins.get(n - 1 - i);
        }
        for (int i = 0; i < n; i++) {
            if (!way[i].junction) {
                out[i] = 1 - in2[i];
                continue;
            }
            // The side that leads into the next piece by the end it is entered by
            for (int e = 0; e < 4; e++) {
                if (e != in2[i] && way[i].next[e] == way[i + 1] && way[i].nextEnd[e] == in2[i + 1]) out[i] = e;
            }
        }
        if (first < 0) first = way[0].junction || in2[0] == 0 ? 0 : way[0].cells.length - 1;
        long length = 0;
        for (int i = 0; i < n; i++) length += way[i].length(in2[i], out[i]);
        return new Route(goal.goal, back, way, in2, out, first, goal.goal.cell.at, goal.cost, length / (double) RailGraph.BLOCK);
    }

    /** What the rest of a route costs by now. */
    double cost(Train t, Route r, int from) {
        train = t;
        double sum = 0;
        Section last = null;
        for (int k = from; k < r.pieces.length; k++) {
            Piece p = r.pieces[k];
            if (p.section != last) sum += toll(p.section);
            last = p.section;
            sum += p.junction ? over(p, r.in[k], r.out[k]) + turn(p, r.in[k], r.out[k]) : whole(p, r.in[k]);
            if (k < r.pieces.length - 1) sum += THROUGH_STATION * p.stations.size();
        }
        return sum;
    }
}
