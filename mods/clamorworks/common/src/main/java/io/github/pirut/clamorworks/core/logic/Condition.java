package io.github.pirut.clamorworks.core.logic;

/** "a op b". With EACH at the left any signal that passes will do, with ALL every one on the cable has to (and there must be one). */
public record Condition(Term a, Op op, Term b) {
    public boolean test(In in) {
        if (!a.is(Term.Kind.EACH) && !a.is(Term.Kind.ALL)) return op.test(a.value(in), b.value(in));
        int right = b.value(in), skip = b.is(Term.Kind.SIGNAL) ? Sig.key(b.signal()) : -1;
        boolean any = a.is(Term.Kind.EACH), seen = false;
        for (In.Walk w = in.walk(); w.next(); ) {
            // A signal isn't measured by itself
            if (w.key == skip) continue;
            seen = true;
            if (op.test(w.count, right) == any) return any;
        }
        return !any && seen;
    }

    public String text() {
        return a.text() + "\t" + op.name() + "\t" + b.text();
    }

    /** Null if it is no good. */
    public static Condition parse(String s) {
        String[] p = s == null ? new String[0] : s.split("\t", -1);
        return p.length == 3 ? parse(p[0], p[1], p[2]) : null;
    }

    static Condition parse(String a, String op, String b) {
        Term x = Term.parse(a), y = Term.parse(b);
        Op o = Op.parse(op);
        // The right side is one number
        if (x == null || y == null || o == null || y.is(Term.Kind.EACH) || y.is(Term.Kind.ALL)) return null;
        return new Condition(x, o, y);
    }
}
