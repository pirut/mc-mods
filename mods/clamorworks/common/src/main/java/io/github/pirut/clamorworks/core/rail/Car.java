package io.github.pirut.clamorworks.core.rail;

/** One car of a train. What is inside is the game side's business; only how full it is matters here. */
public final class Car {
    public final int id;
    public final CarKind kind;
    /** True if it stands with its back to the way the train goes. */
    public boolean flipped;
    /** 0 empty to 1 full to the last slot. */
    public double load;
    /** An engine's fire: how many ticks of full work are left in it. */
    public double heat;
    /** What the fuel in it is worth: factors on its pull and on the train's top speed. */
    public double pull = 1, top = 1;
    /** Whatever the game keeps for this car: slots, a tank, its health. */
    public Object box;

    public Car(int id, CarKind kind) {
        this.id = id;
        this.kind = kind;
    }

    double mass() {
        return kind.empty + (kind.full - kind.empty) * load;
    }
}
