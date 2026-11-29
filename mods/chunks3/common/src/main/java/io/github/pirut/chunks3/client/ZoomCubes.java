package io.github.pirut.chunks3.client;

/**
 * Whether zoom cubes are turned on ({@code -Dchunks3.zoom.cubes=true}). Kept on its own so reading it with the flag
 * off does not initialise {@link ZoomPatch} or parse its tunables.
 */
final class ZoomCubes {
    private ZoomCubes() {}

    /** {@code -Dchunks3.zoom.cubes=true} turns zoom cubes on. */
    static final boolean ENABLED = Boolean.getBoolean("chunks3.zoom.cubes");
}
