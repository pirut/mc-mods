package io.github.pirut.clamorworks.core.rail;

/** One line of a train's route: a station by name, and when to leave it again. */
public final class Stop {
    public enum Leave {
        /** Every car is full. */
        FULL,
        /** Every car is empty. */
        EMPTY,
        /** After some seconds. */
        TIME,
        /** Nothing went in or out for some seconds. */
        QUIET,
        /** The station post gets a signal. */
        SIGNAL;

        private static final Leave[] ALL = values();

        public static Leave of(int ordinal) {
            return ALL[Math.max(0, Math.min(ALL.length - 1, ordinal))];
        }
    }

    /** When a train goes there at all: else it skips this line and looks at the next one. */
    public enum When {
        ALWAYS,
        /** Its engines are low on fuel. */
        LOW_FUEL,
        /** A post by that name gets a signal. */
        SIGNAL;

        private static final When[] ALL = values();

        public static When of(int ordinal) {
            return ALL[Math.max(0, Math.min(ALL.length - 1, ordinal))];
        }
    }

    public static final int LONGEST = 3600;

    public String station;
    public Leave leave;
    /** For TIME and QUIET. */
    public int seconds;
    /** Leaves after this many seconds whatever the rule says; 0 = never. */
    public int atMost;
    public When when = When.ALWAYS;

    public Stop(String station, Leave leave, int seconds, int atMost, When when) {
        this(station, leave, seconds, atMost);
        this.when = when;
    }

    public Stop(String station, Leave leave, int seconds, int atMost) {
        this.station = station;
        this.leave = leave;
        this.seconds = clamp(seconds);
        this.atMost = clamp(atMost);
    }

    private static int clamp(int s) {
        return Math.max(0, Math.min(LONGEST, s));
    }

    public Stop copy() {
        return new Stop(station, leave, seconds, atMost, when);
    }
}
