package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Firing, on the server. The client only says that the trigger is held; where to, how often and with what is decided here. */
public final class GunPlay {
    /** Boxes are this much larger than life: what the player aimed at has moved on by the time the shot gets here. */
    private static final double KINDNESS = 0.2;
    /** Ticks it takes to change a clip. Single shells need no changing. */
    private static final int CHANGE = 14;

    /** What came of a shot. */
    record Result(int hits, int kills) {
        static final Result NONE = new Result(0, 0);
    }

    /** From a client: {m: 0 hand, 1 the vehicle's gun, 2 its sprayer, 3 the gun of a wagon, 4 a Skyship's rack, 5 another seat of it; on; for 3 also what it points at}. */
    static void trigger(ServerPlayer player, CompoundTag tag) {
        boolean on = tag.getBoolean("on");
        int which = tag.getByte("m");
        if (which == 0) {
            Kits.Kit kit = Kits.of(player);
            if (on) kit.trigger.press();
            else kit.trigger.release();
        } else if (which == 3) {
            WagonGun gun = player.getVehicle() instanceof WagonGun.Seat s ? s.wagonGun(player) : null;
            if (gun != null) gun.trigger(player, tag);
        } else if (which == 4 || which == 5) {
            if (!(player.getVehicle() instanceof Skyship ship)) return;
            if (which == 4) ship.drop(player, on);
            else if (on) ship.move(player);
        } else if (player.getVehicle() instanceof Vehicle v) {
            v.trigger(player, which, on);
        }
    }

    static void tick(ServerPlayer player, Kits.Kit kit) {
        Gun gun = GunItem.of(player.getMainHandItem());
        if (gun != kit.gun) {
            kit.gun = gun;
            kit.trigger.drop();
        }
        if (gun == null) return;
        if (!player.isAlive() || player.isSpectator() || player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND) kit.trigger.drop();
        ServerLevel level = player.serverLevel();
        int shots = kit.trigger.tick(gun.every, GearDamage.pace(level, player));
        for (int i = 0; i < shots; i++) if (!fire(level, player, kit, gun)) return;
        // In a quiet moment it loads itself, so that the first pull of the next fight is a shot
        if (player.tickCount % 10 == 0 && !kit.trigger.wants() && kit.chamber(gun).left <= 0 && !player.hasInfiniteMaterials()) {
            Gun.Load next = load(gun, next(player, gun));
            if (next != null && next.shots() > 1) change(level, player, kit, gun);
        }
        if (kit.hits > 0) {
            GearNet.hit(player, kit.hits, kit.kills);
            kit.hits = kit.kills = 0;
        }
    }

    private static boolean fire(ServerLevel level, ServerPlayer player, Kits.Kit kit, Gun gun) {
        Kits.Chamber c = kit.chamber(gun);
        boolean free = player.hasInfiniteMaterials();
        Gun.Load load = free ? any(player, gun) : c.left > 0 ? gun.load(c.item) : null;
        if (load == null) {
            ItemStack next = next(player, gun);
            load = load(gun, next);
            if (load == null) {
                kit.trigger.dry(16);
                Sounds.GUN_EMPTY.from(player);
                player.displayClientMessage(Txt.of("gun.empty", "Out of ammunition. Takes %s", GunItem.ammo(gun)), true);
                GearNet.hud(player, kit, true);
                return false;
            }
            if (load.shots() > 1) {
                change(level, player, kit, gun);
                return false;
            }
            take(player, next, load, c);
        }
        if (!free) c.left--;
        Vec3 from = player.getEyePosition(), dir = player.getLookAngle();
        float roll = level.random.nextFloat();
        double power = GearDamage.guns(level, player), loud = kit.suit.loud();
        switch (gun) {
            case REPEATER, SCATTER -> {
                // Crouched and still, it shoots straighter
                double spread = gun.spread * (player.isCrouching() ? 0.5 : 1);
                Result r = bolts(level, player, from, dir, gun, load, spread, roll, power);
                kit.hits += r.hits;
                kit.kills += r.kills;
            }
            case LAUNCHER -> {
                Shell s = new Shell(level, player, Shell.Kind.of(load.item(), false), load.damage() * power);
                s.setPos(from.add(dir.scale(0.6)).add(0, -0.15, 0));
                s.shoot(dir.x, dir.y, dir.z, 1.7f, (float) gun.spread);
                level.addFreshEntity(s);
            }
            case LANCE -> kit.hits += flame(level, player, player.getId(), from, dir, gun.range, gun.spread, load.damage() * power, 32);
        }
        sound(gun).butFor(player, level, player.getX(), player.getY(), player.getZ(), 1, pitch(gun, roll));
        GearNet.shot(level, player, player.getId(), gun, 0, load.pellets(), roll, player);
        Din.emit(level, player.blockPosition(), gun.din * loud);
        if (gun != Gun.LANCE || level.getGameTime() % 20 < gun.every) GearNet.hud(player, kit, false);
        return true;
    }

