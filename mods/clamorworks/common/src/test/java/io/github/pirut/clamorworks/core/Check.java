package io.github.pirut.clamorworks.core;

/** Bare assertions, so the checks run with plain java as well as under JUnit. */
final class Check {
    static long count;

    static void that(boolean ok, String what) {
        count++;
        if (!ok) throw new AssertionError(what);
    }

    static void equal(Object want, Object got, String what) {
        count++;
        if (!want.equals(got)) throw new AssertionError(what + ": wanted " + want + ", got " + got);
    }

    static void near(double want, double got, double by, String what) {
        count++;
        if (!(Math.abs(want - got) <= by)) throw new AssertionError(what + ": wanted " + want + ", got " + got);
    }

    private Check() {}
}
