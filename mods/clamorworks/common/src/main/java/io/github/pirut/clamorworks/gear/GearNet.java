package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.gear.Ear;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.Net;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Messages of the gear. Clients only ever say what keys they hold and what they picked on a screen. */
public final class GearNet {
    /** To the server: {m, on}; {op, piece, x, y, slot}; {walk}; {}; {id, x, z}. */
    public static final ResourceLocation TRIGGER = Clamorworks.id("gear_trigger"), PLUG = Clamorworks.id("gear_plug"), MARK = Clamorworks.id("gear_mark"),
            TAKE_OVER = Clamorworks.id("gear_take_over"), MAP_ORDER = Clamorworks.id("gear_map_order");
    private static final ResourceLocation HUD = Clamorworks.id("gear_hud"), SHOT = Clamorworks.id("gear_shot"), HIT = Clamorworks.id("gear_hit"),
            ARCS = Clamorworks.id("gear_arcs"), LONG = Clamorworks.id("gear_long"), BOOM = Clamorworks.id("gear_boom"), EARS = Clamorworks.id("gear_ears");
    /** How far off others see a shot. */
    private static final double SEEN = 96, LONG_SEEN = 220;

    // Set by the client, so nothing here names a client class
    public static Consumer<CompoundTag> onHud = t -> {}, onShot = t -> {}, onHit = t -> {}, onArcs = t -> {}, onLong = t -> {}, onBoom = t -> {}, onEars = t -> {};
    public static Runnable openPlugs = () -> {};

    static void init() {
        Net.toServer(TRIGGER, GunPlay::trigger);
        Net.toServer(PLUG, Plugs::answer);
        Net.toServer(MARK, (player, tag) -> Orders.spyglass(player, tag.getBoolean("walk")));
        Net.toServer(TAKE_OVER, (player, tag) -> {
            if (player.getVehicle() instanceof Vehicle v && v.getFirstPassenger() == player) v.order(null);
        });
        Net.toServer(MAP_ORDER, (player, tag) -> {
            Works.MapOrder order = Works.mapOrders().get(tag.getString("id"));
            if (order == null || !player.isAlive() || player.isSpectator()) return;
            int x = tag.getInt("x"), z = tag.getInt("z");
            BlockPos at = new BlockPos(x, 0, z);
            // Where land lies over land, a place on the map is in the one the player is in
            int near = player.getBlockY(), y = player.level().hasChunk(x >> 4, z >> 4) ? Lands.surface(player.level(), Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, near) : 0;
            at = at.atY(Chunks.there(player.level(), at.atY(y - 1)) ? y : Lands.expected(player.serverLevel(), x, z, near, 0));
            order.act().accept(player, at);
        });
        Net.toClient(HUD, t -> onHud.accept(t));
        Net.toClient(SHOT, t -> onShot.accept(t));
        Net.toClient(HIT, t -> onHit.accept(t));
        Net.toClient(ARCS, t -> onArcs.accept(t));
        Net.toClient(LONG, t -> onLong.accept(t));
        Net.toClient(BOOM, t -> onBoom.accept(t));
        Net.toClient(EARS, t -> onEars.accept(t));
    }

    /** From the client: carries out one of {@link Works#mapOrders} at a place on the map. */
    public static void orderFromMap(String id, int x, int z) {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putInt("x", x);
        t.putInt("z", z);
        Net.sendToServer(MAP_ORDER, t);
    }

    /** Charge, shield and shots, if they have changed since the last time (or {@code now} in any case). */
    static void hud(ServerPlayer player, Kits.Kit kit, boolean now) {
        int charge = (int) kit.suit.charge, holds = (int) kit.suit.holds(), shield = (int) Math.ceil(kit.suit.shield * 10 - 1e-6), full = (int) (kit.suit.shieldHolds() * 10);
        Gun g = kit.gun;
        Kits.Chamber c = g == null ? null : kit.chamber(g);
        int left = c == null ? 0 : c.left, bag = g == null ? 0 : GunPlay.carried(player, g);
        long key = charge * 31L + holds;
        for (int v : new int[]{shield, full, g == null ? -1 : g.ordinal(), left, bag}) key = key * 1_000_003 + v;
        if (!now && key == kit.told) return;
        kit.told = key;
        CompoundTag t = new CompoundTag();
        t.putInt("charge", charge);
        t.putInt("holds", holds);
        t.putInt("shield", shield);
        t.putInt("full", full);
        if (g != null) {
            t.putString("gun", g.id);
            t.putInt("left", left);
            t.putInt("bag", bag);
            t.putString("ammo", left > 0 ? c.item : "");
            if (kit.opening > 0) t.putByte("wait", (byte) kit.opening);
        }
        kit.opening = 0;
        Net.send(player, HUD, t);
    }

