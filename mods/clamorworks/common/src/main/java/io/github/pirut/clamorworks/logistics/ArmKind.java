package io.github.pirut.clamorworks.logistics;

/** The four loader arms. {@code cycle} is the ticks from one pick to the next at full power; power is per tick of moving. */
public enum ArmKind {
    BURNER("burner_arm", 40, 1, 0, 1.6),
    SWING("swing_arm", 24, 1, 0.8, 0.6),
    LONG("long_arm", 24, 2, 1.0, 0.8),
    QUICK("quick_arm", 12, 1, 1.8, 0.5);

    public final String id;
    public final int cycle;
    /** Blocks from the arm to what it takes from, and to what it drops into. */
    public final int reach;
    public final double power;
    /** Din made by one swing. */
    public final double din;

    ArmKind(String id, int cycle, int reach, double power, double din) {
        this.id = id;
        this.cycle = cycle;
        this.reach = reach;
        this.power = power;
        this.din = din;
    }

    public boolean burns() {
        return this == BURNER;
    }

    public boolean filtered() {
        return this == QUICK;
    }
}
