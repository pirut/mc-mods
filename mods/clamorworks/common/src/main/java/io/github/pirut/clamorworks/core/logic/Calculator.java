package io.github.pirut.clamorworks.core.logic;

/**
 * "a op b", said as some signal. With EACH on a side it does the sum for every signal on the cable, but for the one that is the other side,
 * and says each result as that signal, or all of them together as {@code out}.
 *
 * @param out what to say the result as; null = each as itself (only with EACH; without it nothing is said)
 */
public record Calculator(Term a, Sum op, Term b, String out) implements SignalGraph.Brain {
    public static final Calculator NEW = new Calculator(Term.EACH, Sum.ADD, Term.of(0), null);

    @Override
    public boolean split() {
        return true;
    }

    public boolean each() {
        return a.is(Term.Kind.EACH) || b.is(Term.Kind.EACH);
    }

    @Override
    public Signals think(In in) {
        boolean ea = a.is(Term.Kind.EACH), eb = b.is(Term.Kind.EACH);
        if (!ea && !eb) return out == null ? Signals.NONE : Signals.of(out, op.of(a.value(in), b.value(in)));
        int va = ea ? 0 : a.value(in), vb = eb ? 0 : b.value(in);
        int skip = !ea && a.is(Term.Kind.SIGNAL) ? Sig.key(a.signal()) : !eb && b.is(Term.Kind.SIGNAL) ? Sig.key(b.signal()) : -1;
        In.Pad pad = new In.Pad();
        int as = out == null ? -1 : Sig.key(out);
        long sum = 0;
        for (In.Walk w = in.walk(); w.next(); ) {
            if (w.key == skip) continue;
            int r = op.of(ea ? w.count : va, eb ? w.count : vb);
            if (out == null) pad.add(w.key, r);
            else sum += r;
        }
        return out == null ? pad.done() : Signals.of(as, sum);
    }

    public String text() {
        return a.text() + "\t" + op.name() + "\t" + b.text() + "\t" + (out == null ? "" : out);
    }

    /** Null if it is no good. */
    public static Calculator parse(String s) {
        String[] p = s == null ? new String[0] : s.split("\t", -1);
        if (p.length != 4) return null;
        Term a = Term.parse(p[0]), b = Term.parse(p[2]);
        Sum op = Sum.parse(p[1]);
        if (a == null || b == null || op == null || a.is(Term.Kind.ALL) || b.is(Term.Kind.ALL) || !p[3].isEmpty() && !Sig.valid(p[3])) return null;
        return new Calculator(a, op, b, p[3].isEmpty() ? null : p[3]);
    }
}
