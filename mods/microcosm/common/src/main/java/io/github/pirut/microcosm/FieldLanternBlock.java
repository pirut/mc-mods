package io.github.pirut.microcosm;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A freestanding camp light at either scale. */
public final class FieldLanternBlock extends Block {
    private static final VoxelShape LANTERN = Shapes.or(box(3, 0, 3, 13, 12, 13), box(6, 12, 6, 10, 15, 10));

    public FieldLanternBlock() {
        super(Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(0.6F).sound(SoundType.LANTERN)
                .noOcclusion().lightLevel(state -> 15));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Component.translatable("block.microcosm.field_lantern.camp").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("block.microcosm.field_lantern.pin").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("block.microcosm.field_lantern.clear").withStyle(ChatFormatting.GRAY));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return LANTERN;
    }
}
