package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Hand;

/** The loader arms. {@code cycle} is the ticks from one pick to the next at full power; power is per tick of moving. */
public enum ArmKind {
    BURNER("burner_arm", 40, 1, 0, 1.6, 1, 1, 0),
    SWING("swing_arm", 24, 1, 0.8, 0.6, 1, 1, 0),
    LONG("long_arm", 24, 2, 1.0, 0.8, 1, 1, 0),
    QUICK("quick_arm", 12, 1, 1.8, 0.5, 1, 1, 0),
    BULK("bulk_arm", 16, 1, 9, 1.0, 12, 6, 8);

    public final String id;
    public final int cycle;
    /** Blocks from the arm to what it takes from, and to what it drops into. */
    public final int reach;
    public final double power;
    /** Din made by one swing. */
    public final double din;
    /** How many of one kind it takes at a swing, and how many more with every step of research. */
    private final int hand, more;
    /** Ticks it waits for the next piece before it swings with what it has. */
    public final int patience;

    ArmKind(String id, int cycle, int reach, double power, double din, int hand, int more, int patience) {
        this.id = id;
        this.cycle = cycle;
        this.reach = reach;
        this.power = power;
        this.din = din;
        this.hand = hand;
        this.more = more;
        this.patience = patience;
    }

    /** @param steps the bonus {@link io.github.pirut.clamorworks.core.TechTree#ARM_LOAD} */
    public int hand(double steps) {
        return Hand.size(hand, more, steps);
    }

    public boolean burns() {
        return this == BURNER;
    }

    public boolean filtered() {
        return this == QUICK || this == BULK;
    }
}
