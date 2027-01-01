package io.github.pirut.clamorworks.logistics;

/** Canvas, Link, Glide. Speed is in belt units a tick (256 units to a block); reach is the blocks between two dive ends. */
public enum BeltTier {
    CANVAS("canvas", 16, 4),
    LINK("link", 32, 6),
    GLIDE("glide", 64, 8);

    public final String id;
    public final int speed;
    public final int reach;

    BeltTier(String id, int speed, int reach) {
        this.id = id;
        this.speed = speed;
        this.reach = reach;
    }

    /** Blocks a tick. */
    public double blocksPerTick() {
        return speed / 256.0;
    }
}
