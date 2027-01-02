package io.github.pirut.clamorworks.machine;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/** The item of a {@link BigBlock}: finds room for the whole footprint, or says why it can't be placed. */
public class BigBlockItem extends BlockItem {
    public BigBlockItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Nullable
    @Override
    public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
        if (!(getBlock() instanceof BigBlock big)) return context;
        BlockPos centre = BigBlock.findCentre(context, big.footRadius(), big.footHeight());
        if (centre == null) {
            if (context.getLevel().isClientSide && context.getPlayer() != null) {
                int across = big.footRadius() * 2 + 1;
                context.getPlayer().displayClientMessage(Txt.of("place.no_room", "No room here: it needs %s x %s blocks, %s high",
                        across, across, big.footHeight()), true);
            }
            return null;
        }
        return centre.equals(context.getClickedPos()) ? context : BlockPlaceContext.at(context, centre, context.getClickedFace());
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        Packed.tip(stack, lines);
        Txt.tip(getDescriptionId(), lines);
    }
}
