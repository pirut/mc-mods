package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.FlameTurretBlockEntity;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.gear.GearDamage;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Everything that shoots. In front a rack of weapons and the three vehicles, fuelled and loaded; behind them a line of every turret, and a
 * group of Skarn that comes through the gap in the wall. Far behind lies a small geode for the long gun.
 */
final class GearPart extends Part {
    private static final String[] RACK = {"repeater_rifle", "scatter_gun", "blast_launcher", "flame_lance", "blast_charge", "slow_charge"};
    private static final int GROUP = 14;

    /** The turrets that have to be loaded, by name. */
    private final Map<String, BlockPos> turrets = new LinkedHashMap<>();
    private final Map<String, UUID> vehicles = new LinkedHashMap<>();
    private final List<UUID> frames = new ArrayList<>();
    private BlockPos geode;
    private int sent, killed, burnt, blasted;
    /** Ticks the flame turret has been burning. */
    private int burned;

    GearPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "gear";
    }

    @Override
    protected void build() {
        // Far enough back for the Skarn and their geode to stand on it, wherever this is built
        floor(-22, 22, -2, 50, 10);
        rack();
        guns();
        park("buggy", GearContent.BUGGY.get(), -5, 4, "bolt_clip", 32);
        park("crawler", GearContent.CRAWLER.get(), 2, 4, "blast_shell", 16);
        park("walker", GearContent.WALKER.get(), 10, 4, "bolt_clip", 32);
        // Without clips: it would shoot the Skarn that are meant for the turrets
        park("skyship", GearContent.SKYSHIP.get(), 17, 4, "blast_charge", 16);
        // When there is power, oil and a shell in the barrel
        later(100, this::again);
    }

    private void rack() {
        for (int x = -19; x <= -9; x++) for (int y = 0; y < 3; y++) bricks(x, y, 4);
        for (int i = 0; i < RACK.length; i++) {
            ItemFrame frame = new ItemFrame(level, site.at(-18 + i, 1, 3), site.turn(BACK));
            frame.setItem(new ItemStack(item(RACK[i])), false);
            if (level.addFreshEntity(frame)) frames.add(frame.getUUID());
        }
        ArmorStand stand = new ArmorStand(level, 0, 0, 0);
        Vec3 at = site.point(-10, 0, 3);
        stand.moveTo(at.x, at.y, at.z, site.turn(BACK).toYRot(), 0);
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        List<ItemStack> suit = DemoGear.suit();
        for (int i = 0; i < slots.length; i++) stand.setItemSlot(slots[i], suit.get(i));
        level.addFreshEntity(stand);
        BlockPos ammo = box(-12, 3);
        for (String id : new String[] {"bolt_clip", "hard_clip", "diamond_clip", "scatter_shell", "blast_shell", "fire_flask", "repair_kit"}) {
            stock(ammo, item(id), id.equals("repair_kit") ? 1 : item(id).getDefaultMaxStackSize());
        }
    }

    /** Oil comes from a tank that is nearly full, power from one engine and a battery. */
    private void guns() {
        powerhouse("gear", -18, 8);
        battery("battery", 7, 8);
        pylon(5, 12);
        pylon(-9, 13);
        pylon(11, 12);

        tank(-8, 10, Fluid.LIGHT, 2400);
        pipe(Fluid.LIGHT, -6, 10, -4, 10);
        pipe(Fluid.LIGHT, -4, 11, -4, 17);
        turret("flame_turret", -4, 18);
        turret("bolt_turret", -11, 17);
        turret("bolt_turret", 4, 17);
        turret("lens_turret", 9, 15);
        turret("long_gun", 1, 11);
        turret("listening_post", 15, 12);
        // A way in, past the fire
        for (int x = -16; x <= 16; x++) {
            if (x < -7 || x > -1) put(x, 0, 23, Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());
        }
        geode = put(0, 0, 46, "geode", null);
    }

    private void turret(String id, int x, int z) {
        BlockPos p = put(x, 0, z, id, AHEAD);
        String name = id;
        for (int i = 2; turrets.containsKey(name); i++) name = id + "_" + i;
        turrets.put(name, p);
        String ammo = switch (id) {
            case "bolt_turret" -> "hard_clip";
            case "long_gun" -> "long_shell";
            default -> null;
        };
        if (ammo == null) return;
        ItemPort port = Ports.at(level, p);
        if (port == null || port.insert(ModItems.stack(ammo, 10), 0, 0, false).getCount() == 10) throw new IllegalStateException(id + " takes no " + ammo);
    }

    /** Side on to who looks, with coal in the trunk and something for its gun. */
    private void park(String id, EntityType<? extends Vehicle> type, int x, int z, String ammo, int count) {
        Vehicle v = type.create(level);
        if (v == null) throw new IllegalStateException("no " + id);
        Vec3 at = site.point(x, 0.05, z);
        v.moveTo(at.x, at.y, at.z, site.turn(LEFT).toYRot(), 0);
        CompoundTag tag = v.saveWithoutId(new CompoundTag());
        NonNullList<ItemStack> trunk = NonNullList.withSize(v.rig.trunk, ItemStack.EMPTY);
        boolean ship = v.rig == Rig.SKYSHIP;
        trunk.set(0, ship ? ModItems.stack("drum_lava", 16) : new ItemStack(Items.COAL, 64));
        trunk.set(1, ModItems.stack(ammo, count));
        if (!ship) trunk.set(2, ModItems.stack("bolt_clip", 32));
        trunk.set(3, ModItems.stack("fire_flask", 8));
        ContainerHelper.saveAllItems(tag, trunk, level.registryAccess());
        v.load(tag);
        if (!level.addFreshEntity(v)) throw new IllegalStateException("the " + id + " can't be put down");
        vehicles.put(id, v.getUUID());
    }

    /** Another group of them, from beyond the wall. */
    @Override
    public void again() {
        sent += SkarnWorld.spawn(level, site.at(0, 0, 38), site.at(-4, 0, 18), new Waking.Wave(GROUP - 5, 3, 2, 0, 0), 4);
        // The others see further than the flame turret: these begin where it can reach them
        sent += SkarnWorld.spawn(level, site.at(-4, 0, 26), site.at(-4, 0, 18), new Waking.Wave(0, 4, 0, 0, 0), 1);
    }

    @Override
    protected void watch() {
        // Asking about a chunk that is away would fetch it, again and again
        if (level.getGameTime() % 4 == 0 && level.isLoaded(turrets.get("flame_turret")) && level.getBlockEntity(turrets.get("flame_turret")) instanceof FlameTurretBlockEntity t
                && t.getUpdateTag(level.registryAccess()).getBoolean("firing")) burned += 4;
    }

    @Override
    protected void died(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof SkarnEntity) || entity.level() != level || entity.distanceToSqr(Vec3.atCenterOf(site.at(0, 0, 18))) > 60 * 60) return;
        killed++;
        if (source.is(GearDamage.FLAME)) burnt++;
        else if (source.is(GearDamage.BLAST)) blasted++;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        int parked = 0, shown = 0;
        for (UUID id : vehicles.values()) if (level.getEntity(id) instanceof Vehicle v && v.isAlive()) parked++;
        for (UUID id : frames) if (level.getEntity(id) instanceof ItemFrame frame && !frame.getItem().isEmpty()) shown++;
        float left = level.getBlockEntity(geode) instanceof GeodeBlockEntity g ? g.health() : 0;
        int stand = 0;
        for (BlockPos p : turrets.values()) if (level.getBlockState(p).hasBlockEntity()) stand++;
        f.put("turrets", stand + "/" + turrets.size()).put("skarn_sent", sent).put("skarn_killed", killed).put("by_fire", burnt).put("by_blast", blasted).put("flame_turret_ticks", burned)
                .put("geode_health", left).put("vehicles", parked + "/" + vehicles.size()).put("rack", shown + "/" + RACK.length);
        f.need("turrets", stand == turrets.size()).need("turrets_killed", killed >= GROUP / 2).need("flame_turret_burned", burned > 0).need("long_gun_hit", left < 150)
                .need("vehicles", parked == vehicles.size()).need("rack", shown == RACK.length);
    }
}
