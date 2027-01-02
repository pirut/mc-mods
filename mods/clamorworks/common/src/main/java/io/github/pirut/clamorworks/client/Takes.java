package io.github.pirut.clamorworks.client;

import java.util.List;

/** A screen with places for pictures of things, which may also be dragged there out of another mod's list. */
public interface Takes {
    /** A place on the screen, in its pixels, and what puts a thing there. */
    record Place(int x, int y, int w, int h, Runnable put) {}

    /** Every place that would take it. By id, as in core/Ways: "minecraft:coal", "fluid:water". */
    List<Place> places(String id);

    /** Where the screen's own panel is, so that a list can stand beside it: x, y, width, height. */
    int[] panel();
}
