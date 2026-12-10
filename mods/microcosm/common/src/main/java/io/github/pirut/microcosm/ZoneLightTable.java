package io.github.pirut.microcosm;

/**
 * The light {@link ZoneLight} lets into the 48 small blocks each way round one cube, block by block. Plain arithmetic,
 * no Minecraft classes.
 */
final class ZoneLightTable {
    private ZoneLightTable() {}

    /**
     * @param x0     the real small block the 48 start at, with {@code y0} and {@code z0}
     * @param lights the light of the block spaces at the eight corners of the 48 (x, then y, then z in the corner's
     *               number), each as {@code ZoneLight} packs it; 0 for none
     * @return {@code sky << 4 | lamp} for each block, indexed {@code (y * 48 + z) * 48 + x}
     */
    static byte[] of(int x0, int y0, int z0, long[] lights) {
        byte[] table = new byte[48 * 48 * 48];
        float[][] sky = new float[8][], lamp = new float[8][];
        for (int i = 0; i < 8; i++) {
            if (lights[i] == 0) continue;
            sky[i] = new float[8];
            lamp[i] = new float[8];
            for (int c = 0; c < 8; c++) {
                sky[i][c] = lights[i] >>> c * 4 & 15;
                lamp[i][c] = lights[i] >>> 32 + c * 4 & 15;
            }
        }
        int scale = MicroSpace.SCALE;
        // Which of the two spaces each way a row of the neighbourhood lies in: the first until its last small block.
        int splitX = scale - MicroSpace.local(x0), splitY = scale - MicroSpace.local(y0), splitZ = scale - MicroSpace.local(z0);
        for (int y = 0; y < 48; y++) {
            int ly = MicroSpace.local(y0 + y);
            // Every row, from the floor of its space up. (The lowest 28 were once left out as the small ground's own band,
            // lit only by what fell into it: but a space of water is water to its floor, light does not fall through
            // water, and the bed of every small sea was in the dark.)
            float v = (ly + 0.5F) / scale;
            for (int z = 0; z < 48; z++) {
                float w = (MicroSpace.local(z0 + z) + 0.5F) / scale;
                int row = (y < splitY ? 0 : 2) | (z < splitZ ? 0 : 4);
                for (int x = 0; x < 48; x++) {
                    int i = row | (x < splitX ? 0 : 1);
                    if (sky[i] == null) continue;
                    float u = (MicroSpace.local(x0 + x) + 0.5F) / scale;
                    table[(y * 48 + z) * 48 + x] = (byte) (Math.round(mix(sky[i], u, v, w)) << 4 | Math.round(mix(lamp[i], u, v, w)));
                }
            }
        }
        return table;
    }

    /** A value between those at a space's eight corners (x, then y, then z in the corner's number). */
    static float mix(float[] at, float u, float v, float w) {
        float low = (at[0] * (1 - u) + at[1] * u) * (1 - v) + (at[2] * (1 - u) + at[3] * u) * v;
        float high = (at[4] * (1 - u) + at[5] * u) * (1 - v) + (at[6] * (1 - u) + at[7] * u) * v;
        return low * (1 - w) + high * w;
    }
}
