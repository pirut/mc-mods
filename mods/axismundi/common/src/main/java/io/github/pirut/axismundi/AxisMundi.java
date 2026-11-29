package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicDimension;
import io.github.pirut.chunks3.SkylightPolicy;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Common entry point for Axis Mundi, invoked by both NeoForge and Fabric initializers. */
public final class AxisMundi {
    public static final String MOD_ID = "axismundi";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static volatile CubicDimension dimension;

    private AxisMundi() {}

    public static void init(String loader) {
        if (REGISTERED.compareAndSet(false, true)) {
            dimension = Cubic.register(AxisWorlds.WORLD, AxisGenerator::open)
                    .skylight(new SkylightPolicy(
                            AxisBands.SKY_MIN_Y,
                            AxisBands.SKY_MAX_Y,
                            AxisBands.SKY_TOP_MAX_Y))
                    .spawnBands(AxisBands.SPAWN_BAND_BOUNDARIES)
                    .verticalView(AxisView.INSTANCE);
            Cubic.onArrival(AxisWorlds::onCubicArrival);
        }
        LOGGER.info("Axis Mundi initialized on {}", loader);
    }

    public static CubicDimension dimension() {
        return dimension;
    }
}
