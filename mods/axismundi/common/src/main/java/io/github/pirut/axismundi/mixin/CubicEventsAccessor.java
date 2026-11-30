package io.github.pirut.axismundi.mixin;

import io.github.pirut.chunks3.CubicEvents;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct access to Chunks3's unchanged {@code CubicEvents.ARRIVALS} list for immediate Axis handoff cancellation. */
@Mixin(value = CubicEvents.class, remap = false)
public interface CubicEventsAccessor {
    @Accessor(value = "ARRIVALS", remap = false)
    static List<?> axismundi$arrivals() {
        throw new AssertionError();
    }
}
