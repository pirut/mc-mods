package io.github.pirut.clamorworks.logistics;

/** Stone, iron, diamond, and netherite, which only the Nether opens. Speed is in belt units a tick (256 units to a block); reach is the blocks between two dive ends. */
public enum BeltTier {
    STONE("stone", 16, 4),
    IRON("iron", 32, 6),
    DIAMOND("diamond", 64, 8),
    NETHERITE("netherite", 128, 10);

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
