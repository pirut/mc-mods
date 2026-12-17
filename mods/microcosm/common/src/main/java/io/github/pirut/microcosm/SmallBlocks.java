package io.github.pirut.microcosm;

import javax.annotation.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MenuConstructor;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.RodBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * The blocks of the small world as things a small player handles: which blocks can be put down there and which way
 * round they go, and which do their job when used. The same on a player's game and on the server, so that what the
 * game shows at once is what the server then says.
 */
public final class SmallBlocks {
    private SmallBlocks() {}

    /** Said to a player whose block cannot be put down in the small world. */
    public static final String WONT_WORK = "microcosm.small.wont_work";
    /** Said to a player where a block's small world can take no more changes. */
    public static final String FULL = "microcosm.small.full";
    /** Said to a player with no room to grow where they stand. */
    public static final String NO_ROOM = "microcosm.ray.no_room";

    /**
     * Whether a block can be put down in the small world at all. A small block is only its looks and its shape: a
     * chest, a furnace or a sign would be a dead thing that had swallowed the real one (and whatever was in it), and
     * half a door or half a bed is no use to anyone. Those stay in the hand.
     */
    public static boolean fits(BlockState state) {
        return state.getRenderShape() == RenderShape.MODEL && !state.hasBlockEntity() && !state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && !state.hasProperty(BlockStateProperties.BED_PART);
    }

    /**
     * The block a player's stack puts down, the way round it goes at full size: a log lies along the side it was put
     * against, stairs face the way the player looks, a slab or stairs put against the upper half of a side or under a
     * block go in at the top, and a furnace-like front faces the player. Null for what cannot be put down.
     *
     * @param face  the side of the block it is put against
     * @param upper whether the upper half of that side was clicked
     */
    public static @Nullable BlockState placed(ItemStack stack, Direction face, boolean upper, Player player) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        BlockState state = item.getBlock().defaultBlockState();
        if (!fits(state)) return null;
        try {
            Block block = state.getBlock();
            Direction look = player.getDirection();
            boolean top = face == Direction.DOWN || face != Direction.UP && upper;
            if (state.hasProperty(BlockStateProperties.AXIS)) state = state.setValue(BlockStateProperties.AXIS, face.getAxis());
            if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) state = state.setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
            if (state.hasProperty(BlockStateProperties.HALF)) state = state.setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
            if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                Direction facing = block instanceof StairBlock || block instanceof FenceGateBlock ? look
                        : block instanceof TrapDoorBlock && face.getAxis().isHorizontal() ? face : look.getOpposite();
                state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            }
            if (state.hasProperty(BlockStateProperties.FACING)) {
                state = state.setValue(BlockStateProperties.FACING, block instanceof RodBlock ? face : Direction.orderedByNearest(player)[0].getOpposite());
            }
        } catch (RuntimeException failure) {
            // A block from another mod that will not be turned: it goes down as it comes.
            return item.getBlock().defaultBlockState();
        }
        return state;
    }

    /** A side by its number, as it comes over the wire: up for anything that is not a side. */
    public static Direction face(int number) {
        return number >= 0 && number < 6 ? Direction.from3DDataValue(number) : Direction.UP;
    }

    /**
     * Whether a small block does its job when a small player uses it: the benches that are only a screen to work at,
     * with nothing kept in the block itself. A crafting table makes survival at this size possible at all.
     */
    public static boolean works(BlockState state) {
        return state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.STONECUTTER) || state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.GRINDSTONE)
                || state.is(Blocks.LOOM) || state.is(Blocks.CARTOGRAPHY_TABLE) || state.is(BlockTags.ANVIL);
    }

    /**
     * Opens a small bench for a small player. The game's own screens close themselves when their block is not where they
     * were opened, and this one is nowhere in the game's own blocks: they stay open here while the player lives.
     */
    static boolean use(ServerPlayer player, BlockState state) {
        ContainerLevelAccess access = ContainerLevelAccess.create(player.level(), player.blockPosition());
        MenuConstructor menu;
        if (state.is(Blocks.CRAFTING_TABLE)) {
            menu = (id, inventory, who) -> new CraftingMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(Blocks.STONECUTTER)) {
            menu = (id, inventory, who) -> new StonecutterMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(Blocks.SMITHING_TABLE)) {
            menu = (id, inventory, who) -> new SmithingMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(Blocks.GRINDSTONE)) {
            menu = (id, inventory, who) -> new GrindstoneMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(Blocks.LOOM)) {
            menu = (id, inventory, who) -> new LoomMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(Blocks.CARTOGRAPHY_TABLE)) {
            menu = (id, inventory, who) -> new CartographyTableMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else if (state.is(BlockTags.ANVIL)) {
            menu = (id, inventory, who) -> new AnvilMenu(id, inventory, access) {
                @Override public boolean stillValid(Player by) { return by.isAlive(); }
            };
        } else return false;
        return player.openMenu(new SimpleMenuProvider(menu, state.getBlock().getName())).isPresent();
    }

    /** Tells a player something over their hotbar. */
    public static void say(Player player, String key) {
        if (player instanceof ServerPlayer server) Discovery.prompt(server);
        player.displayClientMessage(Component.translatable(key), true);
    }
}
