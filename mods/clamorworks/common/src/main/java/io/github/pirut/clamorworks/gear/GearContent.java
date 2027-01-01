package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.clamorworks.world.EntityPorts;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Player weapons, armour plug-ins, vehicles and more turrets. */
public final class GearContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    // ------------------------------------------------------------------ things that move

    public static final Reg<EntityType<Shell>> SHELL = Reg.of(Registries.ENTITY_TYPE, "gear_shell",
            () -> EntityType.Builder.<Shell>of(Shell::new, MobCategory.MISC).sized(0.3f, 0.3f).clientTrackingRange(8).updateInterval(4).build("gear_shell"));
    public static final Reg<EntityType<Spill>> SPILL = Reg.of(Registries.ENTITY_TYPE, "spill",
            () -> EntityType.Builder.<Spill>of(Spill::new, MobCategory.MISC).fireImmune().sized(0.5f, 0.1f).clientTrackingRange(6).updateInterval(200).build("spill"));
    public static final Reg<EntityType<TinHopper>> TIN_HOPPER = Reg.of(Registries.ENTITY_TYPE, "tin_hopper",
            () -> EntityType.Builder.<TinHopper>of(TinHopper::new, MobCategory.MISC).fireImmune().sized(0.4f, 0.5f).clientTrackingRange(5).updateInterval(2).build("tin_hopper"));
    public static final Reg<EntityType<Vehicle>> BUGGY = vehicle(Rig.BUGGY, (t, l) -> new Vehicle(t, l, Rig.BUGGY));
    public static final Reg<EntityType<Vehicle>> CRAWLER = vehicle(Rig.CRAWLER, (t, l) -> new Vehicle(t, l, Rig.CRAWLER));
    public static final Reg<EntityType<Walker>> WALKER = vehicle(Rig.WALKER, Walker::new);

    /** Seen from farther off than the others: it is ten times as big. */
    public static final Reg<EntityType<Skyship>> SKYSHIP = Reg.of(Registries.ENTITY_TYPE, Rig.SKYSHIP.id, () -> EntityType.Builder.<Skyship>of(Skyship::new, MobCategory.MISC)
            .fireImmune().sized(Rig.SKYSHIP.width, Rig.SKYSHIP.height).clientTrackingRange(16).updateInterval(2).build(Rig.SKYSHIP.id));

    // ------------------------------------------------------------------ in the hand

    public static final Map<Gun, Reg<Item>> GUNS = new EnumMap<>(Gun.class);
    public static final Map<Plug, Reg<Item>> PLUGS = new EnumMap<>(Plug.class);
    private static final Map<Rig, Reg<Item>> VEHICLES = new EnumMap<>(Rig.class);

    static {
        for (Gun g : Gun.values()) GUNS.put(g, item(g.id, () -> new GunItem(g, new Item.Properties().stacksTo(1))));
    }

    public static final Reg<Item> SCATTER_SHELL = plain("scatter_shell");
    public static final Reg<Item> BLAST_SHELL = plain("blast_shell");
    public static final Reg<Item> EMBER_SHELL = item("ember_shell", () -> new TipItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));
    public static final Reg<Item> FIRE_FLASK = item("fire_flask", () -> new TipItem(new Item.Properties().stacksTo(16)));
    public static final Reg<ChargeBlock> CHARGE_BLOCK = Reg.of(Registries.BLOCK, Shell.Kind.BLAST.item, () -> new ChargeBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
            .instabreak().noCollission().sound(SoundType.STONE).pushReaction(PushReaction.DESTROY)));
    public static final Reg<Item> BLAST_CHARGE = item(Shell.Kind.BLAST.item, () -> new SetChargeItem(CHARGE_BLOCK.get(), Shell.Kind.BLAST, new Item.Properties().stacksTo(16)));
    public static final Reg<Item> SLOW_CHARGE = charge(Shell.Kind.SLOW);
    public static final Reg<Item> SWARM_CHARGE = charge(Shell.Kind.SWARM);
    public static final Reg<Item> REPAIR_KIT = item("repair_kit", () -> new RepairKitItem(new Item.Properties().durability(64)));

    static {
        for (Plug p : Plug.values()) PLUGS.put(p, item(p.id, () -> new PlugItem(p, new Item.Properties())));
        VEHICLES.put(Rig.BUGGY, item("buggy", () -> new VehicleItem(Rig.BUGGY, BUGGY, new Item.Properties().stacksTo(1))));
    }

    public static final Reg<Item> SWIVEL_MOUNT = plain("swivel_mount");

    static {
        VEHICLES.put(Rig.CRAWLER, item("crawler", () -> new VehicleItem(Rig.CRAWLER, CRAWLER, new Item.Properties().stacksTo(1))));
        VEHICLES.put(Rig.WALKER, item("walker", () -> new VehicleItem(Rig.WALKER, WALKER, new Item.Properties().stacksTo(1).rarity(Rarity.RARE))));
    }

    static {
        VEHICLES.put(Rig.SKYSHIP, item("skyship", () -> new VehicleItem(Rig.SKYSHIP, SKYSHIP, new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.EPIC))));
    }

    // ------------------------------------------------------------------ on guard

    public static final Reg<DefenceBlock> FLAME_TURRET = block("flame_turret", 6, 0, 2, true, FlameTurretBlockEntity::new);
    public static final Reg<DefenceBlock> LONG_GUN = block("long_gun", 9, 1, 3, false, LongGunBlockEntity::new);
    public static final Reg<DefenceBlock> LISTENING_POST = block("listening_post", 5, 1, 4, false, ListeningPostBlockEntity::new);
    public static final Reg<Item> LONG_SHELL = item("long_shell", () -> new TipItem(new Item.Properties().stacksTo(16)));

    public static final Reg<BlockEntityType<FlameTurretBlockEntity>> FLAME_TURRET_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "flame_turret",
            () -> Platform.get().blockEntityType(FlameTurretBlockEntity::new, List.of(FLAME_TURRET.get())));
    public static final Reg<BlockEntityType<LongGunBlockEntity>> LONG_GUN_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "long_gun",
            () -> Platform.get().blockEntityType(LongGunBlockEntity::new, List.of(LONG_GUN.get())));
    public static final Reg<BlockEntityType<ListeningPostBlockEntity>> LISTENING_POST_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "listening_post",
            () -> Platform.get().blockEntityType(ListeningPostBlockEntity::new, List.of(LISTENING_POST.get())));

    // ------------------------------------------------------------------ hooks

    /** Loading the class declares the content; this adds the hooks. */
    public static void init() {
        Plugs.init();
        GearNet.init();
        ServerEvents.onTick(GearContent::tick);
        ServerEvents.onStopped(s -> {
            LongShots.clear();
            Orders.clear();
            Sights.clear();
            ListeningPostBlockEntity.clear();
            Aboard.clear();
            softened = null;
        });
        // Fully swallowed blows are no hits at all: no red flash, no shove
        ServerEvents.onIgnoreDamage((target, source, amount) -> target instanceof ServerPlayer p && soft(p, source, amount) <= 0);
        ServerEvents.onDamage((target, source, amount) -> {
            if (!(target instanceof ServerPlayer p)) return amount;
            float left = soft(p, source, amount);
            if (left > 0) Plugs.brace(p, left);
            return left;
        });
        // With a gun in hand, or at a vehicle's gun, the use key fires, whatever block is in view. Crouched, a hand gun lets go: see GunItem.useOn
        BlockUse.swallow((player, hand, hit) -> GunItem.of(player.getMainHandItem()) != null ? !player.isSecondaryUseActive()
                : player.getVehicle() instanceof Vehicle v && v.armed() && v.gunner() == player 
                || player.getVehicle() instanceof WagonGun.Seat s && s.wagonGun(player) != null || player.getVehicle() instanceof Skyship ship && ship.place(player) == Skyship.PILOT);
        EntityPorts.add(Vehicle::portAt);
        Orders.init();
        Works.mapLayer("radar", Txt.of("radar.layer", "Listening posts"), "clamorworks:listening_post", ListeningPostBlockEntity::map);
    }

    private static void tick(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        Aboard.tick();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Kits.Kit kit = Kits.of(p);
            SuitPlay.tick(p, kit);
            Plugs.watch(p);
            GunPlay.tick(p, kit);
            if (p.tickCount % 4 == 0) GearNet.hud(p, kit, p.tickCount % 100 == 0);
        }
        LongShots.tick(server);
    }

    /** A blow that has been softened: the library asks twice about each, once whether to ignore it and once how hard it is. */
    private record Softened(ServerPlayer player, DamageSource source, long time, float left) {}

    private static Softened softened;

    private static float soft(ServerPlayer p, DamageSource source, float amount) {
        Softened s = softened;
        softened = null;
        long now = p.level().getGameTime();
        if (s != null && s.player == p && s.source == source && s.time == now) return s.left;
        float left = SuitPlay.soften(p, source, amount);
        // Nothing left: it is ignored, and nobody asks again
        if (left > 0) softened = new Softened(p, source, now, left);
        return left;
    }

    // ------------------------------------------------------------------ helpers

    public static Item vehicleItem(Rig rig) {
        return VEHICLES.get(rig).get();
    }

    private static <V extends Vehicle> Reg<EntityType<V>> vehicle(Rig rig, EntityType.EntityFactory<V> factory) {
        return Reg.of(Registries.ENTITY_TYPE, rig.id, () -> EntityType.Builder.of(factory, MobCategory.MISC).fireImmune().sized(rig.width, rig.height)
                .clientTrackingRange(10).updateInterval(2).build(rig.id));
    }

    private static Reg<DefenceBlock> block(String id, float hard, int radius, int height, boolean piped, BiFunction<BlockPos, BlockState, ? extends DefenceBlockEntity> entity) {
        Reg<DefenceBlock> block = Reg.of(Registries.BLOCK, id, () -> new DefenceBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(hard, 14)
                .sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK), radius, height, piped, entity));
        item(id, () -> new BigBlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static Reg<Item> charge(Shell.Kind kind) {
        return item(kind.item, () -> new ChargeItem(kind, new Item.Properties().stacksTo(16)));
    }

    private static Reg<Item> plain(String id) {
        return item(id, () -> new TipItem(new Item.Properties()));
    }

    private static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> item = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(item);
        return item;
    }

    private GearContent() {}
}
