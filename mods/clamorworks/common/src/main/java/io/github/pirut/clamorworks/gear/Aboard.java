package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * Who leaves the game while they fly with others comes back on board. The game itself keeps a vehicle with its rider only if there is just the one: everybody
 * else it puts back into the air where they sat. So their own file says which ship it was. Is it gone, or full, they come back on the ground below.
 */
public final class Aboard {
    private static final String KEY = "clamorworks_aboard";
    /** Ticks to wait for the ship to be loaded, with the land it is in; and how long a fall is made soft meanwhile. */
    private static final int WAITS = 60, SOFT = 100;
    /** How far round a place is looked for ground to stand on, in blocks. */
    private static final int ROUND = 24;
    /** And how far down. */
    private static final int DEEP = 512;

    private static final class Back {
        final UUID ship;
        int waited;

        Back(UUID ship) {
            this.ship = ship;
        }
    }

    /** Those who have come back and are not on board yet. */
    private static final Map<ServerPlayer, Back> BACK = new WeakHashMap<>();

    /** A player's file is written: when they leave, and now and then before. */
    public static void save(ServerPlayer player, CompoundTag tag) {
        Back b = BACK.get(player);
        // Alone on board: the game keeps the ship with them
        UUID ship = b != null ? b.ship : player.getVehicle() instanceof Skyship s && s.getPassengers().size() > 1 ? s.getUUID() : null;
        if (ship != null) tag.putUUID(KEY, ship);
    }

    /** A player's file is read: they come into the game. */
    public static void load(ServerPlayer player, CompoundTag tag) {
        if (tag.hasUUID(KEY)) BACK.put(player, new Back(tag.getUUID(KEY)));
    }

    /** Every tick. */
    static void tick() {
        if (BACK.isEmpty()) return;
        for (Iterator<Map.Entry<ServerPlayer, Back>> all = BACK.entrySet().iterator(); all.hasNext(); ) {
            Map.Entry<ServerPlayer, Back> e = all.next();
            ServerPlayer p = e.getKey();
            // Read, but not in the game yet
            if (p.tickCount == 0 && !p.isRemoved()) continue;
            if (p.isRemoved() || back(p, e.getValue())) all.remove();
        }
    }

    static void clear() {
        BACK.clear();
    }

    /** One more try; true if there is nothing left to do. */
    private static boolean back(ServerPlayer p, Back b) {
        if (!p.isAlive() || p.isSpectator() || p.isPassenger()) return true;
        ServerLevel level = p.serverLevel();
        if (level.getEntity(b.ship) instanceof Skyship ship && !ship.isRemoved()) {
            if (ship.canAddPassenger(p) && p.startRiding(ship, true)) return true;
            b.waited = WAITS;
        }
        if (p.getAbilities().flying) return true;
        if (b.waited == 0) p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, SOFT, 0, false, false));
        if (++b.waited < WAITS) return false;
        Vec3 on = ground(level, p);
        if (on == null) {
            // Nothing but lava or nothing at all below: time to find a way
            p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 1200, 0, false, true));
            p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 2400, 0, false, true));
            return true;
        }
        if (on.distanceToSqr(p.position()) > 9) p.teleportTo(on.x, on.y, on.z);
        p.resetFallDistance();
        p.displayClientMessage(Txt.of("skyship.gone", "The Skyship has flown on without you"), true);
        return true;
    }

    /** The nearest safe place below, straight down first: in a cave that is the floor of the cave. */
    @Nullable
    private static Vec3 ground(ServerLevel level, ServerPlayer p) {
        int x = p.getBlockX(), z = p.getBlockZ();
        for (int r = 0; r <= ROUND; r += r < 4 ? 1 : 4) {
            int n = r == 0 ? 1 : 8 * Math.min(r, 3);
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                int gx = x + (int) Math.round(Math.cos(a) * r), gz = z + (int) Math.round(Math.sin(a) * r);
                Vec3 on = below(level, p, gx, gz);
                if (on != null) return on;
            }
        }
        return null;
    }

    /** What somebody would come down on in a column, if that is a place to stand. */
    @Nullable
    private static Vec3 below(ServerLevel level, ServerPlayer p, int x, int z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, p.getBlockY(), z);
        for (int low = Math.max(Lands.bottom(level), at.getY() - DEEP); at.getY() >= low; at.move(0, -1, 0)) {
            if (!Chunks.there(level, at)) return null;
            if (!level.getBlockState(at).isAir()) return stand(level, p, at.above(), 3);
        }
        return null;
    }

    /** Where somebody can stand or swim in a column, from a place downwards for so many blocks: nowhere in lava or fire, and nothing below lava counts. */
    @Nullable
    static Vec3 stand(Level level, LivingEntity who, BlockPos from, int deep) {
        BlockPos.MutableBlockPos p = from.mutable();
        for (int down = 0; down < deep; down++, p.move(0, -1, 0)) {
            FluidState wet = level.getFluidState(p);
            if (wet.is(FluidTags.LAVA)) return null;
            if (wet.is(FluidTags.WATER) && level.getBlockState(p).getCollisionShape(level, p).isEmpty()) return Vec3.atBottomCenterOf(p);
            Vec3 on = DismountHelper.findSafeDismountLocation(who.getType(), level, p, true);
            if (on != null) return on;
        }
        return null;
    }

    private Aboard() {}
}
