package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Drone;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanContent;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Drones, tagged chests and plans. */
public final class DroneContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static final Reg<TowerBlock> TOWER = Reg.of(Registries.BLOCK, "drone_tower", () -> new TowerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.PODZOL)
            .strength(2.5f, 6).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK).isValidSpawn((s, l, p, t) -> false)
            .isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false)));
    public static final Reg<BlockEntityType<TowerBlockEntity>> TOWER_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "drone_tower",
            () -> Platform.get().blockEntityType(TowerBlockEntity::new, List.of(TOWER.get())));
    public static final Reg<MenuType<TowerMenu>> TOWER_MENU = Reg.of(Registries.MENU, "drone_tower", () -> Platform.get().menuType(TowerMenu::new));

    public static final Reg<Item> TOWER_ITEM = item("drone_tower", () -> new BigBlockItem(TOWER.get(), new Item.Properties()));
    public static final Reg<Item> ROTOR = item("rotor", () -> new TipItem(new Item.Properties()));
    public static final Reg<Item> CARRIER = item("carrier_drone", () -> new TipItem(new Item.Properties().stacksTo(16)));
    public static final Reg<Item> BUILDER = item("builder_drone", () -> new TipItem(new Item.Properties().stacksTo(16)));
    private static final Map<Role, Reg<Item>> TAGS = new EnumMap<>(Role.class);
    private static final Map<WishKind, Reg<MenuType<WishMenu>>> WISHES = new EnumMap<>(WishKind.class);

    static {
        for (Role r : Role.values()) if (r != Role.PLAYER) TAGS.put(r, item(r.id + "_tag", () -> new TagItem(r, new Item.Properties())));
        for (WishKind k : WishKind.values()) {
            WISHES.put(k, Reg.of(Registries.MENU, "drone_wishes/" + k.role.id, () -> Platform.get().menuType((id, inventory) -> new WishMenu(k, id, inventory))));
        }
    }

    public static final Reg<Item> RADIO = item("drone_radio", () -> new RadioItem(new Item.Properties().stacksTo(1)));

    public static void init() {
        DroneNet.init();
        PlanContent.init();
        BlockUse.listen(TagUse::use);
        ServerEvents.onTick(DroneLevel::tickAll);
        ServerEvents.onStopped(server -> DroneLevel.clear());
        Works.mapLayer("drones", Txt.of("map.drones", "Drones"), "clamorworks:carrier_drone", (level, out) -> {
            DroneLevel drones = DroneLevel.of(level);
            for (Tower<ItemKey> t : drones.grid().towers()) if (out.sees(t.x, t.z) && Teams.team(level, Spot.of(t.id)) == out.team()) out.mark(t.x, t.z, Float.NaN, 0xFFC56F4E, TOWER.get().getName());
            int n = 0;
            for (Drone<ItemKey> d : drones.grid().drones()) {
                double[] at = drones.grid().where(d);
                if (!out.sees(at[0], at[2]) || d.tower() != null && Teams.team(level, Spot.of(d.tower().id)) != out.team()) continue;
                out.mark(at[0], at[2], (float) Math.toDegrees(Math.atan2(d.x0 - d.x1, d.z1 - d.z0)), d.kind == Kind.BUILDER ? 0xFF6FB093 : 0xFFFFD070, null);
                if (++n >= 400) break;
            }
        });
    }

    /** The item of a tag. */
    public static Item tag(Role role) {
        return TAGS.getOrDefault(role, TAGS.get(Role.SUPPLY)).get();
    }

    static Item drone(Kind kind) {
        return (kind == Kind.BUILDER ? BUILDER : CARRIER).get();
    }

    public static MenuType<WishMenu> wishes(WishKind kind) {
        return WISHES.get(kind).get();
    }

    public static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> r = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(r);
        return r;
    }

    private DroneContent() {}
}