    /** What goes into a gun next: the first thing that fits, the other hand first, then the bag from its first slot on. Empty if there is none. */
    public static ItemStack next(Player player, Gun gun) {
        if (load(gun, player.getOffhandItem()) != null) return player.getOffhandItem();
        for (ItemStack s : player.getInventory().items) if (load(gun, s) != null) return s;
        return ItemStack.EMPTY;
    }

    private static void take(ServerPlayer player, ItemStack s, Gun.Load load, Kits.Chamber c) {
        c.item = load.item();
        c.left = load.shots();
        s.shrink(1);
        player.getInventory().setChanged();
    }

    /** Puts the next clip in, which takes a moment. */
    private static void change(ServerLevel level, ServerPlayer player, Kits.Kit kit, Gun gun) {
        ItemStack next = next(player, gun);
        Gun.Load load = load(gun, next);
        if (load == null) return;
        take(player, next, load, kit.chamber(gun));
        kit.trigger.dry(CHANGE);
        kit.opening = CHANGE;
        Sounds.GUN_LOAD.from(player);
        GearNet.hud(player, kit, true);
    }

    /** In creative nothing is used up: it fires what would come next, or the plainest it takes. */
    private static Gun.Load any(ServerPlayer player, Gun gun) {
        Gun.Load l = load(gun, next(player, gun));
        return l == null ? gun.loads.get(0) : l;
    }

    /** What a stack is worth in a gun, or null. */
    @Nullable
    public static Gun.Load load(Gun gun, ItemStack s) {
        if (s.isEmpty()) return null;
        for (Gun.Load l : gun.loads) if (s.is(ModItems.item("clamorworks:" + l.item()))) return l;
        return null;
    }

    /** Shots in a player's bag for a gun, without the opened clip. */
    static int carried(Player player, Gun gun) {
        long n = 0;
        for (ItemStack s : player.getInventory().items) {
            Gun.Load l = load(gun, s);
            if (l != null) n += (long) l.shots() * s.getCount();
        }
        ItemStack off = player.getOffhandItem();
        Gun.Load l = load(gun, off);
        if (l != null) n += (long) l.shots() * off.getCount();
        return (int) Math.min(99999, n);
    }

    // ------------------------------------------------------------------ bolts

