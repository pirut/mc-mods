package io.github.pirut.clamorworks.core.logic;

/**
 * Goes on when its condition is met and off when it isn't; or, with a second condition, stays on until that one is met. While it is
 * on it says something and gives redstone.
 */
public final class Comparer implements SignalGraph.Brain {
    /**
     * @param on   when to go on
     * @param off  when to go off again; null = as soon as {@code on} isn't met. If both are met it is off
     * @param say  what to say: a signal; EACH = every signal that passes (with EACH at the left of {@code on}), or all there are; null = nothing
     * @param as   how much of it; null = as much as there is on the cable
     * @param red  the strength of its redstone: a number or a signal's, 0 to 15
     */
    public record Settings(Condition on, Condition off, Term say, Integer as, Term red) {
        public static final Settings NEW = new Settings(new Condition(Term.EACH, Op.MORE, Term.of(0)), null, null, 1, Term.of(15));

        public String text() {
            return on.text() + "\t" + (off == null ? "\t\t" : off.text()) + "\t" + (say == null ? "" : say.text()) + "\t" + (as == null ? "" : as) + "\t" + red.text();
        }

        /** Null if it is no good. */
        public static Settings parse(String s) {
            String[] p = s == null ? new String[0] : s.split("\t", -1);
            if (p.length != 9) return null;
            Condition on = Condition.parse(p[0], p[1], p[2]), off = p[3].isEmpty() ? null : Condition.parse(p[3], p[4], p[5]);
            Term say = p[6].isEmpty() ? null : Term.parse(p[6]), as = p[7].isEmpty() ? null : Term.parse("=" + p[7]), red = Term.parse(p[8]);
            if (on == null || off == null && !p[3].isEmpty() || say == null && !p[6].isEmpty() || as == null && !p[7].isEmpty() || red == null) return null;
            if (say != null && !say.is(Term.Kind.SIGNAL) && !say.is(Term.Kind.EACH) || red.is(Term.Kind.EACH) || red.is(Term.Kind.ALL)) return null;
            return new Settings(on, off, say, as == null ? null : as.number(), red);
        }
    }

    public final Settings set;
    private boolean on;
    private int strength;

    public Comparer(Settings set, boolean on) {
        this.set = set;
        this.on = on;
        // Until it has heard something: most give a fixed strength
        strength = on && set.red.is(Term.Kind.NUMBER) ? Math.max(0, Math.min(15, set.red.number())) : 0;
    }

    public boolean on() {
        return on;
    }

    /** 0..15, 0 while it is off. */
    public int strength() {
        return strength;
    }

    @Override
    public boolean split() {
        return true;
    }

    @Override
    public Signals think(In in) {
        if (set.off == null) on = set.on.test(in);
        else on = (on || set.on.test(in)) && !set.off.test(in);
        strength = on ? Math.max(0, Math.min(15, set.red.value(in))) : 0;
        if (!on || set.say == null) return Signals.NONE;
        if (set.say.is(Term.Kind.SIGNAL)) return Signals.of(set.say.signal(), set.as != null ? set.as : in.get(Sig.key(set.say.signal())));
        Condition c = set.on;
        boolean pick = c.a().is(Term.Kind.EACH) && set.off == null;
        int right = pick ? c.b().value(in) : 0, skip = pick && c.b().is(Term.Kind.SIGNAL) ? Sig.key(c.b().signal()) : -1;
        In.Pad pad = new In.Pad();
        for (In.Walk w = in.walk(); w.next(); ) {
            if (pick && (w.key == skip || !c.op().test(w.count, right))) continue;
            pad.add(w.key, set.as != null ? set.as : w.count);
        }
        return pad.done();
    }
}
