package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.Far;
import org.junit.jupiter.api.Test;

/** Far terrain comes in as rings growing out from the player, whatever level a column is. */
class FarRingOrderTest {
    /** Looking east from the origin. */
    private static final double LOOK_X = 1, LOOK_Z = 0;

    private static long priority(int level, int x, int z) {
        return FarRenderer.priority(Far.key(level, x, z), 0, 0, LOOK_X, LOOK_Z, Far.MIN_LEVEL, true, (l, cx, cz, bx, bz) -> false);
    }

    @Test void distanceIsAsTheCrowFliesToTheNearestPoint() {
        assertEquals(0, FarRenderer.blocksAway(-8, -8, 16, 0, 0));
        assertEquals(5, FarRenderer.blocksAway(3, 4, 32, 0, 0));
        assertEquals(10, FarRenderer.blocksAway(-42, -5, 32, 0, 0));
    }

    @Test void realColumnsAheadAreAskedForNearestFirstAcrossLevels() {
        assertTrue(FarRenderer.RING_ORDER);
        // Each level's ring, straight ahead: a coarser level's nearest drawn column is farther than a finer level's.
        long last = -1;
        for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) {
            int x = Far.hole(level) + 2;
            long rank = priority(level, x, 0);
            assertTrue(rank > last, "level " + level + " comes after the finer levels' columns nearer the player");
            last = rank;
        }
        // The far edge of a fine level comes before a coarser level's columns beyond it, not with their near edge.
        int farFine = Far.hole(2) * 2 - 1;
        assertTrue(priority(2, farFine, 0) < priority(4, Far.hole(4) + 1, 0));
    }

    @Test void aMiddleComesJustBeforeItsChildrenAndWaitsOnceTheyAreIn() {
        // The level 4 column next to the player's, and one of its four children.
        long middle = priority(4, 1, 0), child = priority(3, 2, 0), coarser = priority(5, 0, 0);
        assertTrue(middle < child, "a parent stands until its children are in, so it comes first");
        assertTrue(coarser < middle, "and its own parent before it");
        // Far columns drawn at their own level come after the middles near the player.
        assertTrue(middle < priority(4, Far.hole(4) + 1, 0));
        long done = FarRenderer.priority(Far.key(4, 1, 0), 0, 0, LOOK_X, LOOK_Z, Far.MIN_LEVEL, true, (l, cx, cz, bx, bz) -> true);
        assertTrue(done > priority(8, Far.hole(8) + 3, 0), "with its children in it is no longer needed");
    }

    @Test void fourSiblingsCountAsInViewTogether() {
        // Looking east from just east of a level 3 column's west edge: its west children are behind, its east ones ahead.
        int width = Far.width(2);
        long ahead = FarRenderer.priority(Far.key(2, -3, 0), 0, 0, LOOK_X, LOOK_Z, Far.MIN_LEVEL, true, (l, cx, cz, bx, bz) -> false);
        long sibling = FarRenderer.priority(Far.key(2, -4, 0), 0, 0, LOOK_X, LOOK_Z, Far.MIN_LEVEL, true, (l, cx, cz, bx, bz) -> false);
        // Both behind the player under one parent: the same weight, so only their own distance tells them apart.
        long gap = sibling - ahead;
        assertTrue(gap > 0 && gap <= (long) (width * io.github.pirut.chunks3.ViewOrder.BEHIND) * 32 + 32, "siblings stay close in the order: " + gap);
    }
}
