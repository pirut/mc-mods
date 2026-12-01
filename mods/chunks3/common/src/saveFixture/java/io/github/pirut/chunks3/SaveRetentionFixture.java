package io.github.pirut.chunks3;

import io.github.pirut.chunks3.compat.CubeSections;
import io.github.pirut.chunks3.compat.SpatialCompat;
import io.github.pirut.chunks3.compat.WorldEditCompat;
import io.github.pirut.chunks3.gen.CubeGenerator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Dedicated-server fixture. Requires a disposable dimension with its initial cube world closed. */
public final class SaveRetentionFixture {
    private static final int Y = 100;
    private static final Block[] BLOCKS = {Blocks.CHEST, Blocks.FURNACE, Blocks.OAK_SIGN, Blocks.WHITE_BANNER, Blocks.BEEHIVE};

    public static void run(ServerLevel level, CubeGenerator generator, Path directory, boolean guard) throws Exception {
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        CubeCodec codec = new CubeCodec(biomes);
        List<CompoundTag> originals = new ArrayList<>();
        CubeStorage seed = new CubeStorage(directory);
        for (int x = 0; x < (guard ? 4 : 1); x++) {
            LevelChunkSection section = new LevelChunkSection(biomes);
            List<CompoundTag> entities = new ArrayList<>();
            for (int i = 0; i < BLOCKS.length; i++) {
                BlockPos pos = new BlockPos(16*x+i, 16*Y, 0);
                var state = BLOCKS[i].defaultBlockState();
                section.setBlockState(i, 0, 0, state);
                var entity = ((EntityBlock) BLOCKS[i]).newBlockEntity(pos, state);
                entity.setLevel(level);
                entities.add(entity.saveWithFullMetadata(level.registryAccess()));
            }
            entities.getFirst().putString("LootTable", "minecraft:chests/simple_dungeon");
            entities.getFirst().putLong("LootTableSeed", 1234567L);
            var tag = codec.writeGenerated(x, Y, 0, section, entities);
            tag.remove(CubeCodec.UNTOUCHED);
            if (x == 1) tag.getCompound("blocks").getList("palette", Tag.TAG_COMPOUND).getCompound(1).putString("Name", "missing:block");
            if (x == 2) tag.getList("block_entities", Tag.TAG_COMPOUND).getCompound(1).putString("id", "missing:machine");
            if (x == 3) {
                CompoundTag item = new CompoundTag();
                item.putByte("Slot", (byte) 1);
                item.putInt("count", 4);
                item.putString("id", "missing:ingot");
                ListTag items = new ListTag();
                items.add(item);
                tag.getList("block_entities", Tag.TAG_COMPOUND).getCompound(1).put("Items", items);
            }
            originals.add(tag.copy());
            seed.put(CubeKey.pack(x, Y, 0), tag);
        }
        seed.close();
        for (int boot = 0; boot < 3; boot++) {
            var world = new ServerCubeWorld(level, generator);
            ((CubicLevel) level).chunks3$setCubes(world);
            try {
                for (int x = 0; x < originals.size(); x++) {
                    Cube cube = world.loadNow(x, Y, 0);
                    require(cube != null && cube.readOnly() == (x != 0), "adoption " + x);
                    BlockPos pos = new BlockPos(x*16, Y*16, 0);
                    if (x == 0) {
                        require(cube.blockEntities().size() == BLOCKS.length, "vanilla block entities");
                        require(world.getBlockEntity(pos, false) == cube.blockEntities().get(pos), "live chest");
                    } else {
                        require(!level.destroyBlock(pos, true), "destroyBlock allowed drops");
                        level.getBlockState(pos).onExplosionHit(level, pos, null, (stack, at) -> {
                            throw new AssertionError("explosion dropped loot");
                        });
                        require(!PistonBaseBlock.isPushable(level.getBlockState(pos), level, pos, Direction.EAST, true, Direction.EAST), "piston");
                        require(WorldEditCompat.biomeSection(world, pos) == null, "WorldEdit exposed protected section");
                        require(!world.writableTransfer(pos, pos), "AE2 accepted protected transfer");
                        boolean refused = false;
                        try { SpatialCompat.section(level.getChunk(x, 0), CubeSections.index(Y)); }
                        catch (IllegalStateException expected) { refused = true; }
                        require(refused, "AE2 exposed protected section");
                        require(world.setBlockState(pos, Blocks.GOLD_BLOCK.defaultBlockState(), false) == null, "setBlock");
                        world.rewritten(cube);
                    }
                }
                world.save();
            } finally {
                world.close();
                ((CubicLevel) level).chunks3$setCubes(null);
            }
            CubeStorage reopened = new CubeStorage(directory);
            try {
                for (int x = 0; x < originals.size(); x++)
                    require(originals.get(x).equals(reopened.read(CubeKey.pack(x, Y, 0))), "changed raw cube " + x + " on boot " + boot);
            } finally { reopened.close(); }
        }
        // After the three unchanged round trips, prove a gameplay edit to the vanilla cube survives a save.
        BlockPos edit = new BlockPos(10, 16 * Y, 0);
        var writable = new ServerCubeWorld(level, generator);
        ((CubicLevel) level).chunks3$setCubes(writable);
        try {
            require(writable.loadNow(0, Y, 0) != null, "reopen vanilla cube for edit");
            require(writable.setBlockState(edit, Blocks.GOLD_BLOCK.defaultBlockState(), false) != null, "vanilla edit declined");
            writable.save();
        } finally {
            writable.close();
            ((CubicLevel) level).chunks3$setCubes(null);
        }
        CubeStorage verify = new CubeStorage(directory);
        try {
            long key = CubeKey.pack(0, Y, 0);
            var saved = codec.read(key, verify.read(key));
            require(saved.section().getBlockState(10, 0, 0).is(Blocks.GOLD_BLOCK), "vanilla edit lost");
            require(saved.blockEntities().size() == BLOCKS.length, "vanilla block entities lost on edit");
            require(saved.blockEntities().stream().anyMatch(tag -> tag.getLong("LootTableSeed") == 1234567L), "chest loot seed lost");
        } finally { verify.close(); }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
