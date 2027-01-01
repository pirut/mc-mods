package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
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
    /** How high a cave has to be where a nest has its middle, in blocks, and the highest floor that is taken: over it there is only the roof. */
    private static final int ROOM = 7, HIGHEST = 104;
    /** The middle may be moved by so much to find a floor: the field still stays inside its square. */
    private static final int ASIDE = 12;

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

    /** Every field whose middle lies within {@code blocks} of a place. */
    static List<NestFields.Plan> around(ServerLevel level, int x, int z, int blocks) {
        ServerLevel nether = Home.nether(level);
        if (nether == null) return List.of();
        List<NestFields.Plan> out = new ArrayList<>();
        long from = NestFields.square(x - blocks, z - blocks), to = NestFields.square(x + blocks, z + blocks);
        for (int sx = ChunkPos.getX(from); sx <= ChunkPos.getX(to); sx++) {
            for (int sz = ChunkPos.getZ(from); sz <= ChunkPos.getZ(to); sz++) {
                NestFields.Plan p = at(nether, sx, sz);
                if (p != null && Math.hypot(p.x() - x, p.z() - z) <= blocks) out.add(as(level, nether, p));
            }
        }
        return out;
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

    @Nullable
    private static NestFields.Plan settle(ServerLevel nether, @Nullable NestFields.Plan p) {
        if (p == null) return null;
        ChunkGenerator generator = nether.getChunkSource().getGenerator();
        RandomState random = nether.getChunkSource().randomState();
        LevelHeightAccessor bounds = LevelHeightAccessor.create(nether.getMinBuildHeight(), nether.getHeight());
        for (int i = 0; i < 9; i++) {
            // The middle first, then round it
            int dx = i == 0 ? 0 : ((i - 1) % 3 - 1) * ASIDE, dz = i == 0 ? 0 : ((i - 1) / 3 - 1) * ASIDE, x = p.x() + dx, z = p.z() + dz;
            int y = floor(generator.getBaseColumn(x, z, bounds, random), nether.getMinBuildHeight(), nether.getMinBuildHeight() + p.y());
            if (y == Integer.MIN_VALUE) continue;
            if (!generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), random.sampler()).is(HOME)) return null;
            return p.at(dx, y, dz);
        }
        return null;
    }

    /** The floor nearest to a height that has a cave over it: its lowest free block. */
    private static int floor(NoiseColumn land, int bottom, int near) {
        for (int i = 0; i < 2 * HIGHEST; i++) {
            int y = near + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2);
            if (y < bottom + 6 || y > bottom + HIGHEST) continue;
            BlockState under = land.getBlock(y - 1);
            if (under.isAir() || !under.getFluidState().isEmpty()) continue;
            boolean room = true;
            for (int up = 0; up < ROOM && room; up++) room = land.getBlock(y + up).isAir();
            if (room) return y;
        }
        return Integer.MIN_VALUE;
    }

    private Under() {}
}
