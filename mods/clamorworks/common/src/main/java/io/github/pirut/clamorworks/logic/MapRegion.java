package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.world.Lands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** What 32 x 32 chunks look like from above, as far as players have been there. */
final class MapRegion extends SavedData {
    static final int SIZE = 32;

    static final class Tile {
        /** 256 colours as the game's maps have them, row by row from the north west. */
        final byte[] colors;
        /** One bit for every column with a belt in it, four rows to a number. */
        final long[] belts;
        /** Columns with a turret: z << 4 | x. */
        final byte[] turrets;
        /** What is dug here: 0 nothing, else 1 + the place of its ore in {@link WorksMap#ORES}. */
        final byte ore;
        /** When it was looked at, in seconds of the level's game time; goes up with each look. */
        final int seen;
        /** Land under a roof: the height from which it was looked down to the floor. */
        final int from;
        /** Not all of it was loaded, as can be where land is kept in cubes: it is looked at again sooner. Not saved. */
        boolean half;

        Tile(byte[] colors, long[] belts, byte[] turrets, byte ore, int seen, int from) {
            this.colors = colors;
            this.belts = belts;
            this.turrets = turrets;
            this.ore = ore;
            this.seen = seen;
            this.from = from;
        }

        /** Somebody builds here, so it is looked at more often. */
        boolean works() {
            return turrets.length > 0 || (belts[0] | belts[1] | belts[2] | belts[3]) != 0;
        }
    }

    final Tile[] tiles = new Tile[SIZE * SIZE];

    /** @param land one of {@link Lands}: where several lie over one another in a level, each has a map of its own */
    private static String name(int land, int rx, int rz) {
        return (land == Lands.BELOW ? "clamorworks_map_below_" : land == Lands.ABOVE ? "clamorworks_map_above_" : "clamorworks_map_") + rx + "_" + rz;
    }

    static MapRegion of(ServerLevel level, int land, int rx, int rz) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(MapRegion::new, MapRegion::load, DataFixTypes.LEVEL), name(land, rx, rz));
    }

    /** Without making one: null where nobody has been. */
    static MapRegion find(ServerLevel level, int land, int rx, int rz) {
        return level.getDataStorage().get(new SavedData.Factory<>(MapRegion::new, MapRegion::load, DataFixTypes.LEVEL), name(land, rx, rz));
    }

    /** The land as it is seen from the open sky, or the only land there is. */
    static MapRegion find(ServerLevel level, int rx, int rz) {
        return find(level, Lands.OPEN, rx, rz);
    }

    Tile tile(int cx, int cz) {
        return tiles[(cz & SIZE - 1) * SIZE + (cx & SIZE - 1)];
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int i = 0; i < tiles.length; i++) {
            Tile t = tiles[i];
            if (t == null) continue;
            CompoundTag c = new CompoundTag();
            c.putShort("at", (short) i);
            c.putByteArray("colors", t.colors);
            if (t.works()) c.putLongArray("belts", t.belts);
            if (t.turrets.length > 0) c.putByteArray("turrets", t.turrets);
            if (t.ore != 0) c.putByte("ore", t.ore);
            c.putInt("seen", t.seen);
            if (t.from != 0) c.putInt("from", t.from);
            list.add(c);
        }
        tag.put("tiles", list);
        return tag;
    }

    private static MapRegion load(CompoundTag tag, HolderLookup.Provider registries) {
        MapRegion r = new MapRegion();
        ListTag list = tag.getList("tiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int at = c.getShort("at");
            byte[] colors = c.getByteArray("colors");
            long[] belts = c.getLongArray("belts");
            if (at < 0 || at >= r.tiles.length || colors.length != 256) continue;
            r.tiles[at] = new Tile(colors, belts.length == 4 ? belts : new long[4], c.getByteArray("turrets"), c.getByte("ore"), c.getInt("seen"), c.getInt("from"));
        }
        return r;
    }
}
