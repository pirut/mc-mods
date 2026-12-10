package io.github.pirut.microcosm.client;

import io.github.pirut.chunks3.client.CubeMeshes;
import io.github.pirut.microcosm.ZoneLight;
import io.github.pirut.microcosm.net.ZoneLightPayload;
import net.minecraft.client.Minecraft;

/** The client's end of {@link ZoneLight}: what the server says of the normal world's light is taken in, and the small cubes it lights are meshed again. */
public final class ZoneLightClient {
    private ZoneLightClient() {}

    public static void handle(ZoneLightPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (int i = 0; i < payload.spaces().length; i++) {
            if (ZoneLight.told(mc.level, payload.spaces()[i], payload.lights()[i])) ZoneLight.cubes(io.github.pirut.microcosm.Slots.CLIENT, payload.spaces()[i], CubeMeshes::relight);
        }
    }
}
