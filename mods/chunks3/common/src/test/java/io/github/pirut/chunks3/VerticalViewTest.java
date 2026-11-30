package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class VerticalViewTest {
    @Test
    void shownRangeIsWholeAndFadesLinearlyToTheHiddenBounds() {
        VerticalView view = VerticalView.between(0, 100, 10);
        assertEquals(1.0, view.seen(0));
        assertEquals(1.0, view.seen(50));
        assertEquals(1.0, view.seen(100));
        assertEquals(0.5, view.seen(-5), 1e-9);
        assertEquals(0.5, view.seen(105), 1e-9);
        assertEquals(0.0, view.seen(-10));
        assertEquals(0.0, view.seen(110));
        assertEquals(0.0, view.seen(-1000));
        assertEquals(0.0, view.seen(1000));
    }

    @Test
    void allShowsEverythingAndSaysSo() {
        assertTrue(VerticalView.ALL.all());
        assertEquals(1.0, VerticalView.ALL.seen(-1e9));
        assertEquals(1.0, VerticalView.ALL.seen(1e9));
        assertFalse(VerticalView.between(0, 1, 1).all());
        // A view open on one side only is not everything.
        assertFalse(new VerticalView(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, 10, 20).all());
        assertEquals(1.0, new VerticalView(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, 10, 20).seen(-1e9));
    }

    @Test
    void anySeenIsFalseOnlyWhereEverythingIsHidden() {
        VerticalView view = VerticalView.between(0, 100, 10);
        assertTrue(view.anySeen(-20, -9));
        assertFalse(view.anySeen(-30, -10));
        assertTrue(view.anySeen(109, 130));
        assertFalse(view.anySeen(110, 130));
        assertTrue(view.anySeen(-500, 500));
    }

    @Test
    void boundsOutOfOrderAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new VerticalView(0, -1, 5, 6));
        assertThrows(IllegalArgumentException.class, () -> new VerticalView(0, 1, 0.5, 6));
        assertThrows(IllegalArgumentException.class, () -> new VerticalView(0, 1, 5, 4));
        assertThrows(IllegalArgumentException.class, () -> new VerticalView(Double.NaN, 1, 5, 6));
        // A view hiding every height is allowed.
        assertEquals(0.0, new VerticalView(5, 5, 5, 5).seen(5));
    }

    @Test
    void dimensionsHaveNoViewUntilOneIsSet() {
        CubicDimension dimension = new CubicDimension(null, null, false);
        assertNull(dimension.verticalView());
        VerticalView.Policy policy = y -> VerticalView.between(y - 10, y + 10, 4);
        assertSame(policy, dimension.verticalView(policy).verticalView());
        // The far view defaults to the near one.
        assertEquals(policy.near(5), policy.far(5));
    }
}
