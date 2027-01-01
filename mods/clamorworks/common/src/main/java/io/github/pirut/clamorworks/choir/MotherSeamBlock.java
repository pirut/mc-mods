package io.github.pirut.clamorworks.choir;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.loot.LootParams;

/**
 * The largest nest there is, five by five and five high. To everything that looks for nests it is one: turrets and guns aim at it, posts and maps know it.
 * But no blow ever breaks it: the first one wakes the Colossus, it shuts, and only his fall breaks it open.
 */
public final class MotherSeamBlock extends GeodeBlock {
    public static final MapCodec<MotherSeamBlock> CODEC = simpleCodec(MotherSeamBlock::new);
    public static final BooleanProperty SHUT = BooleanProperty.create("shut");
    /** Its foot: see {@link #footRadius} and {@link #footHeight}. */
    static final int RADIUS = 2, HIGH = 5;

    public MotherSeamBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(GRADE, SkarnEntity.CINDERS).setValue(SHUT, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SHUT);
    }

    @Override
    public int footRadius() {
        return RADIUS;
    }

    @Override
    public int footHeight() {
        return HIGH;
    }

    /** A hole blown into its side closes again. */
    @Override
    public boolean mends() {
        return true;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MotherSeamBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (l, p, s, be) -> {
            if (be instanceof MotherSeamBlockEntity seam) seam.tick(l);
        };
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean gone = !newState.is(this);
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (gone && level instanceof ServerLevel server) SeamWorld.of(server).gone(server, pos);
    }

    /** What was in it goes to those who earned it. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of();
    }
}
