package io.github.pirut.chunks3.client;

import javax.annotation.Nullable;

/**
 * Whether real-cube zoom patches are enabled on this client. Default ON; pass
 * {@code -Dchunks3.zoom.cubes=false} or disable {@code zoomCubes} in client settings to stay on LOD.
 */
public final class ZoomCubes {
    private ZoomCubes() {}

    /** Default ON; false only when explicitly disabled via {@code -Dchunks3.zoom.cubes=false} or config. */
    public static final boolean ENABLED = isEnabled(System.getProperty("chunks3.zoom.cubes"));

    static boolean isEnabled(@Nullable String raw) {
        return raw == null || !"false".equalsIgnoreCase(raw.trim());
    }
}