    /**
     * Shows a shot to everyone near but {@code except}, whose own client has shown it already.
     *
     * @param id what fired: a player or a vehicle
     * @param mount 0 from the hand, 1 a vehicle's gun, 2 its sprayer
     */
    static void shot(ServerLevel level, @Nullable ServerPlayer except, int id, Gun gun, int mount, int pellets, float roll, Entity aims) {
        shot(level, except, id, gun, mount, pellets, roll, aims.getX(), aims.getY(), aims.getZ(), aims.getYRot(), aims.getXRot());
    }

    static void shot(ServerLevel level, @Nullable ServerPlayer except, int id, Gun gun, int mount, int pellets, float roll, double x, double y, double z,
                     float yaw, float pitch) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putByte("gun", (byte) gun.ordinal());
        t.putByte("m", (byte) mount);
        t.putByte("n", (byte) pellets);
        t.putFloat("roll", roll);
        t.putFloat("yaw", yaw);
        t.putFloat("pitch", pitch);
        for (ServerPlayer p : level.players()) if (p != except && p.distanceToSqr(x, y, z) < SEEN * SEEN) Net.send(p, SHOT, t);
    }

    static void hit(ServerPlayer player, int hits, int kills) {
        CompoundTag t = new CompoundTag();
        t.putShort("n", (short) hits);
        t.putShort("dead", (short) kills);
        Net.send(player, HIT, t);
    }

    /** Sparks from one point to others. */
    static void arcs(ServerLevel level, Vec3 from, List<Vec3> to) {
        CompoundTag t = new CompoundTag();
        t.putDouble("x", from.x);
        t.putDouble("y", from.y);
        t.putDouble("z", from.z);
        int[] off = new int[to.size() * 3];
        for (int i = 0; i < to.size(); i++) {
            Vec3 d = to.get(i).subtract(from);
            off[i * 3] = (int) Math.round(d.x * 32);
            off[i * 3 + 1] = (int) Math.round(d.y * 32);
            off[i * 3 + 2] = (int) Math.round(d.z * 32);
        }
        t.putIntArray("to", off);
        for (ServerPlayer p : level.players()) if (p.distanceToSqr(from) < 48 * 48) Net.send(p, ARCS, t);
    }

    /** A long shell on its way. */
    static void longShot(ServerLevel level, Vec3 from, Vec3 to, int ticks) {
        CompoundTag t = new CompoundTag();
        t.putDouble("x", from.x);
        t.putDouble("y", from.y);
        t.putDouble("z", from.z);
        t.putDouble("tx", to.x);
        t.putDouble("ty", to.y);
        t.putDouble("tz", to.z);
        t.putInt("ticks", ticks);
        for (ServerPlayer p : level.players()) if (Math.min(p.distanceToSqr(from), p.distanceToSqr(to)) < LONG_SEEN * LONG_SEEN) Net.send(p, LONG, t);
    }

    /** An ember shell going off: too much light, smoke and shaking for the game's own messages. */
    static void boom(ServerLevel level, Vec3 at, double radius) {
        CompoundTag t = new CompoundTag();
        t.putDouble("x", at.x);
        t.putDouble("y", at.y);
        t.putDouble("z", at.z);
        t.putFloat("r", (float) radius);
        for (ServerPlayer p : level.players()) if (p.distanceToSqr(at) < LONG_SEEN * LONG_SEEN) Net.send(p, BOOM, t);
    }

    /** Who the echo plug-in hears: {x, z, how many} for each group. */
    static void ears(ServerPlayer player, List<Ear.Group> groups) {
        int[] at = new int[groups.size() * 3];
        for (int i = 0; i < groups.size(); i++) {
            at[i * 3] = (int) Math.round(player.getX() + groups.get(i).x());
            at[i * 3 + 1] = (int) Math.round(player.getZ() + groups.get(i).z());
            at[i * 3 + 2] = groups.get(i).size();
        }
        CompoundTag t = new CompoundTag();
        t.putIntArray("at", at);
        Net.send(player, EARS, t);
    }

    private GearNet() {}
}
