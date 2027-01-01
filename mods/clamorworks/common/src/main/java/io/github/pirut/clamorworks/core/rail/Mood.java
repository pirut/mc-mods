package io.github.pirut.clamorworks.core.rail;

/** What a train is doing, or waiting for. */
public enum Mood {
    /** Stands still and is not meant to go. */
    PARKED,
    /** Somebody drives it. */
    DRIVEN, ROLLING, LOADING,
    /** The track ahead is taken by another train. */
    TRACK_TAKEN,
    /** The track ahead is free, but going on now would leave some train stuck. */
    LETTING_BY,
    /** A signal ahead is held at red from outside. */
    HELD,
    /** Every station by that name has as many trains as it may have. */
    STATION_FULL,
    NO_STATION, NO_WAY, NO_ROUTE, NO_ENGINE,
    /** Out of fuel: crawls. */
    NO_FUEL,
    /** The rail under it or right in front of it is gone. */
    BROKEN_TRACK,
    /** The loop is shorter than the train. */
    TOO_LONG;

    private static final Mood[] ALL = values();

    public static Mood of(int ordinal) {
        return ALL[Math.max(0, Math.min(ALL.length - 1, ordinal))];
    }

    /** Whether a player should see to it. */
    public boolean trouble() {
        return this == NO_STATION || this == NO_WAY || this == NO_FUEL || this == NO_ENGINE || this == BROKEN_TRACK || this == TOO_LONG;
    }
}
