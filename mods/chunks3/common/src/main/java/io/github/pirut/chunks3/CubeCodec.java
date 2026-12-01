package io.github.pirut.chunks3;

import com.mojang.serialization.Codec;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/** Disk (NBT) and network (section bytes) forms of a cube. */
public final class CubeCodec {
    public static final int VERSION = 1;
    /** Saved as generated, never changed by play; far terrain skips these, as they match the generator. */
    public static final String UNTOUCHED = "untouched";
    /** A fresh surface cube still owed its first animals. */
    public static final String UNPOPULATED = "unpopulated";
    /** Entities a fresh cube starts with (chest minecarts), not yet placed in the level. */
    public static final String ENTITIES = "entities";
    /** What a fresh cube still owes the world ({@link io.github.pirut.chunks3.gen.CubeExtras}), until it is applied. */
    public static final String EXTRAS = "extras";
    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(
            Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    private final Codec<PalettedContainerRO<Holder<Biome>>> biomes;
    private final Registry<Biome> biomeRegistry;
    private final UnaryOperator<CompoundTag> savedBlockStates;

    public CubeCodec(Registry<Biome> biomeRegistry) {
        this(biomeRegistry, UnaryOperator.identity());
    }

    CubeCodec(Registry<Biome> biomeRegistry, UnaryOperator<CompoundTag> savedBlockStates) {
        this.savedBlockStates = savedBlockStates;
        this.biomeRegistry = biomeRegistry;
        this.biomes = PalettedContainer.codecRO(biomeRegistry.asHolderIdMap(), biomeRegistry.holderByNameCodec(),
                PalettedContainer.Strategy.SECTION_BIOMES, biomeRegistry.getHolderOrThrow(Biomes.PLAINS));
    }

    /**
     * One scheduled block or fluid tick captured while generating a structure, at an absolute block position: what a
     * generator hands the engine as {@link io.github.pirut.chunks3.gen.CubeExtras} ticks.
     */
    public record PendingTick<T>(net.minecraft.core.BlockPos pos, T type, int delay, net.minecraft.world.ticks.TickPriority priority) {
        public PendingTick {
            pos = pos.immutable();
            delay = Math.max(0, delay);
            priority = priority == null ? net.minecraft.world.ticks.TickPriority.NORMAL : priority;
        }

        public int x() { return pos.getX(); }
        public int y() { return pos.getY(); }
        public int z() { return pos.getZ(); }

        /** As the saved tick vanilla's tick lists take. */
        public net.minecraft.world.ticks.SavedTick<T> saved() { return new net.minecraft.world.ticks.SavedTick<>(type, pos, delay, priority); }
    }

    public record Decoded(LevelChunkSection section, List<CompoundTag> blockEntities, boolean migrated, boolean partial) {
        public Decoded(LevelChunkSection section, List<CompoundTag> blockEntities, boolean migrated) {
            this(section, blockEntities, migrated, false);
        }
        public Decoded(LevelChunkSection section, List<CompoundTag> blockEntities) {
            this(section, blockEntities, false);
        }
    }

    /** Main thread: block entities are saved through their owners. */
    public CompoundTag write(Cube cube, HolderLookup.Provider registries) {
        CompoundTag tag = sectionTag(cube.x, cube.y, cube.z, cube.section);
        ListTag entities = new ListTag();
        for (BlockEntity entity : cube.blockEntities.values()) {
            if (!entity.isRemoved()) entities.add(entity.saveWithFullMetadata(registries));
        }
        if (!entities.isEmpty()) tag.put("block_entities", entities);
        if (!cube.edited) tag.putBoolean(UNTOUCHED, true);
        return tag;
    }

    /** Any thread: a cube just as the generator made it, with its block entities still as tags. */
    public CompoundTag writeGenerated(int x, int y, int z, LevelChunkSection section, List<CompoundTag> blockEntities) {
        CompoundTag tag = sectionTag(x, y, z, section);
        if (!blockEntities.isEmpty()) {
            ListTag entities = new ListTag();
            entities.addAll(blockEntities);
            tag.put("block_entities", entities);
        }
        tag.putBoolean(UNTOUCHED, true);
        return tag;
    }

    private CompoundTag sectionTag(int x, int y, int z, LevelChunkSection section) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", VERSION);
        tag.putInt("x", x); tag.putInt("y", y); tag.putInt("z", z);
        tag.put("blocks", STATES.encodeStart(NbtOps.INSTANCE, section.getStates()).getOrThrow());
        tag.put("biomes", biomes.encodeStart(NbtOps.INSTANCE, section.getBiomes()).getOrThrow());
        return tag;
    }

