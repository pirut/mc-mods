package io.github.pirut.chunks3.client;

import java.util.List;
import javax.annotation.Nullable;

/**
 * The zoom patch's tiles far terrain leaves out this frame, as the far shaders take them (see
 * {@link FarShaders#PATCH_MASK_CODE}): for each tile its corner and its lowest and highest block from the camera, as
 * drawn (dropped by the Earth's curve at its middle), worked out in double and only then made floats, and the box round
 * them all. At most {@link #MAX} tiles, nearest first as given.
 */
record ZoomMask(int count, float[] tiles, float[] bounds) {
    static final int MAX = FarShaders.PATCH_TILES;

    /** A tile: cube column {@code cx}, {@code cz}, cube Y {@code minY} to {@code maxY}, drawn {@code drop} blocks low. */
    record Box(int cx, int cz, int minY, int maxY, double drop) {}

    /**
     * Whether the patch draws, and so masks far terrain, this frame: only with the flag on, far terrain in its own depth
     * (the patch draws there and nowhere else), no shader pack, and the patch's shader built. On any other frame the
     * mask is off too, so it never cuts a hole the patch does not fill.
     */
    static boolean gate(boolean enabled, boolean precise, boolean pack, boolean shaderReady) {
        return enabled && precise && !pack && shaderReady;
    }

    /** The mask for these tiles from a camera at {@code camX}, {@code camY}, {@code camZ}; null for no tiles. */
    @Nullable static ZoomMask of(List<Box> boxes, double camX, double camY, double camZ) {
        int count = Math.min(MAX, boxes.size());
        if (count == 0) return null;
        float[] tiles = new float[count * 4];
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (int i = 0; i < count; i++) {
            Box box = boxes.get(i);
            float x = CameraSpace.relative(box.cx * 16.0, camX), z = CameraSpace.relative(box.cz * 16.0, camZ);
            tiles[i * 4] = x;
            tiles[i * 4 + 1] = z;
            tiles[i * 4 + 2] = CameraSpace.relative(box.minY * 16.0 - box.drop, camY);
            tiles[i * 4 + 3] = CameraSpace.relative((box.maxY + 1) * 16.0 - box.drop, camY);
            bounds[0] = Math.min(bounds[0], x);
            bounds[1] = Math.min(bounds[1], z);
            bounds[2] = Math.max(bounds[2], x + 16);
            bounds[3] = Math.max(bounds[3], z + 16);
        }
        return new ZoomMask(count, tiles, bounds);
    }

    /**
     * Where a cube's corner is drawn from the camera: subtracted in double, then made a float, so a patch twenty million
     * blocks out is placed as finely as one at the origin (see {@link CameraSpace}); {@code drop} lowers it for the curve.
     */
    static float[] origin(int cubeX, int cubeY, int cubeZ, double camX, double camY, double camZ, double drop) {
        return new float[] {CameraSpace.relative(cubeX * 16.0, camX), CameraSpace.relative(cubeY * 16.0 - drop, camY), CameraSpace.relative(cubeZ * 16.0, camZ)};
    }

    /**
     * The old precise-depth hook ({@link FarRenderer#preciseDepth}) with the patch chained in: {@code ours} or whatever
     * was set before, asking ours first. The patch never replaces what another mod set.
     */
    static java.util.function.BooleanSupplier chain(java.util.function.BooleanSupplier before, java.util.function.BooleanSupplier ours) {
        return () -> ours.getAsBoolean() || before.getAsBoolean();
    }

    /**
     * Whether a point drawn at {@code x}, {@code y}, {@code z} from the camera lies in a tile of the mask, as the shader
     * tests the voxel behind a face: for the tests.
     */
    boolean hides(float x, float y, float z) {
        if (x < bounds[0] || z < bounds[1] || x > bounds[2] || z > bounds[3]) return false;
        for (int i = 0; i < count; i++) {
            float tx = tiles[i * 4], tz = tiles[i * 4 + 1];
            if (x >= tx && x <= tx + 16 && z >= tz && z <= tz + 16 && y >= tiles[i * 4 + 2] && y <= tiles[i * 4 + 3]) return true;
        }
        return false;
    }
}
