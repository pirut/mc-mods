package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.heat.HeatContent;
import io.github.pirut.clamorworks.logic.LogicContent;
import io.github.pirut.clamorworks.logistics.LogisticsContent;
import io.github.pirut.clamorworks.nether.NetherContent;
import io.github.pirut.clamorworks.rail.RailContent;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Every machine, the filler block, their menus, and the creative tab for the whole mod. */
public final class MachineContent {
    /** The machines' items, in the order of the creative tab. */
    public static final List<Reg<Item>> ITEMS = new ArrayList<>();

    private static final Map<MachineSpec, Reg<MachineBlock>> BLOCKS = new EnumMap<>(MachineSpec.class);
    private static final Map<MachineSpec, Reg<MenuType<MachineMenu>>> MENUS = new EnumMap<>(MachineSpec.class);

    public static final Reg<FillerBlock> FILLER = Reg.of(Registries.BLOCK, "filler", FillerBlock::new);
    /** One type for every machine. */
    public static final Reg<BlockEntityType<MachineBlockEntity>> ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "machine",
            () -> Platform.get().blockEntityType(MachineBlockEntity::new, BLOCKS.values().stream().map(Reg::get).toList()));

    static {
        for (MachineSpec spec : MachineSpec.values()) {
            Reg<MachineBlock> block = Reg.of(Registries.BLOCK, spec.id(), () -> new MachineBlock(spec, properties()));
            BLOCKS.put(spec, block);
            Reg<Item> item = Reg.of(Registries.ITEM, spec.id(), () -> new BigBlockItem(block.get(), new Item.Properties()));
            ITEMS.add(item);
            Reg<MenuType<MachineMenu>> menu = Reg.of(Registries.MENU, "machine/" + spec.id(),
                    () -> Platform.get().menuType((id, inventory) -> new MachineMenu(spec, id, inventory)));
            MENUS.put(spec, menu);
        }
    }

    public static final Reg<CreativeModeTab> TAB = Reg.of(Registries.CREATIVE_MODE_TAB, "main", () -> Platform.get().creativeTab()
            .title(Component.translatableWithFallback("itemGroup.clamorworks", "Clamorworks"))
            .icon(() -> new ItemStack(block(MachineSpec.DIAMOND_FABRICATOR)))
            .displayItems((parameters, out) -> {
                for (List<? extends Reg<? extends Item>> group : groups()) for (Reg<? extends Item> r : group) out.accept(r.get());
            })
            .build());

    /** The items of one system, and what the handbook calls them. */
    public record Group(Component name, List<? extends Reg<? extends Item>> items) {}

    /** Every item of the mod, a system at a time, in the order of the creative tab and of the handbook. */
    public static List<Group> catalogue() {
        return List.of(new Group(Txt.of("group.belts", "Belts, arms, pipes and power poles"), LogisticsContent.ITEMS), new Group(Txt.of("group.machines", "Machines"), ITEMS),
                new Group(Txt.of("group.land", "The land, Skarn and turrets"), SkarnContent.ITEMS), new Group(Txt.of("group.trains", "Trains"), RailContent.ITEMS),
                new Group(Txt.of("group.drones", "Drones and plans"), DroneContent.ITEMS), new Group(Txt.of("group.logic", "Signals and numbers"), LogicContent.ITEMS),
                new Group(Txt.of("group.gear", "Weapons, armour plug-ins and vehicles"), GearContent.ITEMS), new Group(Txt.of("group.heavy", "Heavy industry"), HeatContent.ITEMS),
                new Group(Txt.of("group.nether", "The Nether"), NetherContent.ITEMS), new Group(Txt.of("group.choir", "The Colossus, and Skarn on your side"), ChoirContent.ITEMS),
                new Group(Txt.of("group.parts", "Tools, parts and punch cards"), ModItems.ITEMS));
    }

    /** The same without the names. */
    public static List<List<? extends Reg<? extends Item>>> groups() {
        List<List<? extends Reg<? extends Item>>> out = new ArrayList<>();
        for (Group g : catalogue()) out.add(g.items());
        return out;
    }

    /** Loading the class declares the content; this adds the messages and server hooks. */
    public static void init() {
        MachineNet.init();
    }

    public static MachineBlock block(MachineSpec spec) {
        return BLOCKS.get(spec).get();
    }

    public static MenuType<MachineMenu> menu(MachineSpec spec) {
        return MENUS.get(spec).get();
    }

    static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_GRAY).strength(2.5f, 6f).sound(SoundType.POLISHED_DEEPSLATE).noOcclusion()
                .pushReaction(PushReaction.BLOCK).isValidSpawn((s, l, p, t) -> false).isRedstoneConductor((s, l, p) -> false)
                .isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false);
    }

    private MachineContent() {}
}
