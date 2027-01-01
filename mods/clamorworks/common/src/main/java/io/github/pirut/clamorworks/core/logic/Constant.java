package io.github.pirut.clamorworks.core.logic;

import java.util.ArrayList;
import java.util.List;

/** Always says the same, or nothing while it is wiped. */
public record Constant(boolean on, List<Line> lines) implements SignalGraph.Brain {
    public static final int MOST_LINES = 12;
    public static final Constant NEW = new Constant(true, List.of());

    public record Line(String signal, int count) {}

    @Override
    public boolean deaf() {
        return true;
    }

    @Override
    public Signals think(In in) {
        if (!on) return Signals.NONE;
        In.Pad pad = new In.Pad();
        for (Line l : lines) pad.add(l.signal, l.count);
        return pad.done();
    }

    public String text() {
        StringBuilder b = new StringBuilder(on ? "1" : "0");
        for (Line l : lines) b.append('\t').append(l.count).append('\t').append(l.signal);
        return b.toString();
    }

    /** Null if it is no good. */
    public static Constant parse(String s) {
        String[] p = s == null ? new String[0] : s.split("\t", -1);
        if (p.length % 2 != 1 || p.length > 1 + 2 * MOST_LINES || !p[0].equals("0") && !p[0].equals("1")) return null;
        List<Line> lines = new ArrayList<>();
        for (int i = 1; i < p.length; i += 2) {
            Term n = Term.parse("=" + p[i]);
            if (n == null || !Sig.valid(p[i + 1])) return null;
            lines.add(new Line(p[i + 1], n.number()));
        }
        return new Constant(p[0].equals("1"), List.copyOf(lines));
    }
}
