package io.github.pirut.clamorworks.core.logic;

import java.util.Locale;

/**
 * One side of a sum or a comparison: a number, what a cable says of one signal, or something about everything on it.
 *
 * @param signal for SIGNAL only, else null
 * @param number for NUMBER only, else 0
 */
public record Term(Kind kind, String signal, int number) {
    public enum Kind {
        NUMBER, SIGNAL,
        /** Every signal on the cable, one after the other. In a plain condition: any of them will do. */
        EACH,
        /** All of them have to pass. Conditions only. */
        ALL,
        /** All numbers added up; how many different signals; the largest; the smallest. */
        SUM, KINDS, MOST, LEAST
    }

    private static final Kind[] KINDS = Kind.values();

    public static final Term EACH = new Term(Kind.EACH, null, 0), ALL = new Term(Kind.ALL, null, 0), SUM = new Term(Kind.SUM, null, 0),
            KINDS_OF = new Term(Kind.KINDS, null, 0), MOST = new Term(Kind.MOST, null, 0), LEAST = new Term(Kind.LEAST, null, 0);

    public static Term of(int number) {
        return new Term(Kind.NUMBER, null, Signals.clamp(number));
    }

    public static Term of(String signal) {
        return new Term(Kind.SIGNAL, signal, 0);
    }

    public boolean is(Kind k) {
        return kind == k;
    }

    /** What it comes to. EACH and ALL have no value of their own: 0. */
    public int value(In in) {
        return switch (kind) {
            case NUMBER -> number;
            case SIGNAL -> in.get(Sig.key(signal));
            case SUM -> in.sum();
            case KINDS -> in.kinds();
            case MOST -> in.most();
            case LEAST -> in.least();
            case EACH, ALL -> 0;
        };
    }

    /** "=200", "*sum", or the signal itself. */
    public String text() {
        return switch (kind) {
            case NUMBER -> "=" + number;
            case SIGNAL -> signal;
            default -> "*" + kind.name().toLowerCase(Locale.ROOT);
        };
    }

    /** Null if it is no good: it may come from a client, a file or a plan somebody shared. */
    public static Term parse(String s) {
        if (s == null || s.isEmpty()) return null;
        if (s.charAt(0) == '=') {
            try {
                long n = Long.parseLong(s.substring(1));
                return new Term(Kind.NUMBER, null, Signals.clamp(n));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (s.charAt(0) == '*') {
            for (Kind k : KINDS) if (k.ordinal() > 1 && k.name().equalsIgnoreCase(s.substring(1))) return new Term(k, null, 0);
            return null;
        }
        return Sig.valid(s) ? of(s) : null;
    }
}
