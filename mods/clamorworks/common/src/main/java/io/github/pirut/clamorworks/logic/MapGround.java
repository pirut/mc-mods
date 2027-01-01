package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.lib.Stores;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * The lands the Works Map has a sheet for: one for each world somebody has been to; and where several lands lie over one another in one world
 * (see {@link Lands}), one for each of those. Land under a roof, like the Nether, is drawn by the floor of its caves.
 */
public final class MapGround {
    private static final String BELOW = "#below", ABOVE = "#above";
    /** Blocks over a player's head from which cave land is looked down on, and how far down one looks at most. */
    private static final int OVERHEAD = 12, DEEP = 400;
    /** For {@link Look#top}: not loaded. */
    static final int NONE = Integer.MIN_VALUE;

    /**
     * One sheet of the map.
     *
     * @param under land under a roof
     * @param land  which of its world's lands, if it has several: one of {@link Lands}
     */
    record Sheet(ServerLevel level, boolean under, int land) {
        String id() {
            return level.dimension().location() + (land == Lands.BELOW ? BELOW : land == Lands.ABOVE ? ABOVE : "");
        }

        @Nullable
        MapRegion.Tile tile(int cx, int cz) {
            MapRegion r = MapRegion.find(level, land, cx >> 5, cz >> 5);
            return r == null ? null : r.tile(cx, cz);
        }

        /** Whether something in its world is on this sheet and not on that of a land above or below. */
        boolean has(BlockPos pos) {
            return !Lands.cubic(level) || Lands.at(level, pos) == land;
        }
    }

    static Sheet sheet(ServerLevel level, int land) {
        return Lands.cubic(level) ? new Sheet(level, land == Lands.BELOW, land) : new Sheet(level, level.dimensionType().hasCeiling(), Lands.OPEN);
    }

    /** Where a player is. */
    static Sheet of(ServerPlayer p) {
        return sheet(p.serverLevel(), Lands.at(p.serverLevel(), p.getY()));
    }

    /** Null if there is no such world. {@code id} comes from a client. */
    @Nullable
    static Sheet byId(MinecraftServer server, String id) {
        int cut = id.indexOf('#');
        ResourceLocation key = ResourceLocation.tryParse(cut < 0 ? id : id.substring(0, cut));
        ServerLevel level = key == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, key));
        return level == null ? null : sheet(level, id.endsWith(BELOW) ? Lands.BELOW : id.endsWith(ABOVE) ? Lands.ABOVE : Lands.OPEN);
    }

    /** The height from which a player's surroundings are looked at, if they are under a roof. */
    private static int from(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        int y = p.blockPosition().getY();
        if (Lands.cubic(level)) return y + OVERHEAD;
        int floor = level.getMinBuildHeight(), high = level.dimensionType().logicalHeight();
        // Who stands on the roof still wants to see what is under it
        return y >= floor + high ? middle(level) : Mth.clamp(y + OVERHEAD, floor + 4, floor + high - 8);
    }

    static int middle(ServerLevel level) {
        return level.getMinBuildHeight() + level.dimensionType().logicalHeight() * 3 / 4;
    }

    /** Looks at one chunk's land from above, whatever it is that keeps it. */
    static final class Look {
        private final ServerLevel level;
        private final LevelChunk chunk;
        private final boolean cubic, under;
        private final int land;
        /** Land under a roof: the height one looks down from; else 0. */
        final int from;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Look(Sheet s, LevelChunk chunk, int from) {
            level = s.level;
            this.chunk = chunk;
            cubic = Lands.cubic(level);
            under = s.under;
            land = s.land;
            this.from = from;
        }

        static Look of(ServerPlayer p, Sheet s, LevelChunk chunk) {
            return new Look(s, chunk, s.under ? from(p) : 0);
        }

        /** Null if it isn't loaded, which can only be so for a part of a column where land is kept in cubes. */
        @Nullable
        BlockState at(int x, int y, int z) {
            return cubic ? Chunks.state(level, pos.set(x, y, z)) : chunk.getBlockState(pos.set(x, y, z));
        }

        /** The highest block of a column that has a colour; under a roof, the floor of the first cave below {@link #from}. Or {@link #NONE}. */
        int top(int x, int z) {
            int y = under ? Math.min(from, Lands.top(level) - 1)
                    : cubic ? Lands.surface(level, Heightmap.Types.WORLD_SURFACE, x, z, Lands.height(level, land)) - 1 : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            int low = Math.max(Lands.bottom(level), y - DEEP), high = y;
            if (under) {
                while (y > low) {
                    BlockState s = at(x, y, z);
                    if (s == null) return NONE;
                    if (s.isAir()) break;
                    y--;
                }
                // Solid all the way down: what is there at the height one looked from
                if (y <= low) return high;
            }
            while (y > low) {
                BlockState s = at(x, y, z);
                if (s == null) return NONE;
                if (s.getMapColor(level, pos) != MapColor.NONE) break;
                y--;
            }
            return y;
        }
    }

    /**
     * For land under a roof that is kept in chunks: the height of the floor that the map shows at a place. Something built there stands one
     * block higher.
     *
     * @param chunk the loaded chunk that column is in
     */
    public static int floor(ServerLevel level, LevelChunk chunk, int x, int z) {
        Sheet s = new Sheet(level, true, Lands.OPEN);
        MapRegion.Tile t = s.tile(x >> 4, z >> 4);
        return new Look(s, chunk, t != null && t.from != 0 ? t.from : middle(level)).top(x, z);
    }

    // ------------------------------------------------------------------ which there are

    /** The sheets that have anything on them, kept with the world. */
    private static final class Known extends SavedData {
        final Set<String> ids = new LinkedHashSet<>();

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (String s : ids) list.add(StringTag.valueOf(s));
            tag.put("sheets", list);
            return tag;
        }

        static Known load(CompoundTag tag, HolderLookup.Provider registries) {
            Known k = new Known();
            ListTag list = tag.getList("sheets", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) k.ids.add(list.getString(i));
            return k;
        }
    }

    private static Known known(MinecraftServer server) {
        return Stores.get(server, "clamorworks_map_sheets", Known::new, Known::load);
    }

    static void seen(Sheet s) {
        Known k = known(s.level.getServer());
        if (k.ids.add(s.id())) k.setDirty();
    }

    /** Those that exist, for the buttons: {id, name, scale}. */
    static ListTag list(MinecraftServer server) {
        ListTag out = new ListTag();
        for (Sheet s : all(server)) {
            CompoundTag t = new CompoundTag();
            t.putString("id", s.id());
            t.putString("name", Component.Serializer.toJson(name(s), server.registryAccess()));
            t.putDouble("scale", s.level.dimensionType().coordinateScale());
            out.add(t);
        }
        return out;
    }

    private static List<Sheet> all(MinecraftServer server) {
        List<Sheet> out = new ArrayList<>();
        for (String id : known(server).ids) {
            Sheet s = byId(server, id);
            if (s != null) out.add(s);
        }
        return out;
    }

    private static Component name(Sheet s) {
        ResourceKey<Level> d = s.level.dimension();
        if (s.land == Lands.BELOW || d == Level.NETHER) return Txt.of("world.nether", "Nether");
        if (s.land == Lands.ABOVE || d == Level.END) return Txt.of("world.end", "End");
        if (d == Level.OVERWORLD) return Txt.of("world.overworld", "Overworld");
        String n = d.location().getPath().replace('_', ' ').replace('/', ' ');
        return Component.literal(n.isEmpty() ? d.location().toString() : Character.toUpperCase(n.charAt(0)) + n.substring(1));
    }

    private MapGround() {}
}