    /** Any thread: the entity tags saved under a key, or none. */
    public static List<CompoundTag> tags(CompoundTag tag, String key) {
        List<CompoundTag> list = new ArrayList<>();
        for (Tag entry : tag.getList(key, Tag.TAG_COMPOUND)) list.add((CompoundTag) entry);
        return list;
    }

    /** Reads a saved cube and verifies its header against its actual region key. */
    public Decoded read(long key, CompoundTag tag) { return read(key, tag, false); }

    Decoded read(long key, CompoundTag tag, boolean inspectPalette) {
        if (!tag.contains("v", Tag.TAG_INT) || tag.getInt("v") != VERSION
                || !tag.contains("x", Tag.TAG_INT) || tag.getInt("x") != CubeKey.x(key)
                || !tag.contains("y", Tag.TAG_INT) || tag.getInt("y") != CubeKey.y(key)
                || !tag.contains("z", Tag.TAG_INT) || tag.getInt("z") != CubeKey.z(key)) {
            throw new IllegalArgumentException("Invalid version or coordinates for cube " + CubeKey.toString(key));
        }
        return read(tag, inspectPalette);
    }

    /**
     * Any thread. Block entities stay as tags until the owner thread adopts the cube. Blocks and biomes
     * from a mod that has since been removed become air and plains, like vanilla chunks, so the rest of
     * the cube (someone's build) survives instead of the whole cube being regenerated.
     */
    public Decoded read(CompoundTag tag) { return read(tag, false); }

    private Decoded read(CompoundTag tag, boolean inspectPalette) {
        CompoundTag original = tag.getCompound("blocks");
        CompoundTag blocks = savedBlockStates.apply(original);
        var blockResult = STATES.parse(NbtOps.INSTANCE, blocks);
        var states = blockResult.promotePartial(error -> missing(tag, error)).getOrThrow();
        var biomeResult = biomes.parse(NbtOps.INSTANCE, tag.get("biomes"));
        var biomeData = biomeResult.promotePartial(error -> missing(tag, error)).getOrThrow();
        LevelChunkSection section = new LevelChunkSection(states, biomeData);
        section.recalcBlockCounts();
        boolean partial = inspectPalette && (blockResult.error().isPresent() || biomeResult.error().isPresent()
                || incompletePalette(blocks, tag.getCompound("biomes")));
        return new Decoded(section, tags(tag, "block_entities"), blocks != original, partial);
    }

    private boolean incompletePalette(CompoundTag blocks, CompoundTag biomeTag) {
        for (Tag value : blocks.getList("palette", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            var name = net.minecraft.resources.ResourceLocation.tryParse(entry.getString("Name"));
            if (name == null) return true;
            var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(name);
            if (block.isEmpty()) return true;
            if (entry.contains("Properties") && !entry.contains("Properties", Tag.TAG_COMPOUND)) return true;
            CompoundTag properties = entry.getCompound("Properties");
            for (String key : properties.getAllKeys()) {
                var property = block.get().getStateDefinition().getProperty(key);
                if (!properties.contains(key, Tag.TAG_STRING) || property == null || property.getValue(properties.getString(key)).isEmpty()) return true;
            }
        }
        for (Tag value : biomeTag.getList("palette", Tag.TAG_STRING)) {
            var name = net.minecraft.resources.ResourceLocation.tryParse(value.getAsString());
            if (name == null || !biomeRegistry.containsKey(name)) return true;
        }
        return false;
    }

    private static void missing(CompoundTag tag, String error) {
        Cubic.LOGGER.warn("Saved cube [{},{},{}]: {}", tag.getInt("x"), tag.getInt("y"), tag.getInt("z"), error);
    }

    public static byte[] sectionBytes(LevelChunkSection section) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(section.getSerializedSize()));
        section.write(buffer);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    public static LevelChunkSection readSection(byte[] bytes, Registry<Biome> biomes) {
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
        section.recalcBlockCounts();
        return section;
    }

    public Registry<Biome> biomeRegistry() { return biomeRegistry; }
}
