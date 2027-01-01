package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How attacks are meant to grow over a day of play, and whether they do. The first comes after about four hours with some 16 to 21 Skarn; the
 * second grade after eight or nine hours with 40 to 60; the third after about fourteen with 150 and more; over 300 come at a time by hour 22
 * of a large works, and over 500 after that. {@code /clamorworks forecast} asks this of a real world, GrowthChecks of many made-up ones.
 */
public final class Growth {
    /** An attack: hours from the start of the game, how many came, and of what grade (0..3). */
    public record Attack(double hours, int size, int grade) {}

    /**
     * How loud the works of one player are, a second, in each hour of a day: fifteen hours as the game in PaceChecks has it, with its lulls while
     * something is built, and from then on a large works that runs.
     */
    private static final double[] A_GAME = {40, 115, 234, 90, 895, 587, 249, 1074, 739, 1303, 1804, 226, 226, 482, 2106, 1500, 1500, 1500, 1500, 1500, 1500, 1500, 1500, 1500};

    /** {@link #A_GAME}, and the same for as long as you like after it. */
    public static double[] game(int hours) {
        double[] out = new double[hours];
        for (int i = 0; i < hours; i++) out[i] = A_GAME[Math.min(i, A_GAME.length - 1)];
        return out;
    }

    /** The hours that {@link #faults} wants to see. */
    public static final int HOURS = A_GAME.length;

    /** From hour 15 the works never rest: then nobody waits longer than this many minutes for the next attack. */
    private static final double LATE = 15, IDLE = 6;

    /**
     * What is wrong with the attacks of {@link #HOURS} hours, in order of time; empty if nothing is.
     *
     * @param fields how many fields of nests are within reach: one alone sends fewer, and is a little slower
     */
    public static List<String> faults(List<Attack> all, int fields) {
        List<String> out = new ArrayList<>();
        if (all.isEmpty()) return List.of("nobody ever attacks");
        begins(out, "first", all.get(0), 3.5, 5.2, 14, 24);
        begins(out, "grade_2", first(all, 1, 0), 7, 10.5, 40, 60);
        begins(out, "grade_3", first(all, 2, 0), 11, 16.5, 140, 230);
        begins(out, "over_300", first(all, 0, 301), 14, fields > 1 ? 22.5 : HOURS, 301, 420);
        int soon = 0;
        for (int i = 0; i < all.size(); i++) {
            Attack a = all.get(i);
            if (a.hours < 17) soon = Math.max(soon, a.size);
            if (a.size > 600) out.add("too_many:" + a.size);
            if (i == 0 || a.hours <= LATE) continue;
            double idle = (a.hours - all.get(i - 1).hours) * 60;
            if (idle > IDLE) out.add(String.format(Locale.ROOT, "idle_at_%.1f_h_for_%.0f_min", a.hours, idle));
        }
        if (soon < 150) out.add("only_" + soon + "_by_hour_17");
        return out.size() > 6 ? out.subList(0, 6) : out;
    }

    /** The first attack of at least this grade and this size, or null. */
    public static Attack first(List<Attack> all, int grade, int size) {
        for (Attack a : all) if (a.grade >= grade && a.size >= size) return a;
        return null;
    }

    private static void begins(List<String> out, String what, Attack a, double from, double to, int least, int most) {
        if (a == null) out.add("no_" + what);
        else if (a.hours < from || a.hours > to || a.size < least || a.size > most) out.add(String.format(Locale.ROOT, "%s_at_%.1f_h_with_%d", what, a.hours, a.size));
    }

    private Growth() {}
}
