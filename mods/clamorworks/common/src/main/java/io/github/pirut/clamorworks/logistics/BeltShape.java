package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import net.minecraft.util.StringRepresentable;

/** The look of a belt block. LEFT and RIGHT are curves, named after the side the items come in from. */
public enum BeltShape implements StringRepresentable {
    STRAIGHT("straight"),
    LEFT("left"),
    RIGHT("right"),
    UP("up"),
    DOWN("down");

    private final String name;

    BeltShape(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public boolean sloped() {
        return this == UP || this == DOWN;
    }

    public BeltGraph.Slope slope() {
        return this == UP ? BeltGraph.Slope.UP : this == DOWN ? BeltGraph.Slope.DOWN : BeltGraph.Slope.FLAT;
    }

    static BeltShape of(BeltGraph.Shape curve) {
        return switch (curve) {
            case STRAIGHT -> STRAIGHT;
            case LEFT -> LEFT;
            case RIGHT -> RIGHT;
        };
    }
}
