package io.github.pirut.clamorworks.logic;

import java.util.Locale;

/** Numbers as short text. */
public final class Num {
    private static final String[] UNITS = {"", "k", "M", "G", "T"};

    /** At most five characters: 950, 1.2k, 34k, 1.2M. */
    public static String brief(double n) {
        double a = Math.abs(n);
        int u = 0;
        while (a >= 999.5 && u < UNITS.length - 1) {
            a /= 1000;
            u++;
        }
        String s = u == 0 && a == Math.rint(a) || a >= 9.95 ? String.valueOf(Math.round(a)) : String.format(Locale.ROOT, "%.1f", a);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return (n < 0 && !s.equals("0") ? "-" : "") + s + UNITS[u];
    }

    private Num() {}
}
