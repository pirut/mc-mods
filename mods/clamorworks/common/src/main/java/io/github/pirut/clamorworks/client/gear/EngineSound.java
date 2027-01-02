package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;

/** The engine of a vehicle: each kind has one of its own, which turns higher and louder the faster it goes. */
final class EngineSound {
    /** From every vehicle that runs, every client tick. */
    static void hear(Vehicle v) {
        float fast = (float) Math.min(1, v.speed() / 20 / v.rig.top);
        switch (v.rig) {
            case BUGGY -> Hum.entity(v, Sounds.VEHICLE_BUGGY, 0.7f + 0.85f * fast, 0.55f + 0.45f * fast);
            case CRAWLER -> Hum.entity(v, Sounds.VEHICLE_CRAWLER, 0.75f + 0.45f * fast, 0.55f + 0.45f * fast);
            case WALKER -> Hum.entity(v, Sounds.VEHICLE_WALKER, 0.75f + 0.45f * fast, 0.55f + 0.45f * fast);
            // Says so itself: burner, screws and wind each in their own time
            case SKYSHIP -> {
            }
        }
    }

    private EngineSound() {}
}
