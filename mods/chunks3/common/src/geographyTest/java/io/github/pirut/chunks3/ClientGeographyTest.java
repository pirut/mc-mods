package io.github.pirut.chunks3;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientGeographyTest {
    @Test void dimensionResolvesActiveSessionWithoutCachingTheProjection() {
        ClientGeography projected = new ClientGeography() {
            public double groundMetresPerBlock(double x, double z) { return x / z; }
            public Point point(double x, double z) { return new Point(z / 10, x / 10); }
            public int seaLevel() { return 63; }
        };
        var session = new AtomicReference<ClientGeography>();
        CubicDimension earth = new CubicDimension(null, null, false).clientGeography(level -> session.get());
        CubicDimension standalone = new CubicDimension(null, null, true);
        assertNull(earth.geography(null));
        session.set(projected);
        var active = earth.geography(null);
        assertEquals(0.5f, ClientGeography.hazeScale(active, 1, 400, 200));
        assertEquals(new ClientGeography.Point(20, 40), active.point(400, 200));
        assertEquals(63, active.seaLevel());
        assertNull(standalone.geography(null));
        session.set(null);
        assertNull(earth.geography(null));
        assertEquals(1f, ClientGeography.hazeScale(null, 0, 400, 200));
        double z = 6378137 / 2.0;
        assertEquals((float) (Math.cosh(1) / 2), ClientGeography.hazeScale(null, 2, 400, z));
    }
}