    /**
     * Everything that leaves a barrel at once. The level is asked once for all pellets, and each creature is hurt once with the sum of what hit it.
     */
    static Result bolts(ServerLevel level, @Nullable Entity shooter, Vec3 from, Vec3 dir, Gun gun, Gun.Load load, double spread, float roll, double power) {
        double range = gun.range;
        Vec3 right = right(dir), up = right.cross(dir);
        AABB box = new AABB(from, from.add(dir.scale(range))).inflate(1 + range * Math.tan(Math.toRadians(spread)));
        List<Entity> near = level.getEntities(shooter, box, e -> Targets.fair(shooter, e));
        Map<LivingEntity, Double> dealt = new IdentityHashMap<>();
        Map<BlockPos, Double> nests = new java.util.HashMap<>();
        double[] off = new double[2];
        List<double[]> line = new ArrayList<>();
        for (int i = 0; i < load.pellets(); i++) {
            Gun.stray(i, load.pellets(), spread, roll, off);
            Vec3 way = dir.add(right.scale(Math.tan(Math.toRadians(off[0])))).add(up.scale(Math.tan(Math.toRadians(off[1])))).normalize();
            Vec3 to = from.add(way.scale(range));
            BlockHitResult wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            boolean stopped = wall.getType() != HitResult.Type.MISS;
            if (stopped) to = wall.getLocation();
            line.clear();
            for (int k = 0; k < near.size(); k++) {
                AABB b = near.get(k).getBoundingBox().inflate(KINDNESS);
                if (b.contains(from)) {
                    line.add(new double[]{0, k});
                    continue;
                }
                Optional<Vec3> at = b.clip(from, to);
                if (at.isPresent()) line.add(new double[]{at.get().distanceTo(from), k});
            }
            line.sort(Comparator.comparingDouble(a -> a[0]));
            int through = Math.min(line.size(), 1 + load.pierce());
            for (int n = 0; n < through; n++) {
                double[] h = line.get(n);
                dealt.merge((LivingEntity) near.get((int) h[1]), load.damage() * power * Gun.through(n) * gun.atDistance(h[0]), Double::sum);
            }
            if (!stopped || through > load.pierce()) continue;
            GeodeBlockEntity nest = Targets.nest(level, wall.getBlockPos());
            if (nest != null) nests.merge(nest.getBlockPos(), load.damage() * power * gun.atDistance(to.distanceTo(from)), Double::sum);
        }
        DamageSource source = GearDamage.of(level, GearDamage.BOLT, shooter, shooter);
        int hits = 0, kills = 0;
        for (Map.Entry<LivingEntity, Double> e : dealt.entrySet()) {
            LivingEntity t = e.getKey();
            if (!t.hurt(source, e.getValue().floatValue())) continue;
            hits++;
            if (!t.isAlive()) kills++;
            Bursts.push(t, from, gun == Gun.SCATTER ? 0.35 : 0.08);
        }
        for (Map.Entry<BlockPos, Double> e : nests.entrySet()) {
            GeodeBlockEntity nest = Targets.nest(level, e.getKey());
            if (nest == null) continue;
            nest.hurt(level, e.getValue().floatValue(), shooter instanceof LivingEntity l ? l : null);
            hits++;
        }
        return hits == 0 ? Result.NONE : new Result(hits, kills);
    }

    /** To the right of a way to look. */
    public static Vec3 right(Vec3 dir) {
        Vec3 r = dir.cross(new Vec3(0, 1, 0));
        return r.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : r.normalize();
    }

    // ------------------------------------------------------------------ fire

    /**
     * One lick of flame. Hurts all foes in the cone, and now and then leaves burning oil where it ends. Skarn don't catch fire, but hot oil is hot oil;
     * other creatures do.
     */
    static int flame(ServerLevel level, @Nullable Entity owner, int seed, Vec3 from, Vec3 dir, double range, double half, double damage, int most) {
        DamageSource source = GearDamage.of(level, GearDamage.FLAME, null, owner);
        int n = 0;
        boolean cold = false;
        for (LivingEntity e : Targets.cone(level, from, dir, range, half, most)) {
            if (e.hurt(source, (float) damage)) n++;
            else if (e instanceof SkarnEntity s && s.cinder()) cold = true;
            if (!e.fireImmune()) e.igniteForSeconds(4);
        }
        if (cold && n == 0 && owner instanceof ServerPlayer p) cold(p);
        if ((level.getGameTime() + seed) / 4 % 3 == 0) {
            BlockHitResult end = Targets.sight(level, from, dir, range * (0.55 + 0.4 * level.random.nextDouble()));
            Spill.drop(level, end.getLocation().subtract(dir.scale(0.3)), Spill.Kind.FIRE, 1.6f, 90, damage * 0.5, owner);
        }
        return n;
    }

    /** They are made of what one burns them with. Said now and then, not with every lick. */
    private static void cold(ServerPlayer player) {
        Kits.Kit kit = Kits.of(player);
        long now = player.level().getGameTime();
        if (now - kit.coldTold < 60 && now >= kit.coldTold) return;
        kit.coldTold = now;
        player.displayClientMessage(Txt.of("gun.cinder", "Fire does nothing to Cinder Skarn. Bolts do, and beams twice as much").withStyle(ChatFormatting.YELLOW), true);
    }

    // ------------------------------------------------------------------ sounds: the shooter's client plays them at once, the server to everyone else

    /** As loud as the gun is already: play it at 1. */
    public static Sounds.Sound sound(Gun gun) {
        return switch (gun) {
            case REPEATER -> Sounds.GUN_REPEATER;
            case SCATTER -> Sounds.GUN_SCATTER;
            case LAUNCHER -> Sounds.GUN_LAUNCHER;
            case LANCE -> Sounds.GUN_LANCE;
        };
    }

    /** No two shots quite the same. */
    public static float pitch(Gun gun, float roll) {
        return (gun == Gun.LANCE ? 0.9f : 0.94f) + roll * 0.12f;
    }

    private GunPlay() {}
}
