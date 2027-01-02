package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Where the nests of nether land lie. {@link NestFields} plans them from the seed; here each is given the cave floor in its middle, as the world's
 * noise has it, and is left out where there is none or where the land isn't theirs: they live in the wastes, in the soul valleys and on basalt,
 * never in the fungus woods. So every chunk, and a works that hears nobody, come to the same answer before the land is there. Safe on any thread.
 */
final class Under {
    /** Biomes that have nests of Cinder Skarn. */
    static final TagKey<Biome> HOME = TagKey.create(Registries.BIOME, Clamorworks.id("cinder_nests"));
    /** How high a cave has to be where a nest has its middle, and where a geode stands, in blocks; and the highest floor that is taken: over it there is only the roof. */
    private static final int ROOM = 7, LOW_ROOM = 5, HIGHEST = 104;
    /** The middle may be moved by so much to find a floor: the field still stays inside its square. */
    private static final int ASIDE = 12;
    /** So far from the middle it is looked whether the floor goes on, and how much higher or lower it may be there. */
    private static final int ARM = 6, SLOPE = 4;
    /** How far up and down from the middle geodes look for a floor. */
    private static final int STOREYS = 16;

    /** The place of a geode: its bottom middle block. Where the land turns out otherwise than its noise says, the floor is made there. */
    record Den(int x, int y, int z) {}

    private static final Map<ServerLevel, Map<Long, List<Den>>> DENS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Map<Long, Optional<NestFields.Plan>>> KNOWN = Collections.synchronizedMap(new WeakHashMap<>());

    /** The field whose land a place lies on, or null. */
    @Nullable
    static NestFields.Plan round(ServerLevel level, int x, int z) {
        ServerLevel nether = Home.nether(level);
        if (nether == null) return null;
        long square = NestFields.square(x, z);
        NestFields.Plan p = at(nether, ChunkPos.getX(square), ChunkPos.getZ(square));
        return p != null && Math.hypot(p.x() - x, p.z() - z) <= NestFields.WIDE + 12 ? as(level, nether, p) : null;
    }

    /**
     * Every field whose middle lies within {@code blocks} of a place.
     *
     * @param wait false: those that haven't been worked out yet are left out, and will be there the next time. For the server's own thread, as each
     *             takes some milliseconds
     */
    static List<NestFields.Plan> around(ServerLevel level, int x, int z, int blocks, boolean wait) {
        ServerLevel nether = Home.nether(level);
        if (nether == null) return List.of();
        List<NestFields.Plan> out = new ArrayList<>();
        Map<Long, Optional<NestFields.Plan>> known = KNOWN.get(nether);
        long from = NestFields.square(x - blocks, z - blocks), to = NestFields.square(x + blocks, z + blocks);
        for (int sx = ChunkPos.getX(from); sx <= ChunkPos.getX(to); sx++) {
            for (int sz = ChunkPos.getZ(from); sz <= ChunkPos.getZ(to); sz++) {
                if (!wait && (known == null || !known.containsKey(ChunkPos.asLong(sx, sz)))) {
                    int ax = sx, az = sz;
                    Util.backgroundExecutor().execute(() -> at(nether, ax, az));
                    continue;
                }
                NestFields.Plan p = at(nether, sx, sz);
                if (p != null && Math.hypot(p.x() - x, p.z() - z) <= blocks) out.add(as(level, nether, p));
            }
        }
        return out;
    }

    /** Where the geodes of a field stand, as it lies in the same level. Any thread; the first time it takes some milliseconds. */
    static List<Den> dens(ServerLevel level, NestFields.Plan plan) {
        ServerLevel nether = Home.nether(level);
        if (nether == null) return List.of();
        long square = NestFields.square(plan.x(), plan.z());
        NestFields.Plan p = at(nether, ChunkPos.getX(square), ChunkPos.getZ(square));
        if (p == null) return List.of();
        List<Den> dens = DENS.computeIfAbsent(nether, l -> new ConcurrentHashMap<>()).computeIfAbsent(square, k -> spread(new Rock(nether), p, nether.getSeed() ^ k));
        int up = plan.y() - p.y();
        return up == 0 ? dens : dens.stream().map(d -> new Den(d.x, d.y + up, d.z)).toList();
    }

    /** A field as it lies in the level that was asked about: one with several lands has its Nether at other heights than the game's own. */
    private static NestFields.Plan as(ServerLevel level, ServerLevel nether, NestFields.Plan p) {
        return level == nether ? p : p.at(0, p.y() - nether.getMinBuildHeight() + Lands.lowest(level, Lands.BELOW), 0);
    }

    /** The place in nether land under the start of the world, where its first portals lead: nests keep away from it. */
    static BlockPos calm(ServerLevel nether) {
        BlockPos start = Home.start(nether.getServer().overworld());
        double scale = Home.scale(nether);
        return BlockPos.containing(start.getX() / scale, 64, start.getZ() / scale);
    }

