package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Piece;
import io.github.pirut.clamorworks.core.rail.RailGraph.Section;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Keeps trains from locking each other up. Every train has a {@link Way}: the sections to its next station and on to the one after that. Before a train
 * takes more track, this plays the rest through: trains whose whole way is clear go and are gone, one after the other; if none can, they
 * move up from signal to signal until one can. If some train is left over that would not be otherwise, the asking one has to wait and let others by.
 */
final class Traffic {
    private static final int MOST_PIECES = 40, MOST_STEPS = 300;

    /** What a train has before it, as sections, and where on it the train may wait. */
    static final class Way {
        static final Way NONE = new Way();
        final List<Section> path = new ArrayList<>();
        private final List<List<Section>> other = new ArrayList<>();
        /** For each place to wait: how many sections it has passed into then, and the first one it still stands in (-1: also where it is now). */
        final List<int[]> stops = new ArrayList<>();

        /** The rest of a route and the one after it. */
        static Way of(Train t, Route now, int leg, Route next) {
            if (now == null && next == null) return NONE;
            Way w = new Way();
            List<Long> ends = new ArrayList<>();
            long[] at = {0, Long.MIN_VALUE};
            if (now != null) {
                int last = t.size() - 1, side = t.outOf(last);
                Cell ahead = t.cellOf(last).link[side];
                w.add(now, leg, ahead != null && ahead.signal(side) == RailGraph.CHAIN, t.length, at, ends);
            }
            if (next != null) w.add(next, 0, false, t.length, at, ends);
            return w;
        }

        /** Sections that lead from the one before to the one after just as well, as the two tracks of a passing place do. */
        List<Section> other(int i) {
            while (other.size() <= i) other.add(null);
            List<Section> o = other.get(i);
            if (o == null) other.set(i, o = i == 0 || i == path.size() - 1 ? List.of() : beside(path.get(i - 1), path.get(i), path.get(i + 1)));
            return o;
        }

        /** False once part of the track it goes over was put together anew. */
        boolean stands() {
            for (int i = 0; i < path.size(); i++) if (path.get(i).dead) return false;
            return true;
        }

        private static List<Section> beside(Section from, Section s, Section to) {
            if (from.pieces.size() > MOST_PIECES || from == to) return List.of();
            List<Section> out = null;
            for (Piece p : from.pieces) {
                for (int e = 0; e < (p.junction ? 4 : 2); e++) {
                    Piece q = p.next[e];
                    if (q == null || p.closed[e] || q.section == s || q.section == from || q.section == to || !leads(q.section, to)) continue;
                    if (out == null) out = new ArrayList<>(2);
                    if (!out.contains(q.section)) out.add(q.section);
                }
            }
            return out == null ? List.of() : out;
        }

        private static boolean leads(Section s, Section to) {
            if (s.pieces.size() > MOST_PIECES) return false;
            for (Piece p : s.pieces) for (int e = 0; e < (p.junction ? 4 : 2); e++) if (p.next[e] != null && !p.closed[e] && p.next[e].section == to) return true;
            return false;
        }

        private void add(Route r, int from, boolean through, long length, long[] at, List<Long> ends) {
            for (int k = from; k < r.pieces.length; k++) {
                Piece p = r.pieces[k];
                if (path.isEmpty() || path.get(path.size() - 1) != p.section) {
                    path.add(p.section);
                    ends.add(at[0]);
                }
                at[0] += p.length(r.in[k], r.out[k]);
                ends.set(ends.size() - 1, at[0]);
                if (p.section.busy) at[1] = at[0];
                boolean goal = k == r.pieces.length - 1;
                int signal = goal ? 0 : p.signal[r.out[k]];
                if (!goal && signal == 0) continue;
                if (goal || !through && at[0] - length >= at[1]) {
                    int first = path.size() - 1;
                    while (first > 0 && ends.get(first - 1) > at[0] - length) first--;
                    stops.add(new int[] {path.size(), at[0] < length ? -1 : first});
                }
                through = signal == RailGraph.CHAIN;
            }
        }
    }

    private int mark;
    private List<Section> extra = List.of();
    private Train asking;
    /** The first train that would be stuck, after a no; null if only the asking one. */
    Train victim;

    /** Whether a train could go all the way right now: then it is soon out of everyone's way. */
    boolean clear(Train t, List<Section> path) {
        for (Section s : path) if (s.taken(t) && !s.has(t)) return false;
        return true;
    }

    /** Whether a train may take these sections too. */
    boolean allows(Collection<Train> all, Train by, List<Section> more) {
        victim = null;
        asking = by;
        extra = new ArrayList<>();
        for (Section s : more) if (!s.has(by)) extra.add(s);
        boolean[] after = picture(all);
        asking = null;
        extra = List.of();
        boolean all1 = true;
        for (boolean b : after) all1 &= b;
        if (all1) return true;
        boolean[] before = picture(all);
        int i = 0;
        for (Train t : all) {
            if (before[i] && !after[i] && t != by) {
                victim = t;
                return false;
            }
            i++;
        }
        return covers(after, before);
    }

