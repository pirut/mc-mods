package io.github.pirut.clamorworks.core.ledger;

/** How far back the ledger looks. Each keeps {@link #SLOTS} numbers. */
public enum Span {
    MINUTE(1), TEN(10), HOUR(60),
    /** Since the beginning: its slots grow as time goes by. */
    ALL(0);

    public static final int SLOTS = 60;

    /** Seconds in a slot; 0 for ALL. */
    final int slot;

    Span(int slot) {
        this.slot = slot;
    }
}
