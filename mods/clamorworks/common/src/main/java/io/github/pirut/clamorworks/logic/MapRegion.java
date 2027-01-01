package io.github.pirut.clamorworks.logic;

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

        Tile(byte[] colors, long[] belts, byte[] turrets, byte ore, int seen) {
            this.colors = colors;
            this.belts = belts;
            this.turrets = turrets;
            this.ore = ore;
            this.seen = seen;
        }

        /** Somebody builds here, so it is looked at more often. */
        boolean works() {
            return turrets.length > 0 || (belts[0] | belts[1] | belts[2] | belts[3]) != 0;
        }
    }

    final Tile[] tiles = new Tile[SIZE * SIZE];

    static MapRegion of(ServerLevel level, int rx, int rz) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(MapRegion::new, MapRegion::load, DataFixTypes.LEVEL), "clamorworks_map_" + rx + "_" + rz);
    }

    /** Without making one: null where nobody has been. */
    static MapRegion find(ServerLevel level, int rx, int rz) {
        return level.getDataStorage().get(new SavedData.Factory<>(MapRegion::new, MapRegion::load, DataFixTypes.LEVEL), "clamorworks_map_" + rx + "_" + rz);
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
            r.tiles[at] = new Tile(colors, belts.length == 4 ? belts : new long[4], c.getByteArray("turrets"), c.getByte("ore"), c.getInt("seen"));
        }
        return r;
    }
}
