package io.github.pirut.clamorworks.nether;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;

/**
 * What belongs to the Nether. The lava engine, the echo chamber and the hush post are machines like the others: MachineSpec has their numbers,
 * the machine package their work. Here is the rest: lodes, crystals, the relay.
 */
public final class NetherContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static final Reg<LodeBlock> LODE_QUARTZ = lode("lode_quartz", () -> Items.QUARTZ, 1, MapColor.NETHER, SoundType.NETHER_ORE, Blocks.NETHERRACK, 0);
    public static final Reg<LodeBlock> LODE_GLOW = lode("lode_glow", () -> Items.GLOWSTONE_DUST, 1, MapColor.NETHER, SoundType.NETHER_ORE, Blocks.NETHERRACK, 9);
    public static final Reg<LodeBlock> LODE_ANCIENT = lode("lode_ancient", () -> Items.NETHERITE_SCRAP, Echo.ANCIENT_TOIL, MapColor.COLOR_BLACK, SoundType.ANCIENT_DEBRIS,
            Blocks.BLACKSTONE, 0);

    public static final Reg<RelayBlock> ECHO_RELAY = Reg.of(Registries.BLOCK, "echo_relay", () -> new RelayBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).strength(1.5f, 6).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK)
            .lightLevel(s -> s.getValue(RelayBlock.LINK).light())));
    public static final Reg<BlockEntityType<RelayBlockEntity>> ECHO_RELAY_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "echo_relay",
            () -> Platform.get().blockEntityType(RelayBlockEntity::new, List.of(ECHO_RELAY.get())));

    static {
        item("echo_relay", () -> new RelayItem(ECHO_RELAY.get(), new Item.Properties()));
    }

    public static final Reg<Item> ECHO_CRYSTAL = item("echo_crystal", () -> new TipItem(new Item.Properties()));
    public static final Reg<Item> ECHO_CARD = item("echo_card", () -> new TipItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final Reg<Item> CRYSTAL_CLAPPER = item("crystal_clapper", () -> new TipItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    /** Loading the class declares the content; this adds the server hooks. */
    public static void init() {
        ServerEvents.onStopped(server -> Nether.clear());
    }

    private static Reg<LodeBlock> lode(String id, Supplier<Item> unit, int toil, MapColor color, SoundType sound, Block rock, int light) {
        Reg<LodeBlock> block = Reg.of(Registries.BLOCK, id, () -> new Lode(unit, toil, rock,
                BlockBehaviour.Properties.of().mapColor(color).strength(toil > 1 ? 12 : 4, toil > 1 ? 1200 : 6).sound(sound).lightLevel(s -> light)));
        item(id, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    /** Spent, it is the rock of its own land; and some of it sits fast. */
    private static final class Lode extends LodeBlock {
        private final int toil;
        private final Block rock;

        private Lode(Supplier<Item> unit, int toil, Block rock, Properties properties) {
            super(unit, properties);
            this.toil = toil;
            this.rock = rock;
        }

        @Override
        public int toil() {
            return toil;
        }

        @Override
        public BlockState worn(BlockState state) {
            return state.getValue(RICHNESS) > 0 ? super.worn(state) : rock.defaultBlockState();
        }

        /** What sits that fast only breaks up under a pick. */
        @Override
        public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
            return toil > 1 ? List.of() : super.getDrops(state, params);
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            Txt.tip(getDescriptionId(), lines);
        }
    }

    private static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> r = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(r);
        return r;
    }

    private NetherContent() {}
}
