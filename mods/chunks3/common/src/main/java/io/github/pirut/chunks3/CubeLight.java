package io.github.pirut.chunks3;

import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * Lights one cube from its 48-block neighbourhood: skylight above each column's sky top, block
 * light from emitters, both spread breadth-first. The server and the client mesher share it so
 * gameplay and rendering agree. Safe on worker threads; it only reads copied containers.
 */
public final class CubeLight {
    public static final int SIZE = 48;
    private static final int STRIDE = 64, STRIDE_SHIFT = 6, STRIDE_MASK = STRIDE - 1, AREA_SHIFT = 12;
    public static final int AREA = STRIDE * STRIDE, VOLUME = AREA * SIZE;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), STONE = Blocks.STONE.defaultBlockState();
    private static final ThreadLocal<Field> FIELDS = ThreadLocal.withInitial(Field::new);
    /**
     * Fills a cube whose palette holds one state at once instead of block by block, starts the skylight's spread from
     * each column's lowest sky and its neighbors' instead of looking at every block for a darker neighbor, and looks
     * for light sources only in cubes whose palette has one. Light spreads to the same levels in whatever order it
     * starts. {@code false} goes over every block, for comparing. The same light
     */
    public static final boolean FAST_LIGHT = !"false".equals(System.getProperty("chunks3.cubes.fastLight"));

    private CubeLight() {}

    /** Per-thread scratch for one neighbourhood: states and both light layers. */
    public static final class Field {
        public final BlockState[] states = new BlockState[VOLUME];
        public final byte[] sky = new byte[VOLUME], block = new byte[VOLUME];
        private final byte[] reducedOpacity = new byte[VOLUME];
        private int[] queue = new int[VOLUME];
        /** Each column's lowest sky block, or {@link #SIZE} with none. */
        private final int[] lowest = new int[SIZE * SIZE];
        /** The light let in from elsewhere for the lighting under way, or null. */
        @Nullable private AmbientLight.Seeds ambient;
    }

    /**
     * Seeds one layer of ambient light, column by column from the top: a block light passes into that is to have more
     * than it has is given it and queued to spread, and the light then falls on down through whatever is quite clear
     * without fading, as the sky's own does. Returns the queue's new tail.
     */
    private static int seed(Field field, byte[] light, int shift, int tail, int low, int high, @Nullable byte[] opacities) {
        AmbientLight.Seeds ambient = field.ambient;
        if (ambient == null) return tail;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int falling = 0;
            for (int y = high; y >= low; y--) {
                int i = index(x, y, z), level = ambient.at(x, y, z) >> shift & 15;
                if (level == 0 && falling == 0) continue;
                int opacity = opacities != null ? opacities[i] & 0xFF : opacity(field.states[i]);
                if (opacity > 0) falling = 0;
                else falling = level = Math.max(level, falling);
                if (opacity >= 15 || level <= light[i]) continue;
                light[i] = (byte) level;
                if (tail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                field.queue[tail++] = i;
            }
        }
        return tail;
    }

    public static int index(int x, int y, int z) { return (y << AREA_SHIFT) | (z << STRIDE_SHIFT) | x; }

    /**
     * Lights the neighbourhood of a cube at cube Y {@code cy}. {@code states} holds the 27 cubes
     * ordered y, then z, then x (missing cubes read as air); {@code tops} the 9 columns' sky tops.
     */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy) {
        return light(states, tops, cy, FAST_LIGHT);
    }

    /** As {@link #light(PalettedContainer[], int[][], int)}, the fast way or block by block. */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy, boolean fast) {
        return light(states, tops, cy, fast, SkylightPolicy.DEFAULT);
    }

    /** As {@link #light(PalettedContainer[], int[][], int)}, with skylight only where the dimension's policy has it. */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy, SkylightPolicy policy) {
        return light(states, tops, cy, FAST_LIGHT, policy);
    }

    /**
     * As {@link #light(PalettedContainer[], int[][], int, boolean)}: skylight is seeded and spreads only inside the
     * policy's band ({@link SkylightPolicy#hasSkylight}); block light spreads everywhere. Both ways give the same bytes.
     */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy, boolean fast, SkylightPolicy policy) {
        return light(states, tops, cy, fast, policy, null);
    }

    /**
     * As {@link #light(PalettedContainer[], int[][], int, boolean, SkylightPolicy)}, optionally accepting reduced
     * outside-served-range halo sections ({@code reducedHalos[c]} is 4,096 packed {@code (opacity << 4 | emission)}
     * bytes, indexed {@code y << 8 | z << 4 | x}). Reduced slots preserve BOTH exact 4-bit opacity and exact 4-bit
     * emission losslessly without real block IDs.
     */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy, boolean fast,
                              SkylightPolicy policy, @Nullable byte[][] reducedHalos) {
        return light(states, tops, cy, fast, policy, reducedHalos, null);
    }

    /**
     * As {@link #light(PalettedContainer[], int[][], int, boolean, SkylightPolicy, byte[][])}, with the light a mod
     * lets in from elsewhere ({@link AmbientLight}) seeded beside the sky's and the lamps' and spread with them.
     */
    public static Field light(@Nullable PalettedContainer<BlockState>[] states, @Nullable int[][] tops, int cy, boolean fast,
                              SkylightPolicy policy, @Nullable byte[][] reducedHalos, @Nullable AmbientLight.Seeds ambient) {
        Field field = FIELDS.get();
        field.ambient = ambient;
        int baseY = (cy - 1) << 4;
        // The rows of the neighbourhood skylight may reach, as indices; low > high when none.
        int low = (int) Math.max(0, (long) policy.skyMinY() - baseY), high = (int) Math.min(SIZE - 1, (long) policy.skyMaxY() - baseY);
        if (reducedHalos != null) {
            lightWithReduced(field, states, reducedHalos, tops, cy, low, high);
            return field;
        }
        if (fast) {
            fillFast(field, states);
            lightFast(field, states, tops, cy, low, high);
        } else {
            fill(field, states);
            light(field, tops, cy, low, high);
        }
        return field;
    }

    /** The centre cube's light as {@code sky << 4 | block}, indexed {@code y << 8 | z << 4 | x}. */
    public static byte[] centre(Field field) {
        byte[] light = new byte[4096];
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int i = index(x + 16, y + 16, z + 16);
            light[(y << 8) | (z << 4) | x] = (byte) (field.sky[i] << 4 | field.block[i]);
        }
        return light;
    }

    private static void fill(Field field, @Nullable PalettedContainer<BlockState>[] containers) {
        BlockState[] states = field.states;
        for (int c = 0; c < 27; c++) {
            PalettedContainer<BlockState> container = containers[c];
            int ox = (c % 3) * 16, oz = (c / 3 % 3) * 16, oy = (c / 9) * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                int base = index(ox, oy + y, oz + z);
                if (container == null) { Arrays.fill(states, base, base + 16, AIR); continue; }
                for (int x = 0; x < 16; x++) states[base + x] = container.get(x, y, z);
            }
        }
    }

    private static void fillFast(Field field, @Nullable PalettedContainer<BlockState>[] containers) {
        BlockState[] states = field.states;
        for (int c = 0; c < 27; c++) {
            PalettedContainer<BlockState> container = containers[c];
            int ox = (c % 3) * 16, oz = (c / 3 % 3) * 16, oy = (c / 9) * 16;
            BlockState only = container == null ? AIR : container.get(0, 0, 0);
            // A palette with nothing but that state can only fill the cube with it.
            if (container == null || !container.maybeHas(state -> state != only)) {
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    int base = index(ox, oy + y, oz + z);
                    Arrays.fill(states, base, base + 16, only);
                }
                continue;
            }
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                int base = index(ox, oy + y, oz + z);
                for (int x = 0; x < 16; x++) states[base + x] = container.get(x, y, z);
            }
        }
    }

    /** How much light a block takes on top of the one level every step costs. */
    public static int opacity(BlockState state) {
        return state.isAir() ? 0 : state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static void light(Field field, @Nullable int[][] tops, int cy, int skyLow, int skyHigh) {
        byte[] sky = field.sky, block = field.block;
        Arrays.fill(sky, (byte) 0);
        Arrays.fill(block, (byte) 0);
        int baseY = (cy - 1) << 4;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int[] column = tops[(z >> 4) * 3 + (x >> 4)];
            int top = column == null ? CubeWorld.MIN_Y - 1 : column[(z & 15) << 4 | (x & 15)];
            for (int y = skyHigh; y >= skyLow && baseY + y > top; y--) sky[index(x, y, z)] = 15;
        }
        int tail = 0;
        for (int y = skyLow; y <= skyHigh; y++) {
            int yBase = y << AREA_SHIFT;
            for (int z = 0; z < SIZE; z++) {
                int base = yBase | (z << STRIDE_SHIFT);
                for (int x = 0; x < SIZE; x++) {
                    int i = base | x;
                    if (sky[i] == 15 && hasDarkNeighbour(sky, i)) field.queue[tail++] = i;
                }
            }
        }
        tail = seed(field, sky, 4, tail, skyLow, skyHigh, null);
        spread(field, sky, tail, skyLow, skyHigh);
        tail = 0;
        for (int y = 0; y < SIZE; y++) {
            int yBase = y << AREA_SHIFT;
            for (int z = 0; z < SIZE; z++) {
                int base = yBase | (z << STRIDE_SHIFT);
                for (int x = 0; x < SIZE; x++) {
                    int i = base | x;
                    int emission = field.states[i].getLightEmission();
                    if (emission > 0) { block[i] = (byte) emission; field.queue[tail++] = i; }
                }
            }
        }
        tail = seed(field, block, 0, tail, 0, SIZE - 1, null);
        spread(field, block, tail, 0, SIZE - 1);
    }

    /**
     * As {@link #light(Field, int[][], int)}. The sky reaches down each column from the top to its lowest sky block, so a
     * sky block has a darker neighbor only at that lowest one (unless it is the bottom) or below a neighboring column's
     * lowest sky: the spread starts from those, column by column. Light sources are looked for only in the cubes whose
     * palette holds one.
     */
    private static void lightFast(Field field, @Nullable PalettedContainer<BlockState>[] containers, @Nullable int[][] tops, int cy,
                                  int skyLow, int skyHigh) {
        byte[] sky = field.sky, block = field.block;
        Arrays.fill(sky, (byte) 0);
        Arrays.fill(block, (byte) 0);
        int baseY = (cy - 1) << 4;
        int[] lowest = field.lowest;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int[] column = tops[(z >> 4) * 3 + (x >> 4)];
            int top = column == null ? CubeWorld.MIN_Y - 1 : column[(z & 15) << 4 | (x & 15)];
            int y = skyHigh;
            for (; y >= skyLow && baseY + y > top; y--) sky[index(x, y, z)] = 15;
            // A column with no sky in the band (under the policy's ceiling or above its floor) has none at all.
            lowest[z * SIZE + x] = y == skyHigh ? SIZE : y + 1;
        }
        int tail = 0;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int low = lowest[z * SIZE + x];
            if (low == SIZE) continue;
            // Sky blocks of this column beside a neighboring column's blocks under its sky.
            int high = low > 0 ? low : -1;
            if (x > 0) high = Math.max(high, lowest[z * SIZE + x - 1] - 1);
            if (x < SIZE - 1) high = Math.max(high, lowest[z * SIZE + x + 1] - 1);
            if (z > 0) high = Math.max(high, lowest[(z - 1) * SIZE + x] - 1);
            if (z < SIZE - 1) high = Math.max(high, lowest[(z + 1) * SIZE + x] - 1);
            for (int y = low, end = Math.min(high, skyHigh); y <= end; y++) field.queue[tail++] = index(x, y, z);
        }
        tail = seed(field, sky, 4, tail, skyLow, skyHigh, null);
        spread(field, sky, tail, skyLow, skyHigh);
        tail = 0;
        for (int c = 0; c < 27; c++) {
            PalettedContainer<BlockState> container = containers[c];
            if (container == null || !container.maybeHas(state -> state.getLightEmission() > 0)) continue;
            int ox = (c % 3) * 16, oz = (c / 3 % 3) * 16, oy = (c / 9) * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                int base = index(ox, oy + y, oz + z);
                for (int i = base; i < base + 16; i++) {
                    int emission = field.states[i].getLightEmission();
                    if (emission > 0) { block[i] = (byte) emission; field.queue[tail++] = i; }
                }
            }
        }
        tail = seed(field, block, 0, tail, 0, SIZE - 1, null);
        spread(field, block, tail, 0, SIZE - 1);
    }

    private static boolean hasDarkNeighbour(byte[] light, int i) {
        int x = i & STRIDE_MASK, z = (i >>> STRIDE_SHIFT) & STRIDE_MASK, y = i >>> AREA_SHIFT;
        return (y > 0 && light[i - AREA] < 15) || (x > 0 && light[i - 1] < 15) || (x < SIZE - 1 && light[i + 1] < 15)
                || (z > 0 && light[i - STRIDE] < 15) || (z < SIZE - 1 && light[i + STRIDE] < 15) || (y < SIZE - 1 && light[i + AREA] < 15);
    }

    /**
     * Breadth-first spread; every step costs at least one level, more through translucent blocks. Light never enters
     * rows below {@code low} or above {@code high}.
     */
    private static void spread(Field field, byte[] light, int tail, int low, int high) {
        BlockState[] states = field.states;
        int head = 0;
        while (head < tail) {
            int i = field.queue[head++];
            int level = light[i];
            if (level <= 1) continue;
            int nextMax = level - 1;
            int x = i & STRIDE_MASK, z = (i >>> STRIDE_SHIFT) & STRIDE_MASK, y = i >>> AREA_SHIFT;
            for (int d = 0; d < 6; d++) {
                int n;
                switch (d) {
                    case 0 -> { if (x == 0) continue; n = i - 1; }
                    case 1 -> { if (x == SIZE - 1) continue; n = i + 1; }
                    case 2 -> { if (z == 0) continue; n = i - STRIDE; }
                    case 3 -> { if (z == SIZE - 1) continue; n = i + STRIDE; }
                    case 4 -> { if (y <= low) continue; n = i - AREA; }
                    default -> { if (y >= high) continue; n = i + AREA; }
                }
                if (light[n] >= nextMax) continue;
                int next = level - Math.max(1, opacity(states[n]));
                if (next > light[n]) {
                    light[n] = (byte) next;
                    if (tail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                    field.queue[tail++] = n;
                }
            }
        }
    }

    private static void lightWithReduced(Field field, @Nullable PalettedContainer<BlockState>[] containers,
                                         byte[][] reducedHalos, @Nullable int[][] tops, int cy, int skyLow, int skyHigh) {
        BlockState[] states = field.states;
        byte[] opacities = field.reducedOpacity;
        byte[] sky = field.sky, block = field.block;
        Arrays.fill(sky, (byte) 0);
        Arrays.fill(block, (byte) 0);
        int blockTail = 0;
        for (int c = 0; c < 27; c++) {
            int ox = (c % 3) * 16, oz = (c / 3 % 3) * 16, oy = (c / 9) * 16;
            byte[] reduced = c < reducedHalos.length ? reducedHalos[c] : null;
            if (reduced != null && reduced.length == 4096) {
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    int base = index(ox, oy + y, oz + z);
                    int rbase = (y << 8) | (z << 4);
                    for (int x = 0; x < 16; x++) {
                        byte packed = reduced[rbase | x];
                        int op = (packed >>> 4) & 0xF;
                        int em = packed & 0xF;
                        int i = base + x;
                        states[i] = op >= 15 ? STONE : AIR;
                        opacities[i] = (byte) op;
                        if (em > 0) {
                            block[i] = (byte) em;
                            if (blockTail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                            field.queue[blockTail++] = i;
                        }
                    }
                }
                continue;
            }
            PalettedContainer<BlockState> container = containers[c];
            if (container == null) {
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    int base = index(ox, oy + y, oz + z);
                    Arrays.fill(states, base, base + 16, AIR);
                    Arrays.fill(opacities, base, base + 16, (byte) 0);
                }
                continue;
            }
            BlockState only = container.get(0, 0, 0);
            if (!container.maybeHas(s -> s != only)) {
                byte op = (byte) opacity(only);
                int em = only.getLightEmission();
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    int base = index(ox, oy + y, oz + z);
                    Arrays.fill(states, base, base + 16, only);
                    Arrays.fill(opacities, base, base + 16, op);
                    if (em > 0) {
                        for (int i = base; i < base + 16; i++) {
                            block[i] = (byte) em;
                            if (blockTail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                            field.queue[blockTail++] = i;
                        }
                    }
                }
                continue;
            }
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                int base = index(ox, oy + y, oz + z);
                for (int x = 0; x < 16; x++) {
                    BlockState state = container.get(x, y, z);
                    int i = base + x;
                    states[i] = state;
                    opacities[i] = (byte) opacity(state);
                    int em = state.getLightEmission();
                    if (em > 0) {
                        block[i] = (byte) em;
                        if (blockTail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                        field.queue[blockTail++] = i;
                    }
                }
            }
        }
        blockTail = seed(field, block, 0, blockTail, 0, SIZE - 1, opacities);
        spreadReduced(field, block, blockTail, 0, SIZE - 1);

        int baseY = (cy - 1) << 4;
        for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            int[] column = tops[(z >> 4) * 3 + (x >> 4)];
            int top = column == null ? CubeWorld.MIN_Y - 1 : column[(z & 15) << 4 | (x & 15)];
            for (int y = skyHigh; y >= skyLow && baseY + y > top; y--) sky[index(x, y, z)] = 15;
        }
        int skyTail = 0;
        for (int y = skyLow; y <= skyHigh; y++) {
            int yBase = y << AREA_SHIFT;
            for (int z = 0; z < SIZE; z++) {
                int base = yBase | (z << STRIDE_SHIFT);
                for (int x = 0; x < SIZE; x++) {
                    int i = base | x;
                    if (sky[i] == 15 && hasDarkNeighbour(sky, i)) {
                        if (skyTail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                        field.queue[skyTail++] = i;
                    }
                }
            }
        }
        skyTail = seed(field, sky, 4, skyTail, skyLow, skyHigh, opacities);
        spreadReduced(field, sky, skyTail, skyLow, skyHigh);
    }

    private static void spreadReduced(Field field, byte[] light, int tail, int low, int high) {
        byte[] opacities = field.reducedOpacity;
        int head = 0;
        while (head < tail) {
            int i = field.queue[head++];
            int level = light[i];
            if (level <= 1) continue;
            int nextMax = level - 1;
            int x = i & STRIDE_MASK, z = (i >>> STRIDE_SHIFT) & STRIDE_MASK, y = i >>> AREA_SHIFT;
            for (int d = 0; d < 6; d++) {
                int n;
                switch (d) {
                    case 0 -> { if (x == 0) continue; n = i - 1; }
                    case 1 -> { if (x == SIZE - 1) continue; n = i + 1; }
                    case 2 -> { if (z == 0) continue; n = i - STRIDE; }
                    case 3 -> { if (z == SIZE - 1) continue; n = i + STRIDE; }
                    case 4 -> { if (y <= low) continue; n = i - AREA; }
                    default -> { if (y >= high) continue; n = i + AREA; }
                }
                if (light[n] >= nextMax) continue;
                int next = level - Math.max(1, opacities[n] & 0xFF);
                if (next > light[n]) {
                    light[n] = (byte) next;
                    if (tail == field.queue.length) field.queue = Arrays.copyOf(field.queue, field.queue.length * 2);
                    field.queue[tail++] = n;
                }
            }
        }
    }
}