    private static boolean covers(boolean[] after, boolean[] before) {
        for (int i = 0; i < after.length; i++) if (before[i] && !after[i]) return false;
        return true;
    }

    /** Whether all that could finish then still can. */
    boolean noWorse(Collection<Train> all, boolean[] before) {
        return covers(picture(all), before);
    }

    /** Which trains can get through as things stand. */
    boolean[] picture(Collection<Train> all) {
        play(all);
        boolean[] out = new boolean[all.size()];
        int i = 0;
        for (Train t : all) out[i++] = t.gone;
        return out;
    }

    private void play(Collection<Train> all) {
        mark++;
        List<Train> left = new ArrayList<>();
        for (Train t : all) {
            t.gone = false;
            t.aside = -1;
            if (t.picks.length < t.way.path.size()) t.picks = new byte[t.way.path.size() + 8];
            for (Section s : t.held) enter(s, t);
            if (!t.way.path.isEmpty()) left.add(t);
        }
        for (Section s : extra) enter(s, asking);
        while (!left.isEmpty()) {
            boolean moved = false;
            for (int i = 0; i < left.size(); i++) {
                Train t = left.get(i);
                if (!clear(t)) continue;
                drop(t);
                t.gone = true;
                left.remove(i--);
                moved = true;
            }
            if (!moved && !shuffle(left, false) && !shuffle(left, true)) return;
        }
    }

    /**
     * Nobody has a clear way: moves trains on to the next signal where they can wait, one step at a time, until one has. Only tries one order of
     * moves; if that leads nowhere all are put back.
     */
    private boolean shuffle(List<Train> left, boolean backwards) {
        int n = left.size();
        int[] was = new int[n];
        for (int i = 0; i < n; i++) was[i] = left.get(i).aside;
        int steps = 0;
        for (boolean any = true; any && steps < MOST_STEPS; ) {
            any = false;
            for (int k = 0; k < n; k++) {
                Train t = left.get(backwards ? n - 1 - k : k);
                if (!step(t)) continue;
                any = true;
                steps++;
                for (Train o : left) if (clear(o)) return true;
            }
        }
        for (int i = 0; i < n; i++) {
            Train t = left.get(i);
            if (t.aside == was[i]) continue;
            drop(t);
            t.aside = was[i];
            hold(t);
        }
        return false;
    }

    /** One stop further, if the track up to there is free. */
    private boolean step(Train t) {
        List<int[]> stops = t.way.stops;
        int next = t.aside + 1;
        if (next >= stops.size()) return false;
        for (int i = t.aside < 0 ? 0 : stops.get(t.aside)[0]; i < stops.get(next)[0]; i++) if (!pick(t, i)) return false;
        drop(t);
        t.aside = next;
        hold(t);
        return true;
    }

    /** Whether all of the rest of its way is free. */
    private boolean clear(Train t) {
        List<Section> path = t.way.path;
        int from = t.aside < 0 ? 0 : t.way.stops.get(t.aside)[0];
        // What was in the way last time most likely still is
        if (t.probe >= from && t.probe < path.size() && !free(path.get(t.probe), t) && free(t.way.other(t.probe), t) < 0) return false;
        for (int i = from; i < path.size(); i++) {
            if (free(path.get(i), t) || free(t.way.other(i), t) >= 0) continue;
            t.probe = i;
            return false;
        }
        return true;
    }

    private int free(List<Section> any, Train t) {
        for (int i = 0; i < any.size(); i++) if (free(any.get(i), t)) return i;
        return -1;
    }

    /** Settles on one of the tracks it could take at a place of its way. */
    private boolean pick(Train t, int i) {
        int by = free(t.way.path.get(i), t) ? 0 : free(t.way.other(i), t) + 1;
        if (by == 0 && !free(t.way.path.get(i), t)) return false;
        t.picks[i] = (byte) by;
        return true;
    }

    private static Section taken(Train t, int i) {
        return t.picks[i] == 0 ? t.way.path.get(i) : t.way.other(i).get(t.picks[i] - 1);
    }

    private boolean free(Section s, Train t) {
        if (s.mark != mark || s.count == 0 || s.one == t) return true;
        return s.one == null && t.aside < 0 && s.has(t);
    }

    private void enter(Section s, Train t) {
        if (s.mark != mark) {
            s.mark = mark;
            s.count = 0;
            s.one = null;
        }
        if (s.count++ == 0) s.one = t;
        else if (s.one != t) s.one = null;
    }

    private void leave(Section s) {
        if (--s.count == 0) s.one = null;
    }

    private void hold(Train t) {
        each(t, true);
    }

    private void drop(Train t) {
        each(t, false);
    }

    private void each(Train t, boolean in) {
        int[] stop = t.aside < 0 ? null : t.way.stops.get(t.aside);
        if (stop == null || stop[1] < 0) {
            for (Section s : t.held) if (in) enter(s, t); else leave(s);
            if (t == asking) for (Section s : extra) if (in) enter(s, t); else leave(s);
        }
        if (stop == null) return;
        for (int i = Math.max(0, stop[1]); i < stop[0]; i++) if (in) enter(taken(t, i), t); else leave(taken(t, i));
    }
}
