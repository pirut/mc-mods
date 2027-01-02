package io.github.pirut.clamorworks.core.choir;

import java.util.List;

/** What a Stone Guard does when nobody tells it anything new: where it goes, whom it goes for, and when it lets go again. Plain sums. */
public final class Watch {
    /** What it has been told. */
    public enum Order {
        /** Stays at its post, goes for what comes near, and comes back. */
        STAY,
        /** Goes where its owner goes. */
        FOLLOW,
        /** Walks from point to point and round again. */
        PATROL;

        public Order next(boolean hasRoute) {
            return switch (this) {
                case STAY -> FOLLOW;
                case FOLLOW -> hasRoute ? PATROL : STAY;
                case PATROL -> STAY;
            };
        }

        public static Order of(int i) {
            return i < 0 || i >= values().length ? STAY : values()[i];
        }
    }

    /** Blocks from its post (or from its owner, or its way) within which it goes for somebody, and beyond which it lets go. */
    public static final double GUARDS = 22, LETS_GO = 34;
    /** Blocks it keeps behind its owner, from how far it runs after them, and from how far it is simply there again. */
    public static final double HEEL = 5, RUNS = 12, LOST = 48;
    /** So near a point of its patrol counts as there. */
    public static final double THERE = 3;
    /** Ticks it stands at each point. */
    public static final int LOOKS_ROUND = 60;
    /** Blocks a tick it goes while nobody sees it, and share of its health it gets back in a second by itself: next to nothing. Kits are for that. */
    public static final double UNSEEN = 0.12;
    /** What a repair kit gives back at a stroke. */
    public static final double KIT = 0.2;

    /** What a kind counts against the limit of a team. */
    public static int weight(boolean monolith) {
        return monolith ? 3 : 1;
    }

    /** Whether one more fits. */
    public static boolean fits(int have, boolean monolith, int most) {
        return have + weight(monolith) <= most;
    }

    /**
     * Which of them are up, where a team has more than it may: because two teams have become one, or the setting was lowered. First come, first served; the
     * others rest until there is room again. {@code teams} and {@code monoliths}: of each, in the order in which they were woken.
     */
    public static boolean[] up(int[] teams, boolean[] monoliths, int most) {
        java.util.Map<Integer, Integer> have = new java.util.HashMap<>();
        boolean[] out = new boolean[teams.length];
        for (int i = 0; i < teams.length; i++) {
            int n = have.getOrDefault(teams[i], 0);
            out[i] = fits(n, monoliths[i], most);
            if (out[i]) have.put(teams[i], n + weight(monoliths[i]));
        }
        return out;
    }

    /** Whether it should go for somebody {@code away} blocks from it and {@code off} blocks from where it belongs; {@code having}: it is at them already. */
    public static boolean goes(double away, double off, boolean having) {
        return off <= (having ? LETS_GO : GUARDS) && away <= (having ? LETS_GO : GUARDS);
    }

    /** How good a foe is: the nearest, but rather one that is close to what it guards, and it doesn't run from one to the other. Lower is better. */
    public static double score(double away, double off, boolean having) {
        return away + off * 0.4 - (having ? 4 : 0);
    }

    /** Places round a post or an owner for the n-th guard, so that they don't stand in a heap: x and z. */
    public static double[] place(int n, double apart) {
        if (n == 0) return new double[] {0, 0};
        int ring = 1, first = 1;
        while (n >= first + ring * 6) {
            first += ring * 6;
            ring++;
        }
        double a = (n - first) * Math.PI * 2 / (ring * 6);
        return new double[] {Math.cos(a) * ring * apart, Math.sin(a) * ring * apart};
    }

    /** The point of a patrol after one: there and back along a line, round and round where the last point is near the first. {@code way}: 1 or -1. */
    public static int[] next(int at, int way, List<double[]> points) {
        int n = points.size();
        if (n < 2) return new int[] {0, 1};
        if (loops(points)) return new int[] {Math.floorMod(at + 1, n), 1};
        if (at + way < 0 || at + way >= n) way = -way;
        return new int[] {at + way, way};
    }

    public static boolean loops(List<double[]> points) {
        double[] a = points.get(0), b = points.get(points.size() - 1);
        return points.size() > 2 && Math.hypot(a[0] - b[0], a[1] - b[1]) < 24;
    }

    /** Points of a patrol at most, and blocks between two of them. */
    public static final int POINTS = 12, FAR = 160;

    /** How far off the line between two points somebody is. */
    public static double off(double x, double z, double[] a, double[] b) {
        double dx = b[0] - a[0], dz = b[1] - a[1], l = dx * dx + dz * dz, t = l < 1e-9 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (z - a[1]) * dz) / l));
        return Math.hypot(x - a[0] - dx * t, z - a[1] - dz * t);
    }

    private Watch() {}
}
