package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import io.github.pirut.chunks3.client.CubeMeshes;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.gen.Profile;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The small world round a small player, as real cubes of real blocks: the blocks of each block space near them are
 * worked out, kept in 16-block cubes as a Cubic world keeps its own, and lit and meshed by the Chunks3 cube mesher,
 * then drawn 128 times smaller where they are. The nearest spaces have every small block, with the light, the shadows
 * and every dug and placed block of a true world of blocks; spaces further off are cubes of coarser blocks, 2, 4 and 8
 * small blocks to one, as a Cubic world's far ground is. {@link MiniWorlds} draws what is further off still, and
 * takes over whenever the cubes of a space are not ready.
 *
 * <p>The blocks are worked out and meshed off the client thread. The client thread only plans, takes in what is
 * finished, and puts single changed blocks into the cubes it holds.
 */
public final class SmallCubes {
    private SmallCubes() {}

    /** How many block spaces from the player's own are drawn as cubes: sideways, and up and down. */
    private static final int REACH = 5, REACH_UP = 3;

    /**
     * How coarse the cubes of a space are, by how far it is from the player: every small block of the spaces within
     * three quarters of a block of where the player stands, then one block of a cube for 2, 4 and 8 small blocks each
     * way, a block further out each. Measured from the player and not from the player's block, so the space a player
     * walks into has had every small block for most of a block's walk already: no change of detail is ever underfoot.
     */
    private static int step(double far) {
        return far < 0.75 ? 1 : far < 1.75 ? 2 : far < 2.75 ? 4 : 8;
    }

    /** How far a space is from the player, in blocks: nothing for the player's own, and a block for each space up or down past the first. */
    private static double far(double px, double pz, int bx, int bz, int dy) {
        double x = px < bx ? bx - px : px > bx + 1 ? px - bx - 1 : 0, z = pz < bz ? bz - pz : pz > bz + 1 ? pz - bz - 1 : 0;
        return Math.max(Math.max(x, z), Math.abs(dy) - 2);
    }

