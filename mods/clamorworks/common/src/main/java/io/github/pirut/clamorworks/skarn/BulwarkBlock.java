package io.github.pirut.clamorworks.skarn;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** A wall made to be hit: the Skarn need a long time to get through one (see {@link BlockWounds#toughness}). */
public class BulwarkBlock extends Block {
    public BulwarkBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }
}
