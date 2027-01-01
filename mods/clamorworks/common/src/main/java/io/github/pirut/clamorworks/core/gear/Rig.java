package io.github.pirut.clamorworks.core.gear;

/** The vehicles. Speeds are blocks per tick, angles degrees. */
public enum Rig {
    //      id         wide  high health  top  back  accel coast brake turn  fuel din  trunk step
    BUGGY  ("buggy",   1.9f, 1.5f, 80,  0.62, 0.22, 0.016, 0.010, 0.05, 4.2, 1.0, 0.25, 27, 1.1f),
    CRAWLER("crawler", 2.9f, 2.4f, 400, 0.27, 0.17, 0.008, 0.016, 0.03, 2.4, 2.0, 0.60, 36, 1.3f),
    WALKER ("walker",  2.6f, 2.6f, 300, 0.24, 0.16, 0.007, 0.012, 0.02, 2.0, 2.4, 0.45, 54, 0f),
    /** Flies by {@link Flight}; its box is only the middle of the boat. */
    SKYSHIP("skyship", 3.0f, 2.2f, 450, Flight.TOP, Flight.BACK, 0.009, 0.007, 0.01, Flight.TURN, 1.0, 0.30, 54, 0f);

    /** How far the underside of a standing walker is above the ground, and of a kneeling one. */
    public static final double STANDS = 4.5, KNEELS = 0.55;

    /** Entity, item and model id. */
    public final String id;
    public final float width, height;
    public final double health, top, back, accel, coast, brake, turn;
    /** Burn time used per tick of driving: 1 is a furnace's. */
    public final double fuel;
    public final double din;
    /** Trunk slots. */
    public final int trunk;
    /** Blocks it drives up in its stride. */
    public final float step;

    Rig(String id, float width, float height, double health, double top, double back, double accel, double coast, double brake, double turn,
        double fuel, double din, int trunk, float step) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.health = health;
        this.top = top;
        this.back = back;
        this.accel = accel;
        this.coast = coast;
        this.brake = brake;
        this.turn = turn;
        this.fuel = fuel;
        this.din = din;
        this.trunk = trunk;
        this.step = step;
    }

    /** What part of a blow at a rider the vehicle takes instead. */
    public double shelters() {
        return switch (this) {
            case BUGGY -> 0.35;
            case CRAWLER -> 0.9;
            case WALKER -> 0.75;
            case SKYSHIP -> 0.6;
        };
    }

    /** Only tracks and legs turn on the spot. */
    public boolean turnsInPlace() {
        return this != BUGGY;
    }

    /** Damage to what is run over at full speed. */
    public double crushes() {
        return switch (this) {
            case BUGGY -> 9;
            case CRAWLER -> 26;
            case WALKER, SKYSHIP -> 0;
        };
    }

    /** Blocks it needs each way to be put down, and how high. */
    public int wide() {
        return this == SKYSHIP ? 12 : (int) Math.ceil(width);
    }

    public int high() {
        return this == SKYSHIP ? 9 : (int) Math.ceil(height);
    }

    public static Rig byId(String id) {
        for (Rig r : values()) if (r.id.equals(id)) return r;
        return null;
    }
}