    /** A space keeps the coarseness it has until the player is well past the line, so a player on a line does not have it made over and over. */
    private static final double SLACK = 0.12;
    /** Mesh jobs handed out in one tick, and meshes taken in in one frame. */
    private static final int JOBS_A_TICK = 48, UPLOADS_A_FRAME = 64;
    /** How long, at the most, handing out mesh jobs may take of one tick and taking meshes in may take of one frame. */
    private static final long MESH_NANOS = 2_500_000, UPLOAD_NANOS = 2_000_000;
    private static long uploaded;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, work -> {
        Thread thread = new Thread(work, "Microcosm small cubes");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    /** One block space's small blocks, in cubes, and their meshes. */
    private static final class Volume {
        final long space;
        final int bx, by, bz, stamp;
        /** Small blocks to one block of these cubes each way; blocks each way in the space at that size; cubes each way. */
        final int step, n, c;
        final PalettedContainer<BlockState>[] cubes;
        /** For each column of cubes, the height in this space's blocks of the highest block that stops sky light. */
        final int[][] tops;
        @Nullable PalettedContainerRO<Holder<Biome>> biome;
        /** Each cube's meshes, by layer. */
        final VertexBuffer[][] drawn;
        /** Goes up each time a cube is sent to be meshed: an older mesh that comes back late is thrown away. */
        final int[] version;
        final boolean[] meshed, queued;
        /** Cubes with something in them that have never been meshed: the space is shown once there are none. */
        int waiting;
        boolean closed;
        /** How the light of the normal world where this space is colours it: a cave's small world is as dark as the cave. */
        /** The light at the space's eight corners, 0 to 1 (see {@link #cornerLight}), and whether it has been looked up yet. */
        final float[] sky = {1, 1, 1, 1, 1, 1, 1, 1}, lamp = new float[8];
        boolean lit;
        /** Whether a plant of the normal world is grown here in small blocks: the game's own flat one is then not drawn. */
        volatile boolean grown;
        /** Whether this is a small sea in a block of water or lava: the game's own flat sheet of it is then not drawn. */
        volatile boolean sea;
        /** Whether lamps or a fire burn here, in a village, a camp or a tower: by night the space is lit by them. */
        volatile boolean lamps;

        @SuppressWarnings("unchecked")
        Volume(long space, int stamp, int step) {
            this.space = space;
            this.stamp = stamp;
            this.step = step;
            n = MicroSpace.SCALE / step;
            c = n / 16;
            bx = BlockPos.getX(space);
            by = BlockPos.getY(space);
            bz = BlockPos.getZ(space);
            cubes = new PalettedContainer[c * c * c];
            tops = new int[c * c][];
            drawn = new VertexBuffer[c * c * c][];
            version = new int[c * c * c];
            meshed = new boolean[c * c * c];
            queued = new boolean[c * c * c];
        }

        int cube(int lx, int ly, int lz) { return ((ly >> 4) * c + (lz >> 4)) * c + (lx >> 4); }

        void set(int lx, int ly, int lz, BlockState state) {
            int i = cube(lx, ly, lz);
            PalettedContainer<BlockState> cube = cubes[i];
            if (cube == null) {
                if (state.isAir()) return;
                cubes[i] = cube = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
            }
            cube.set(lx & 15, ly & 15, lz & 15, state);
        }

        BlockState get(int lx, int ly, int lz) {
            PalettedContainer<BlockState> cube = cubes[cube(lx, ly, lz)];
            return cube == null ? AIR : cube.get(lx & 15, ly & 15, lz & 15);
        }

        /** Works out again where sky light stops in one column of blocks. */
        void top(int lx, int lz) {
            int column = (lz >> 4) * c + (lx >> 4);
            int[] heights = tops[column];
            if (heights == null) {
                tops[column] = heights = new int[256];
                Arrays.fill(heights, Integer.MIN_VALUE);
            }
            int top = Integer.MIN_VALUE;
            for (int ly = n - 1; ly >= 0; ly--) {
                if (stopsSky(get(lx, ly, lz))) {
                    top = by * n + ly;
                    break;
                }
            }
            heights[(lz & 15) << 4 | lx & 15] = top;
        }

        void close() {
            closed = true;
            for (int i = 0; i < drawn.length; i++) drop(i);
        }

        void drop(int cube) {
            VertexBuffer[] layers = drawn[cube];
            if (layers == null) return;
            for (VertexBuffer layer : layers) if (layer != null) layer.close();
            drawn[cube] = null;
        }
    }

    private static boolean stopsSky(BlockState state) {
        // Daylight goes down through the small sea: its bed is seen from the shore.
        return !state.isAir() && !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)
                && state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) > 0;
    }

    private record Meshed(Volume volume, int cube, int version, List<CubeMeshes.Layer> layers) {}

    /** The spaces drawn as cubes, and those being made ready to be: a space is shown as it was until its new cubes are all meshed. */
    private static final Long2ObjectOpenHashMap<Volume> SHOWN = new Long2ObjectOpenHashMap<>(), COMING = new Long2ObjectOpenHashMap<>();
    private static final LongOpenHashSet SAMPLING = new LongOpenHashSet();
    private static final ConcurrentLinkedQueue<Volume> SAMPLED = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Meshed> MESHED = new ConcurrentLinkedQueue<>();
    private static final ArrayDeque<long[]> DIRTY = new ArrayDeque<>();
    private static ClientLevel world;
    private static MicroTerrain terrain;
    /** Whether cubes are kept ready here, and whether they are drawn: ready from part of the way down, drawn once small for good. */
    private static boolean broken, running, active;
    private static volatile boolean warned;
    /** Spaces found to have nothing small in them, and what they were then, so they are not looked into every time. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap NOTHING = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    /** Whether the small world is being drawn as cubes at all. */
    static boolean drawing() { return active && !broken; }

    /** Whether a block space is drawn here, so that nothing else need draw it. */
    static boolean covers(long space) { return active && SHOWN.containsKey(space); }

    /** How many block spaces are drawn as cubes, and how many cube meshes that is, for tests. */
    public static int[] counts() {
        int meshes = 0;
        for (Volume volume : SHOWN.values()) for (VertexBuffer[] layers : volume.drawn) if (layers != null) meshes++;
        return new int[] {SHOWN.size(), meshes, COMING.size(), DIRTY.size()};
    }

    private static void clear() {
        for (Volume volume : SHOWN.values()) volume.close();
        for (Volume volume : COMING.values()) volume.close();
        SHOWN.clear();
        COMING.clear();
        SAMPLING.clear();
        DIRTY.clear();
        NOTHING.clear();
    }

    /** The size at and under which the cubes are drawn: where the small ground has risen all the way. */
    private static final float DRAWN_UNDER = 0.01F;

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (broken) return;
        ClientLevel level = mc.level;
        MicroTerrain now = level == null ? null : InPlace.terrain(level);
        // Made ready from part of the way down, so they are there on arrival; drawn once the small ground has risen all
        // the way (a hundredth of full size and under, see MiniWorlds.weight): above that it is still rising or sinking.
        // So a player who starts to grow keeps the very blocks they stood among until they are too small to tell apart.
        boolean wanted = mc.player != null && now != null && mc.player.getScale() <= 0.2F;
        if (level != world || now != terrain) {
            clear();
            world = level;
            terrain = now;
        }
        running = wanted;
        active = wanted && mc.player.getScale() <= DRAWN_UNDER;
        if (!wanted) {
            if (!SHOWN.isEmpty() || !COMING.isEmpty()) clear();
            if (!HIDDEN.isEmpty()) hide();
            return;
        }
        try {
            takeSampled();
            if (mc.player.tickCount % 5 == 0) plan(mc.player.position());
            if (mc.player.tickCount % 5 == 2 || fresh) light(level);
            if (mc.player.tickCount % 5 == 3) hide();
            mesh();
        } catch (RuntimeException failure) {
            broken = true;
            running = false;
            active = false;
            clear();
            Microcosm.LOGGER.warn("The small world cannot be drawn as cubes here; drawing it the plain way", failure);
        }
    }

    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet HIDDEN = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static boolean hiding = true;

    /**
     * The plants of the normal world that are shown here grown of small blocks are not drawn as the game draws them,
     * flat and 128 times the size, through the middle of what grew.
     */
    private static void hide() {
        if (!hiding) return;
        HIDDEN.clear();
        if (active) for (Volume volume : SHOWN.values()) if (volume.grown) HIDDEN.add(volume.space);
        // A block of plain water or lava that is a small sea here: its own sheet lay flat through the small waves.
        if (active && world != null) for (Volume volume : SHOWN.values()) {
            if (volume.sea && world.getBlockState(BlockPos.of(volume.space)).getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) HIDDEN.add(volume.space);
        }
        try {
            CubeMeshes.hide(HIDDEN);
        } catch (RuntimeException | LinkageError failure) {
            hiding = false;
            Microcosm.LOGGER.warn("The game's own plants cannot be hidden here; they are drawn through the small ones", failure);
        }
    }

    /** How many plants of the normal world are hidden for small ones grown in their place: for tests. */
    public static int hidden() { return HIDDEN.size(); }

    /**
     * The cubes are lit as if under the open sky. The light the normal world has where a space is does the rest: its
     * cubes are drawn as much darker as that place is than open daylight, and warmer by torchlight.
     */
    private static void light(ClientLevel level) {
        fresh = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        LIGHTS.clear();
        CORNER_LIGHTS.clear();
        for (Long2ObjectOpenHashMap<Volume> held : List.of(SHOWN, COMING)) for (Volume volume : held.values()) {
            for (int corner = 0; corner < 8; corner++) {
                int x = volume.bx + (corner & 1), y = volume.by + (corner >> 1 & 1), z = volume.bz + (corner >> 2 & 1);
                int light = cornerLight(level, pos, x, y, z, volume.bx, volume.by, volume.bz);
                float sky = (light >> 8) / 255.0F, lamp = (light & 255) / 255.0F;
                // Eased, so a torch set down or a door opened does not snap the small world to a new colour.
                float ease = volume.lit ? 0.5F : 1;
                volume.sky[corner] += (sky - volume.sky[corner]) * ease;
                volume.lamp[corner] += (lamp - volume.lamp[corner]) * ease;
            }
            volume.lit = true;
        }
    }

    /** Set when a space's cubes are new, so they are lit before they are first drawn and not five ticks after. */
    private static volatile boolean fresh;
    /** The light of the spaces and of their corners, as looked up in one round of {@link #light}: each is asked for by several spaces. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap LIGHTS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(),
            CORNER_LIGHTS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    static {
        LIGHTS.defaultReturnValue(Integer.MIN_VALUE);
        CORNER_LIGHTS.defaultReturnValue(Integer.MIN_VALUE);
    }

    /** The light the normal world has in a block space, sky light and lamp light each 0 to 15 in a byte; less than nothing inside a block light does not enter. */
    private static int spaceLight(ClientLevel level, BlockPos.MutableBlockPos pos, int bx, int by, int bz) {
        long key = BlockPos.asLong(bx, by, bz);
        int light = LIGHTS.get(key);
        if (light != Integer.MIN_VALUE) return light;
        pos.set(bx, by, bz);
        light = level.getBlockState(pos).isSolidRender(level, pos) ? -1
                : level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos) << 8 | level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
        LIGHTS.put(key, light);
        return light;
    }

    /**
     * The light at a corner where eight block spaces meet: the mean of those light enters, as the game's own smooth
     * lighting has it. Sky light and lamp light each 0 to 255 in a byte. A space is lit from its eight corners, so the
     * light runs evenly from one block space into the next: before, each space was one brightness all through, and under
     * an overhang or a tree the small world was a patchwork of dark and light squares a block wide.
     */
    private static int cornerLight(ClientLevel level, BlockPos.MutableBlockPos pos, int x, int y, int z, int ownX, int ownY, int ownZ) {
        long key = BlockPos.asLong(x, y, z);
        int known = CORNER_LIGHTS.get(key);
        if (known != Integer.MIN_VALUE) return known;
        int sky = 0, lamp = 0, count = 0;
        for (int dy = -1; dy <= 0; dy++) for (int dz = -1; dz <= 0; dz++) for (int dx = -1; dx <= 0; dx++) {
            int light = spaceLight(level, pos, x + dx, y + dy, z + dz);
            if (light < 0) continue;
            sky += light >> 8;
            lamp += light & 255;
            count++;
        }
        if (count == 0) {
            int own = spaceLight(level, pos, ownX, ownY, ownZ);
            return own < 0 ? 0 : (own >> 8) * 17 << 8 | (own & 255) * 17;
        }
        int light = sky * 17 / count << 8 | lamp * 17 / count;
        CORNER_LIGHTS.put(key, light);
        return light;
    }

    /** The colour a cube of a space is drawn in, from the light at the cube's middle: darker than open daylight by as much as the place is, warmer by torchlight. */
    private static void colour(Volume volume, float u, float v, float w, float night) {
        float sky = mix(volume.sky, u, v, w), lamp = mix(volume.lamp, u, v, w);
        float most = Math.max(sky, lamp), bright = Math.max(0.05F, most / (4 - 3 * most));
        float warm = Math.clamp((lamp - sky) * 2, 0, 1);
        float red = bright, green = bright * (1 - 0.1F * warm), blue = bright * (1 - 0.28F * warm);
        if (volume.lamps && night > 0 && io.github.pirut.microcosm.Extras.NIGHT_GLOW.on()) {
            // Lamplight: what stands here is brighter and warmer than the dark round it, the more the darker it is.
            red *= 1 + 1.7F * night;
            green *= 1 + 1.15F * night;
            blue *= 1 + 0.45F * night;
        }
        RenderSystem.setShaderColor(red, green, blue, 1);
    }

    /** A value between those at a space's eight corners (x, then y, then z in the corner's number). */
    private static float mix(float[] at, float u, float v, float w) {
        float low = (at[0] * (1 - u) + at[1] * u) * (1 - v) + (at[2] * (1 - u) + at[3] * u) * v;
        float high = (at[4] * (1 - u) + at[5] * u) * (1 - v) + (at[6] * (1 - u) + at[7] * u) * v;
        return low * (1 - w) + high * w;
    }

    /** What a space's cubes depend on, other than single blocks placed and dug, which are put into them as they come. */
    private static int stamp(ClientLevel level, int bx, int by, int bz) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, by, bz);
        int stamp = Block.getId(level.getBlockState(pos)) * 31;
        stamp = (stamp + Block.getId(level.getBlockState(pos.move(0, -1, 0)))) * 31;
        // The blocks beside it, whose sides are the cliffs at its edges.
        for (int[] side : SIDES) stamp = (stamp + Block.getId(level.getBlockState(pos.set(bx + side[0], by, bz + side[1])))) * 31;
        // The blocks cornerwise to it, whose corners stand in its own, and those a step down beside it, whose ground's edge does.
        for (int[] side : CORNERS) stamp = (stamp + Block.getId(level.getBlockState(pos.set(bx + side[0], by, bz + side[1])))) * 31;
        for (int[] side : SIDES) stamp = (stamp + Block.getId(level.getBlockState(pos.set(bx + side[0], by - 1, bz + side[1])))) * 31;
        // A block of water is a sea, whose shores and bed come from every block round it, over it and under it.
        if (!level.getFluidState(pos.set(bx, by, bz)).isEmpty()) {
            for (int[] side : CORNERS) stamp = (stamp + Block.getId(level.getBlockState(pos.set(bx + side[0], by, bz + side[1])))) * 31;
            for (int dy = -4; dy <= 4; dy++) if (dy != 0 && dy != -1) stamp = (stamp + Block.getId(level.getBlockState(pos.set(bx, by + dy, bz)))) * 31;
        }
        long space = BlockPos.asLong(bx, by, bz);
        return stamp + TinyBuilds.wholes(space) * 2 + (TinyBuilds.any(space) ? 1 : 0) + 1;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}, CORNERS = {{1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

    private static void plan(net.minecraft.world.phys.Vec3 at) {
        BlockPos feet = BlockPos.containing(at);
        ClientLevel level = world;
        MicroTerrain made = terrain;
        // The player's own space first, then those round it.
        for (int turn = 0; turn < 3; turn++) for (int dy = -REACH_UP; dy <= REACH_UP; dy++) for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) {
            int bx = feet.getX() + dx, by = feet.getY() + dy, bz = feet.getZ() + dz;
            double far = far(at.x, at.z, bx, bz, dy);
            int wanted = step(far);
            if (turn != (dx == 0 && dy == 0 && dz == 0 ? 0 : wanted == 1 ? 1 : 2)) continue;
            long space = BlockPos.asLong(bx, by, bz);
            if (SAMPLING.contains(space)) continue;
            Volume held = latest(space);
            int step = held != null && held.step != wanted && (held.step == step(far - SLACK) || held.step == step(far + SLACK)) ? held.step : wanted;
            int stamp = stamp(level, bx, by, bz) * 16 + step;
            if (NOTHING.containsKey(space) && NOTHING.get(space) == stamp) continue;
            Volume have = COMING.get(space);
            if (have == null) have = SHOWN.get(space);
            if (have != null && have.stamp == stamp) continue;
            // Whatever was worked out about these blocks before may be of older ones.
            made.cells().changed(bx, by, bz);
            made.cells().changed(bx, by - 1, bz);
            for (int[] side : SIDES) made.cells().changed(bx + side[0], by, bz + side[1]);
            for (int[] side : CORNERS) made.cells().changed(bx + side[0], by, bz + side[1]);
            int scale = MicroSpace.SCALE;
            boolean sea = made.cells().at(bx, by, bz).kind() == Cells.Kind.FLUID;
            if (sea) {
                for (int[] side : CORNERS) made.cells().changed(bx + side[0], by, bz + side[1]);
                for (int up = -4; up <= 4; up++) if (up != 0 && up != -1) made.cells().changed(bx, by + up, bz);
            }
            boolean ground = !sea && ground(made, bx, by, bz), cliffs = !sea && InPlace.cliffs(made, bx, by, bz);
            boolean flora = made.cells().at(bx, by, bz).kind() == Cells.Kind.PLANT;
            if (!InPlace.open(made, bx * scale, by * scale, bz * scale) || !sea && !ground && !cliffs && !flora && !TinyBuilds.any(space)) {
                // Nothing small is here any more.
                Volume gone = SHOWN.remove(space);
                if (gone != null) gone.close();
                gone = COMING.remove(space);
                if (gone != null) gone.close();
                if (NOTHING.size() > 4096) NOTHING.clear();
                NOTHING.put(space, stamp);
                continue;
            }
            SAMPLING.add(space);
            Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            Profile profile = made.cells().at(bx, by - 1, bz).profile();
            // Plain ground of the block itself (planks, leaves, wool) has the colours of the place it is in.
            Holder<Biome> biome = profile == null || "plain".equals(profile.name()) ? null : biomes.getHolder(profile.biome()).orElse(null);
            if (biome == null) biome = level.getBiome(new BlockPos(bx, by, bz));
            Holder<Biome> coloured = biome;
            POOL.execute(() -> {
                Volume volume = new Volume(space, stamp, step);
                try {
                    volume.biome = new PalettedContainer<>(biomes.asHolderIdMap(), coloured, PalettedContainer.Strategy.SECTION_BIOMES);
                    if (sea) {
                        sea(made, volume);
                        volume.sea = true;
                    }
                    if (cliffs) cliffs(made, volume);
                    if (ground) sample(made, volume);
                    if (ground) wonders(made, volume);
                    if (flora) flora(made, volume);
                    // Where sky light stops in every column: a great many blocks to look through, so done here.
                    for (int z = 0; z < volume.n; z++) for (int x = 0; x < volume.n; x++) volume.top(x, z);
                } catch (Throwable failure) {
                    if (!warned) {
                        warned = true;
                        Microcosm.LOGGER.warn("The small blocks of a block space could not be worked out", failure);
                    }
                    volume.closed = true;
                }
                SAMPLED.add(volume);
            });
        }
        // Spaces left behind are let go.
        for (Long2ObjectOpenHashMap<Volume> held : List.of(SHOWN, COMING)) {
            var each = held.long2ObjectEntrySet().iterator();
            while (each.hasNext()) {
                Volume volume = each.next().getValue();
                if (Math.abs(volume.bx - feet.getX()) <= REACH + 1 && Math.abs(volume.by - feet.getY()) <= REACH_UP + 1 && Math.abs(volume.bz - feet.getZ()) <= REACH + 1) continue;
                volume.close();
                each.remove();
            }
        }
    }

    private static boolean ground(MicroTerrain made, int bx, int by, int bz) {
        Cells.Cell below = made.cells().at(bx, by - 1, bz);
        return below.kind() == Cells.Kind.SOLID && below.openTop() && below.profile() != null;
    }

    /**
     * Works out every block of a space's ground, plants and trees, at the space's own coarseness: a block of a coarse
     * cube is the small block at its low corner, with the ground's own top block on top. Off the client thread.
     */
    private static void sample(MicroTerrain made, Volume volume) {
        int scale = MicroSpace.SCALE, step = volume.step, n = volume.n, x0 = volume.bx * scale, y0 = volume.by * scale, z0 = volume.bz * scale;
        int[] sunk = new int[n * n];
        Profile[] surfaces = new Profile[n * n];
        BlockState[] plants = new BlockState[n * n];
        if (!made.surface(volume.bx, volume.by - 1, volume.bz, step, (x, z, deep, surface, plant) -> {
            int i = z / step * n + x / step;
            sunk[i] = deep;
            surfaces[i] = surface;
            plants[i] = plant;
        })) return;
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            // The ground's top small block, and the block of this space's cubes it is in.
            int high = InPlace.RELIEF - 1 - sunk[z * n + x], top = Math.floorDiv(high, step);
            for (int y = 0; y <= top; y++) {
                BlockState state = step > 1 && y == top && surfaces[z * n + x] != null ? surfaces[z * n + x].top()
                        : InPlace.made(made, x0 + x * step, y0 + Math.min(y * step, Math.max(high, 0)), z0 + z * step);
                if (!state.isAir()) volume.set(x, y, z, state);
            }
            BlockState plant = plants[z * n + x];
            if (step == 1 && plant != null && top >= -1 && top + 1 < n && volume.get(x, top + 1, z).isAir()) volume.set(x, top + 1, z, plant);
        }
        made.trees(volume.bx, volume.by - 1, volume.bz, (x, up, z, state) -> {
            int y = up + InPlace.RELIEF;
            if (x < 0 || x >= scale || z < 0 || z >= scale || y < 0 || y >= scale) return;
            // Rock stays rock where a tree would grow into a cliff.
            if (InPlace.cliff(made, x0 + x, y0 + y, z0 + z) != null) return;
            // A coarse block is a trunk if any of it is, else whatever of the tree is in it.
            if (step > 1 && !volume.get(x / step, y / step, z / step).isAir() && !state.is(net.minecraft.tags.BlockTags.LOGS)) return;
            volume.set(x / step, y / step, z / step, state);
        });
    }

    /**
     * Works out the cliffs on the sides of the full blocks beside a space: each small block of the bands along its
     * edges, at the space's own coarseness (a coarse block is the small block at its low corner). Off the client thread.
     */
    private static void cliffs(MicroTerrain made, Volume volume) {
        int scale = MicroSpace.SCALE, step = volume.step, n = volume.n, x0 = volume.bx * scale, y0 = volume.by * scale, z0 = volume.bz * scale;
        int band = (InPlace.CLIFF + step - 1) / step;
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            if (x >= band && x < n - band && z >= band && z < n - band) continue;
            // A coarse block at the far side of a band is sampled at its high corner, so the face is not pulled back a block.
            int sx = x0 + (x >= n - band ? x * step + step - 1 : x * step), sz = z0 + (z >= n - band ? z * step + step - 1 : z * step);
            for (int y = 0; y < n; y++) {
                BlockState rock = InPlace.cliff(made, sx, y0 + y * step, sz);
                if (rock != null) volume.set(x, y, z, rock);
            }
        }
    }

    /**
     * Puts in what a plant of the normal world is here: its blades, stalk and head of small blocks, wherever the ground
     * has left room. A block of a coarse cube is plant if any of it is. Off the client thread.
     */
    private static void flora(MicroTerrain made, Volume volume) {
        io.github.pirut.microcosm.gen.Flora.Grown grown = io.github.pirut.microcosm.gen.Flora.of(made, volume.bx, volume.by, volume.bz);
        if (grown == null) return;
        int step = volume.step;
        for (var entry : grown.blocks.int2ObjectEntrySet()) {
            int at = entry.getIntKey(), x = (at & 127) / step, z = (at >> 7 & 127) / step, y = (at >> 14 & 127) / step;
            if (!volume.get(x, y, z).blocksMotion()) volume.set(x, y, z, entry.getValue());
        }
        volume.grown = true;
    }

    /**
     * Puts in what stands on a block's top besides its ground: a ruin, a village, a tower. Where the ground was cleared
     * for it, trees and all, the cubes are cleared; a block of a coarse cube is built if any of it is. Off the client thread.
     */
    private static void wonders(MicroTerrain made, Volume volume) {
        io.github.pirut.microcosm.gen.Wonders.Built built = io.github.pirut.microcosm.gen.Wonders.of(made, volume.bx, volume.by, volume.bz);
        if (built == null) return;
        volume.lamps = built.kind != io.github.pirut.microcosm.gen.Wonders.Kind.SWORD;
        int step = volume.step, n = volume.n;
        byte[] clear = built.clear;
        if (clear != null) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int from = clear[x * step | z * step << 7] & 255;
            if (from == 0) continue;
            for (int y = (from - 1 + step - 1) / step; y < n; y++) if (!volume.get(x, y, z).isAir()) volume.set(x, y, z, AIR);
        }
        for (var entry : built.soft.int2ObjectEntrySet()) {
            int at = entry.getIntKey(), x = (at & 127) / step, z = (at >> 7 & 127) / step, y = (at >> 14 & 127) / step;
            if (volume.get(x, y, z).isAir()) volume.set(x, y, z, entry.getValue());
        }
        for (var entry : built.hard.int2ObjectEntrySet()) {
            int at = entry.getIntKey();
            volume.set((at & 127) / step, (at >> 14 & 127) / step, (at >> 7 & 127) / step, entry.getValue());
        }
    }

    /**
     * Works out the small sea in a block of water or lava: its bed and beaches, its plants and the fluid itself, at the
     * space's own coarseness. A coarse block is bed if its low corner is, and fluid if any of it is. Off the client thread.
     */
    private static void sea(MicroTerrain made, Volume volume) {
        int scale = MicroSpace.SCALE, step = volume.step, n = volume.n, x0 = volume.bx * scale, y0 = volume.by * scale, z0 = volume.bz * scale;
        io.github.pirut.microcosm.gen.Seas.Shore shore = io.github.pirut.microcosm.gen.Seas.shore(made, volume.bx, volume.by, volume.bz);
        // The top block of coarse water is only as full as brings its top to where the fine water's is: a full one
        // would stand a small block or more over the sea beside it.
        int top = io.github.pirut.microcosm.gen.Seas.TOP, line = shore.surface && step > 1 ? top / step : -1;
        BlockState brim = shore.fluid;
        if (line >= 0 && brim.hasProperty(net.minecraft.world.level.block.LiquidBlock.LEVEL)) {
            double full = (top + 8.0 / 9.0 - line * step) / step;
            brim = brim.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, (int) Math.clamp(Math.round(8 - 9 * full), 0, 7));
        }
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int sx = x0 + x * step, sz = z0 + z * step;
            for (int y = 0; y < n; y++) {
                BlockState state = InPlace.sea(made, sx, y0 + y * step, sz);
                if (step > 1 && !state.blocksMotion() && !state.isAir()) state = y == line ? brim : shore.fluid;
                if (!state.isAir()) volume.set(x, y, z, state);
            }
        }
    }

    /** Takes in the spaces whose blocks have been worked out: puts in what players placed and dug, and sends their cubes to be meshed. */
    private static void takeSampled() {
        for (Volume next; (next = SAMPLED.poll()) != null; ) {
            Volume volume = next;
            if (!SAMPLING.remove(volume.space) || volume.closed) continue;
            int step = volume.step;
            // Coarse cubes show what was built, not what was dug: a dug small block is less than one of theirs.
            TinyBuilds.each(volume.space, (local, state) -> {
                if (step > 1 && state.isAir()) return;
                int lx = (local & 127) / step, lz = (local >> 7 & 127) / step;
                // What is dug away under the sea fills with it.
                if (state.isAir() && terrain != null) {
                    state = InPlace.dug(terrain, volume.bx * MicroSpace.SCALE + (local & 127), volume.by * MicroSpace.SCALE + (local >> 14 & 127), volume.bz * MicroSpace.SCALE + (local >> 7 & 127));
                }
                volume.set(lx, (local >> 14 & 127) / step, lz, state);
                volume.top(lx, lz);
            });
            Volume before = COMING.put(volume.space, volume);
            fresh = true;
            if (before != null) before.close();
            for (int cube = 0; cube < volume.cubes.length; cube++) {
                if (volume.cubes[cube] == null) continue;
                volume.waiting++;
                dirty(volume, cube);
            }
            if (volume.waiting == 0) show(volume);
        }
    }

    private static void show(Volume volume) {
        if (COMING.get(volume.space) != volume) return;
        COMING.remove(volume.space);
        Volume before = SHOWN.put(volume.space, volume);
        if (before != null && before != volume) before.close();
    }

    private static void dirty(Volume volume, int cube) {
        if (volume.queued[cube] || volume.closed) return;
        volume.queued[cube] = true;
        long[] entry = {volume.space, cube, COMING.get(volume.space) == volume ? 1 : 0};
        // The small blocks round the player before anything further off.
        if (volume.step == 1) DIRTY.addFirst(entry);
        else DIRTY.add(entry);
    }

    /** The space's cubes as they will be, or as they are shown. */
    private static @Nullable Volume latest(long space) {
        Volume volume = COMING.get(space);
        return volume != null ? volume : SHOWN.get(space);
    }

    /** Hands dirty cubes to the mesher, each with copies of its 26 neighbours. */
    @SuppressWarnings("unchecked")
    private static void mesh() {
        // Each job copies up to 27 cubes of blocks on this thread: a tick's worth is kept short, or the game stutters as the player walks.
        long began = System.nanoTime();
        for (int jobs = 0; jobs < JOBS_A_TICK && !DIRTY.isEmpty() && (jobs < 2 || System.nanoTime() - began < MESH_NANOS); jobs++) {
            long[] entry = DIRTY.poll();
            Volume volume = entry[2] == 1 ? COMING.get(entry[0]) : SHOWN.get(entry[0]);
            if (volume == null) volume = latest(entry[0]);
            int cube = (int) entry[1];
            if (volume == null || volume.closed) continue;
            volume.queued[cube] = false;
            int N = volume.c;
            int cx = cube % N, cz = cube / N % N, cy = cube / (N * N);
            int gx = volume.bx * N + cx, gy = volume.by * N + cy, gz = volume.bz * N + cz;
            int version = ++volume.version[cube];
            if (volume.cubes[cube] == null) {
                volume.drop(cube);
                continue;
            }
            PalettedContainer<BlockState>[] states = new PalettedContainer[27];
            PalettedContainerRO<Holder<Biome>>[] biomes = new PalettedContainerRO[27];
            int[][] tops = new int[9][];
            for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int nx = gx + dx, ny = gy + dy, nz = gz + dz;
                Volume near = dx == 0 && dy == 0 && dz == 0 ? volume : near(volume, Math.floorDiv(nx, N), Math.floorDiv(ny, N), Math.floorDiv(nz, N));
                int i = (dy + 1) * 9 + (dz + 1) * 3 + (dx + 1);
                // A space of another coarseness does not fit this one's cubes: it is taken for open air.
                if (near != null && near.step != volume.step) near = null;
                biomes[i] = near == null ? volume.biome : near.biome;
                if (near == null) continue;
                int lx = Math.floorMod(nx, N), ly = Math.floorMod(ny, N), lz = Math.floorMod(nz, N);
                PalettedContainer<BlockState> there = near.cubes[(ly * N + lz) * N + lx];
                if (there != null) states[i] = there.copy();
                if (dy == 0) {
                    int[] heights = near.tops[lz * N + lx];
                    tops[(dz + 1) * 3 + (dx + 1)] = heights == null ? null : heights.clone();
                }
            }
            Volume of = volume;
            POOL.execute(() -> {
                List<CubeMeshes.Layer> layers = List.of();
                try {
                    layers = CubeMeshes.build(gx, gy, gz, states, biomes, tops, 8, 8, 8);
                } catch (Throwable failure) {
                    if (!warned) {
                        warned = true;
                        Microcosm.LOGGER.warn("A cube of the small world could not be meshed; leaving it out", failure);
                    }
                }
                MESHED.add(new Meshed(of, cube, version, layers));
            });
        }
    }

    private static @Nullable Volume near(Volume from, int bx, int by, int bz) {
        if (bx == from.bx && by == from.by && bz == from.bz) return from;
        return latest(BlockPos.asLong(bx, by, bz));
    }

    /**
     * A small block was placed, dug or put back: it goes into the cubes held for its space, and the cube it is in,
     * with any cube it touches, is meshed again. Client thread.
     */
    static void changed(long space, int local) {
        if (!running || terrain == null) return;
        int sx = local & 127, sy = local >> 14 & 127, sz = local >> 7 & 127;
        BlockState state = TinyBuilds.at(space, local);
        int scale = MicroSpace.SCALE;
        if (state == null) state = InPlace.made(terrain, BlockPos.getX(space) * scale + sx, BlockPos.getY(space) * scale + sy, BlockPos.getZ(space) * scale + sz);
        else if (state.isAir()) state = InPlace.dug(terrain, BlockPos.getX(space) * scale + sx, BlockPos.getY(space) * scale + sy, BlockPos.getZ(space) * scale + sz);
        for (Long2ObjectOpenHashMap<Volume> held : List.of(SHOWN, COMING)) {
            Volume volume = held.get(space);
            if (volume == null || volume.closed) continue;
            // Coarse cubes show what was built, not what was dug.
            if (volume.step > 1 && state.isAir()) continue;
            try {
                int n = volume.n, N = volume.c, lx = sx / volume.step, ly = sy / volume.step, lz = sz / volume.step;
                int cube = volume.cube(lx, ly, lz);
                boolean fresh = volume.cubes[cube] == null;
                volume.set(lx, ly, lz, state);
                volume.top(lx, lz);
                if (fresh && volume.cubes[cube] != null && held == COMING && !volume.meshed[cube]) volume.waiting++;
                dirty(volume, cube);
                // The cubes it touches show a face of it, or are lit past it.
                for (int[] step : STEPS) {
                    int tx = lx + step[0], ty = ly + step[1], tz = lz + step[2];
                    if ((tx >> 4) == (lx >> 4) && (ty >> 4) == (ly >> 4) && (tz >> 4) == (lz >> 4)) continue;
                    Volume beside = near(volume, volume.bx + Math.floorDiv(tx, n), volume.by + Math.floorDiv(ty, n), volume.bz + Math.floorDiv(tz, n));
                    if (beside == null || beside.step != volume.step) continue;
                    int other = beside.cube(Math.floorMod(tx, n), Math.floorMod(ty, n), Math.floorMod(tz, n));
                    if (beside.cubes[other] != null) dirty(beside, other);
                }
            } catch (RuntimeException failure) {
                Microcosm.LOGGER.debug("A changed small block could not be put into its cube", failure);
            }
        }
    }

    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Takes in finished meshes. Render thread. */
    private static void upload() {
        List<RenderType> types = CubeMeshes.layers();
        // A slice of the frame: two milliseconds where frames are quick, more where each is long anyway.
        long began = System.nanoTime(), most = Math.clamp((began - uploaded) * 3 / 20, UPLOAD_NANOS, 30_000_000L);
        uploaded = began;
        for (int taken = 0; taken < UPLOADS_A_FRAME && (taken < 2 || System.nanoTime() - began < most); taken++) {
            Meshed meshed = MESHED.poll();
            if (meshed == null) break;
            Volume volume = meshed.volume;
            if (volume.closed || meshed.version != volume.version[meshed.cube]) {
                for (CubeMeshes.Layer layer : meshed.layers) layer.close();
                continue;
            }
            volume.drop(meshed.cube);
            VertexBuffer[] layers = null;
            for (CubeMeshes.Layer layer : meshed.layers) {
                int index = types.indexOf(layer.type());
                if (index < 0) {
                    layer.close();
                    continue;
                }
                if (layers == null) layers = new VertexBuffer[types.size()];
                VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();
                buffer.upload(layer.mesh());
                layer.memory().close();
                layers[index] = buffer;
            }
            VertexBuffer.unbind();
            volume.drawn[meshed.cube] = layers;
            if (!volume.meshed[meshed.cube]) {
                volume.meshed[meshed.cube] = true;
                if (--volume.waiting <= 0) show(volume);
            }
        }
    }

    /**
     * The four sides of the view only. A small eye's view begins a few thousandths of a block in front of it, too near
     * for the near and far ends to be told apart in the numbers a view is kept in: tested against those, everything
     * was out of view whenever the eye was in water.
     */
    private static final int SIDES_OF_VIEW = org.joml.FrustumIntersection.PLANE_MASK_NX | org.joml.FrustumIntersection.PLANE_MASK_PX
            | org.joml.FrustumIntersection.PLANE_MASK_NY | org.joml.FrustumIntersection.PLANE_MASK_PY;
    private static final java.util.ArrayList<Volume> IN_VIEW = new java.util.ArrayList<>();
    private static int drawnLast;

    /** How many cube meshes the last frame drew, of those held: for tests of how much is left out of view. */
    public static int drawn() { return drawnLast; }

    /** Draws the cubes. {@code pose} is already turned to the camera's view where the game has not done so. */
    static void render(PoseStack pose, Vec3 eye) {
        if (broken || !active) return;
        try {
            upload();
            if (SHOWN.isEmpty()) return;
            List<RenderType> types = CubeMeshes.layers();
            float small = 1.0F / MicroSpace.SCALE;
            // Only what is in view is drawn: most of the small world round a player is behind them or off to a side.
            org.joml.FrustumIntersection seen = new org.joml.FrustumIntersection(
                    new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(pose.last().pose()));
            IN_VIEW.clear();
            for (Volume volume : SHOWN.values()) {
                float x = (float) (volume.bx - eye.x), y = (float) (volume.by - eye.y), z = (float) (volume.bz - eye.z);
                if (seen.intersectAab(x, y, z, x + 1, y + 1, z + 1, SIDES_OF_VIEW) < 0) IN_VIEW.add(volume);
            }
            drawnLast = 0;
            // How dark the sky is: nothing by day, one in the dead of night.
            float night = world == null ? 0 : Math.clamp((1 - world.getSkyDarken(1.0F)) / 0.8F, 0, 1);
            for (int layer = 0; layer < types.size(); layer++) {
                RenderType type = types.get(layer);
                boolean set = false;
                ShaderInstance shader = null;
                for (Volume volume : IN_VIEW) {
                    int N = volume.c;
                    float size = small * volume.step;
                    double cube = 16.0 * volume.step / MicroSpace.SCALE;
                    for (int i = 0; i < volume.drawn.length; i++) {
                        VertexBuffer[] layers = volume.drawn[i];
                        if (layers == null || layers[layer] == null) continue;
                        if (!set) {
                            type.setupRenderState();
                            set = true;
                            shader = RenderSystem.getShader();
                        }
                        if (shader == null) break;
                        int cx = i % N, cz = i / N % N, cy = i / (N * N);
                        double x = volume.bx + cx * cube - eye.x, y = volume.by + cy * cube - eye.y, z = volume.bz + cz * cube - eye.z;
                        // The near slice of a small eye's view (see Depths) is only the cubes right by the eye.
                        if (Depths.beyond(x, y, z, cube)) continue;
                        if (N > 1 && seen.intersectAab((float) x, (float) y, (float) z, (float) (x + cube), (float) (y + cube), (float) (z + cube), SIDES_OF_VIEW) >= 0) continue;
                        colour(volume, (cx + 0.5F) / N, (cy + 0.5F) / N, (cz + 0.5F) / N, night);
                        pose.pushPose();
                        pose.translate(x, y, z);
                        pose.scale(size, size, size);
                        Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
                        pose.popPose();
                        layers[layer].bind();
                        layers[layer].drawWithShader(view, RenderSystem.getProjectionMatrix(), shader);
                        drawnLast++;
                    }
                }
                if (set) {
                    VertexBuffer.unbind();
                    type.clearRenderState();
                }
            }
            RenderSystem.setShaderColor(1, 1, 1, 1);
        } catch (RuntimeException failure) {
            broken = true;
            active = false;
            RenderSystem.setShaderColor(1, 1, 1, 1);
            Microcosm.LOGGER.warn("The small world's cubes cannot be drawn here; drawing it the plain way", failure);
        }
    }
}