    @Nullable
    private static NestFields.Plan at(ServerLevel nether, int squareX, int squareZ) {
        return KNOWN.computeIfAbsent(nether, l -> new ConcurrentHashMap<>()).computeIfAbsent(ChunkPos.asLong(squareX, squareZ),
                k -> Optional.ofNullable(settle(nether, NestFields.at(nether.getSeed(), squareX, squareZ, calm(nether), true)))).orElse(null);
    }

    /** The place near the plan's middle where the cave floor goes on to most sides. */
    @Nullable
    private static NestFields.Plan settle(ServerLevel nether, @Nullable NestFields.Plan p) {
        if (p == null) return null;
        Rock rock = new Rock(nether);
        NestFields.Plan best = null;
        int most = -1;
        for (int i = 0; i < 9 && most < 3; i++) {
            // The middle first, then round it
            int dx = i == 0 ? 0 : ((i - 1) % 3 - 1) * ASIDE, dz = i == 0 ? 0 : ((i - 1) / 3 - 1) * ASIDE, x = p.x() + dx, z = p.z() + dz;
            if (i == 5) continue;
            int y = rock.floor(x, z, rock.bottom + p.y(), HIGHEST, ROOM);
            if (y == NONE || !rock.home(x, y, z)) continue;
            int arms = 0;
            for (int a = 0; a < 4; a++) if (rock.floor(x + (a < 2 ? 0 : a == 2 ? ARM : -ARM), z + (a > 1 ? 0 : a == 0 ? ARM : -ARM), y, SLOPE, LOW_ROOM) != NONE) arms++;
            if (arms <= most) continue;
            most = arms;
            best = p.at(dx, y, dz);
        }
        return best;
    }

    /** Places with a floor for the geodes of a field: as they were planned where that will do, others in their stead; the last of them right round the lode, on ground that is made for them. */
    private static List<Den> spread(Rock rock, NestFields.Plan p, long seed) {
        List<Den> out = new ArrayList<>();
        SplittableRandom r = new SplittableRandom(seed);
        int want = p.size(), hole = p.lodeRadius() + 3;
        double wide = 0;
        for (int i = 0; i < want; i++) wide = Math.max(wide, Math.hypot(p.geodes()[i * 2] - p.x(), p.geodes()[i * 2 + 1] - p.z()));
        for (int i = 0; i < want * 4 && out.size() < want; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = hole + Math.sqrt(r.nextDouble()) * Math.max(0, wide - hole);
            int x = i < want ? p.geodes()[i * 2] : p.x() + (int) Math.round(Math.cos(a) * d), z = i < want ? p.geodes()[i * 2 + 1] : p.z() + (int) Math.round(Math.sin(a) * d);
            if (!apart(out, x, z)) continue;
            int y = rock.floor(x, z, p.y(), STOREYS, LOW_ROOM);
            if (y != NONE) out.add(new Den(x, y, z));
        }
        for (int i = 0, from = r.nextInt(360); i < 24 && out.size() < Math.max(5, want / 2); i++) {
            double a = Math.toRadians(from + i * 15);
            int x = p.x() + (int) Math.round(Math.cos(a) * (hole + 1)), z = p.z() + (int) Math.round(Math.sin(a) * (hole + 1));
            if (apart(out, x, z)) out.add(new Den(x, p.y(), z));
        }
        return List.copyOf(out);
    }

    private static boolean apart(List<Den> dens, int x, int z) {
        for (Den d : dens) if (Math.max(Math.abs(d.x - x), Math.abs(d.z - z)) < NestFields.APART) return false;
        return true;
    }

    private static final int NONE = Integer.MIN_VALUE;

    /** The land of a Nether as its noise has it, before caves, lava pools and columns of basalt are made in it. */
    private static final class Rock {
        private final ChunkGenerator generator;
        private final RandomState random;
        private final LevelHeightAccessor bounds;
        final int bottom;

        Rock(ServerLevel nether) {
            generator = nether.getChunkSource().getGenerator();
            random = nether.getChunkSource().randomState();
            bottom = nether.getMinBuildHeight();
            bounds = LevelHeightAccessor.create(bottom, nether.getHeight());
        }

        boolean home(int x, int y, int z) {
            return generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), random.sampler()).is(HOME);
        }

        /** The floor of a column that is nearest to a height and has {@code room} over it: its lowest free block, or {@link #NONE}. Never one that lava washes over. */
        int floor(int x, int z, int near, int reach, int room) {
            NoiseColumn land = generator.getBaseColumn(x, z, bounds, random);
            int lowest = Math.max(bottom + 6, generator.getSeaLevel() + 1);
            for (int i = 0; i <= 2 * reach; i++) {
                int y = near + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2);
                if (y < lowest || y > bottom + HIGHEST) continue;
                BlockState under = land.getBlock(y - 1);
                if (under.isAir() || !under.getFluidState().isEmpty()) continue;
                boolean free = true;
                for (int up = 0; up < room && free; up++) free = land.getBlock(y + up).isAir();
                if (free) return y;
            }
            return NONE;
        }
    }

    private Under() {}
}
