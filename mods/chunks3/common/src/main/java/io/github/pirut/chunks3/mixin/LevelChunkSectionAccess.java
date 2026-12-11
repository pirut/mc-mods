package io.github.pirut.chunks3.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct access to a section's block/fluid counts and containers so local section copies skip {@code recalcBlockCounts()}. */
@Mixin(LevelChunkSection.class)
public interface LevelChunkSectionAccess {
    @Accessor("nonEmptyBlockCount") short chunks3$nonEmptyBlockCount();
    @Accessor("nonEmptyBlockCount") void chunks3$setNonEmptyBlockCount(short count);
    @Accessor("tickingBlockCount") short chunks3$tickingBlockCount();
    @Accessor("tickingBlockCount") void chunks3$setTickingBlockCount(short count);
    @Accessor("tickingFluidCount") short chunks3$tickingFluidCount();
    @Accessor("tickingFluidCount") void chunks3$setTickingFluidCount(short count);
    @Mutable @Accessor("states") void chunks3$setStates(PalettedContainer<BlockState> states);
    @Accessor("biomes") void chunks3$setBiomes(PalettedContainerRO<Holder<Biome>> biomes);
}
