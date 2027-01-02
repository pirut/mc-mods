package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.choir.SeamWorld;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.gear.Blips;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * What a long gun does, whatever it stands on: looks for a target, loads, turns, fires, and takes orders from spyglass and map. The
 * {@link LongGunBlockEntity} has one, and a car on rails can have one.
 *
 * <p>Whoever has one: call {@link #serve} every tick on the server and {@link #show} every tick on the client; save it with {@link #save} and
 * {@link #load}; send {@link #writeShown} to clients when {@link Mount#stale} is called and read it there with {@link #readShown}. Angles are those of
 * the models, in the world: yaw 0 looks north and grows towards west, pitch grows upwards.
 */
public final class LongGunCore {
    /** What it stands on. */
    public interface Mount {
        /** What the barrel turns on, now. */
        Vec3 pivot();

        /** From there to the mouth, in blocks. */
        default double barrel() {
            return BARREL;
        }

        /** The place the Skarn come for. */
        BlockPos home();

        /** For warnings. */
        Component name();

        /** What the team it belongs to has researched. One that moves about has to say so itself. */
        default TechState research(ServerLevel level) {
            return Teams.research(level, home());
        }

        /** Something that has to be saved is different. */
        void changed();

        /** What the clients show is different: send it. */
        void stale();

        /** It has fired: have every client near it call {@link #recoil}. */
        void fired();
    }

    public static final double POWER = 35, NEAR = 24, REACH = 128;
    public static final int SHELLS = 16;
    /** Ticks of full power to load one shell. */
    private static final int LOAD = 150;
    /** Ticks a nest that turned out to be gone is left alone. */
    private static final long GIVE_UP = 24_000;
    /** A column this thick is worth a shell. */
    private static final int CROWD = 14;
    /** From the pivot to the mouth, in blocks. */
    private static final double BARREL = 3.4;

    /** What it does by itself. */
    private enum Mode { NESTS, ALL, HOLD }

    private final Mount mount;
    private ItemStack shells = ItemStack.EMPTY;
    private double loaded, power;
    private Mode mode = Mode.NESTS;
    /** Where a player pointed, and how many shells it is to have. */
    @Nullable
    private BlockPos order;
    private int orderShells;
    @Nullable
    private Vec3 target;
    /** What the clients know. */
    private boolean ready;
    private double reach = REACH;
    private final Map<BlockPos, Long> duds = new HashMap<>();
    private int age, fired = -1000;
    private float yaw, pitch = 35, yawO, pitchO = 35, wantYaw, wantPitch = 35;

    public LongGunCore(Mount mount) {
        this.mount = mount;
    }

    private double distance(Vec3 to) {
        Vec3 p = mount.pivot();
        return Math.hypot(to.x - p.x, to.z - p.z);
    }

    boolean reaches(BlockPos to) {
        double d = distance(Vec3.atCenterOf(to));
        return d >= NEAR && d <= reach;
    }

    /** A player pointed somewhere: three shells there, before anything else. */
    void order(BlockPos to) {
        order = to.immutable();
        orderShells = 3;
        target = null;
        mount.changed();
    }

    /** Whether it has something to do that takes power. */
    public boolean wants() {
        return !shells.isEmpty() && (loaded < LOAD || target != null);
    }

    // ------------------------------------------------------------------ the server

    /**
     * One tick.
     *
     * @param power 0..1: how much of {@link #POWER} it gets
     * @param still it stands: it only aims and fires then, but loads in any case
     */
    public void serve(ServerLevel level, double power, boolean still) {
        this.power = power;
        age++;
        yawO = yaw;
        pitchO = pitch;
        Orders.know(level, this);
        if (age % 40 == 1) reach = REACH * GearDamage.reach(mount.research(level));
        if (power <= 0.1) {
            tell(false);
            return;
        }
        if (!shells.isEmpty() && loaded < LOAD) {
            loaded = Math.min(LOAD, loaded + power);
            if (loaded >= LOAD) Sounds.LONG_GUN_LOAD.at(level, mount.home());
        }
        if (age % 20 == 0) choose(level);
        tell(loaded >= LOAD);
        if (target == null || !still) return;
        Vec3 d = target.subtract(mount.pivot());
        float yaw = (float) Mth.atan2(-d.x, -d.z) * Mth.RAD_TO_DEG, pitch = (float) Blast.elevation(distance(target));
        if (Math.abs(Mth.wrapDegrees(yaw - wantYaw)) > 0.5f || Math.abs(pitch - wantPitch) > 0.5f) {
            wantYaw = yaw;
            wantPitch = pitch;
            mount.stale();
        }
        if (turn(yaw, pitch, (float) (1.6 * power)) && loaded >= LOAD) fire(level);
    }

    private void tell(boolean now) {
        if (now == ready) return;
        ready = now;
        mount.stale();
    }

    /** Turns one tick's worth; true when it is there. */
    private boolean turn(float toYaw, float toPitch, float speed) {
        yaw = Mth.approachDegrees(yaw, toYaw, speed);
        pitch = Mth.approach(pitch, toPitch, speed * 0.7f);
        return Math.abs(Mth.wrapDegrees(toYaw - yaw)) < 1 && Math.abs(toPitch - pitch) < 1;
    }

    private void choose(ServerLevel level) {
        target = null;
        if (shells.isEmpty()) return;
        if (order != null) {
            if (orderShells > 0 && reaches(order)) {
                target = Vec3.atBottomCenterOf(order);
                return;
            }
            order = null;
        }
        if (mode == Mode.HOLD) return;
        // The giant of the Nether, if he is up: nothing is worth a shell more
        target = SeamWorld.aim(level, mount.pivot(), NEAR, reach);
        if (target != null) return;
        if (mode == Mode.ALL) {
            // A crowd on its way here is more urgent than a nest that sleeps
            target = crowd(level);
            if (target != null) return;
        }
        long now = level.getGameTime();
        BlockPos[] best = {null};
        double[] bestD = {Double.MAX_VALUE};
        Targets.skarn(level, mount.home(), skarn -> skarn.forEachGeode((pos, fill) -> {
            double d = distance(Vec3.atCenterOf(pos));
            if (d >= bestD[0] || !reaches(pos) || duds.getOrDefault(pos, 0L) > now || SeamWorld.shut(level, pos)) return;
            best[0] = pos;
            bestD[0] = d;
        }));
        // And their spires, whichever is nearer
        Targets.skarn(level, mount.home(), skarn -> skarn.forEachSpire((pos, grade) -> {
            double d = distance(Vec3.atCenterOf(pos));
            if (d >= bestD[0] || !reaches(pos) || duds.getOrDefault(pos, 0L) > now) return;
            best[0] = pos;
            bestD[0] = d;
        }));
        if (best[0] != null) target = Vec3.atBottomCenterOf(best[0]);
    }

    /** The thickest column a listening post hears in reach, led by the time the shell takes. */
    @Nullable
    private Vec3 crowd(ServerLevel level) {
        Vec3 from = mount.pivot();
        for (Blips.Column c : ListeningPostBlockEntity.heard(level, mount.home())) {
            if (c.size < CROWD || c.age < 2 || Math.hypot(c.goX, c.goZ) < 0.6) continue;
            double ticks = Blast.flight(Math.hypot(c.x - from.x, c.z - from.z)) / (double) ListeningPostBlockEntity.LOOK;
            int x = Mth.floor(c.x + c.goX * ticks), z = Mth.floor(c.z + c.goZ * ticks);
            BlockPos at = new BlockPos(x, mount.home().getY(), z);
            if (!reaches(at) || !level.isLoaded(at)) continue;
            int y = Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, mount.home().getY());
            // Never on top of friends
            if (level.hasNearbyAlivePlayer(x, y, z, 9)) continue;
            return new Vec3(x + 0.5, y, z + 0.5);
        }
        return null;
    }

    private void fire(ServerLevel level) {
        loaded = 0;
        Works.used(level, shells.getItem(), 1, mount.research(level).team());
        shells.shrink(1);
        if (shells.isEmpty()) Works.alert(level, mount.home(), Works.Alert.NO_AMMO, mount.name(), mount.research(level).team());
        boolean told = order != null && target.distanceToSqr(Vec3.atBottomCenterOf(order)) < 1;
        if (told) orderShells--;
        float y = yaw * Mth.DEG_TO_RAD, p = pitch * Mth.DEG_TO_RAD;
        Vec3 dir = new Vec3(-Mth.sin(y) * Mth.cos(p), Mth.sin(p), -Mth.cos(y) * Mth.cos(p)), mouth = mount.pivot().add(dir.scale(mount.barrel()));
        LongShots.launch(level, this, mount.home(), mouth, target, Blast.flight(distance(target)), 150 * GearDamage.turrets(mount.research(level)));
        mount.fired();
        Sounds.LONG_GUN_FIRE.at(level, mouth.x, mouth.y, mouth.z);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, mouth.x, mouth.y, mouth.z, 14, 0.4, 0.3, 0.4, 0.02);
        Din.emit(level, mount.home(), 14);
        target = null;
        mount.changed();
    }

    /** What the shell found: nothing there any more means not to try again for a while. */
    void landed(ServerLevel level, BlockPos at, boolean nest) {
        if (!nest) duds.put(at.immutable(), level.getGameTime() + GIVE_UP);
    }

    // ------------------------------------------------------------------ for players

    /** The next of: nests, nests and crowds, hold fire. */
    public void nextMode() {
        mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
        target = null;
        order = null;
        mount.changed();
    }

    /** What it is set to fire at, as a number to keep in a plan: 0 is how a new one is. */
    public int mode() {
        return mode.ordinal();
    }

    /** Any number may come. */
    public void mode(int to) {
        Mode next = Mode.values()[to < 0 || to >= Mode.values().length ? 0 : to];
        if (next == mode) return;
        mode = next;
        target = null;
        order = null;
        mount.changed();
    }

    /** What it is set to fire at, in words; any number may come. */
    public static Component does(int mode) {
        return switch (Mode.values()[mode < 0 || mode >= Mode.values().length ? 0 : mode]) {
            case NESTS -> Txt.of("long_gun.nests", "Fires at nests");
            case ALL -> Txt.of("long_gun.all", "Fires at nests and crowds");
            case HOLD -> Txt.of("long_gun.hold", "Holds its fire");
        };
    }

    /** One line that says how it is doing. */
    public Component status() {
        Component does = does(mode.ordinal());
        int n = shells.getCount();
        if (n == 0) return todo(Txt.of("long_gun.empty", "%s. No shells. Put long shells in", does));
        if (power <= 0.1 && wants()) return todo(Txt.of("long_gun.dark", "%s. Needs power", does));
        if (target != null) return Txt.of("long_gun.aims", "%s. Target %s blocks away, %s shells", does, Mth.floor(distance(target)), n);
        return Txt.of("long_gun.waits", "%s, up to %s blocks away. %s shells", does, Mth.floor(reach), n);
    }

    private static Component todo(MutableComponent line) {
        return line.withStyle(ChatFormatting.YELLOW);
    }

    // ------------------------------------------------------------------ shells

    public ItemStack shells() {
        return shells;
    }

    public static boolean takes(ItemStack stack) {
        return stack.is(GearContent.LONG_SHELL.get());
    }

    /** Puts shells in and returns what didn't fit. */
    public ItemStack insert(ItemStack stack, boolean simulate) {
        if (!takes(stack)) return stack;
        int n = Math.min(stack.getCount(), SHELLS - shells.getCount());
        if (n <= 0) return stack;
        if (!simulate) {
            if (shells.isEmpty()) shells = stack.copyWithCount(n);
            else shells.grow(n);
            mount.changed();
        }
        return n == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - n);
    }

    /** All of them, when it is taken apart. */
    public ItemStack empty() {
        ItemStack out = shells;
        shells = ItemStack.EMPTY;
        return out;
    }

    // ------------------------------------------------------------------ the client

    /** Client, every tick: turns as fast as the real one at full power. */
    public void show() {
        age++;
        yawO = yaw;
        pitchO = pitch;
        if (ready || Math.abs(Mth.wrapDegrees(wantYaw - yaw)) > 0.5f) turn(wantYaw, wantPitch, 1.6f);
    }

    /** Client: it has just fired. */
    public void recoil() {
        fired = age;
    }

    /** Client: seconds since it last fired. */
    public float firedSeconds(float partial) {
        return (age - fired + partial) / 20;
    }

    /** Client: a shell is in the barrel. */
    public boolean ready() {
        return ready;
    }

    public float yaw(float partial) {
        return Mth.rotLerp(partial, yawO, yaw);
    }

    public float pitch(float partial) {
        return Mth.lerp(partial, pitchO, pitch);
    }

    /** Where it points to begin with, or after what it stands on has turned. */
    public void face(float yaw, float pitch) {
        this.yaw = yawO = wantYaw = yaw;
        this.pitch = pitchO = wantPitch = pitch;
    }

    public void writeShown(CompoundTag tag) {
        tag.putBoolean("ready", ready);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        tag.putFloat("wantYaw", target == null ? yaw : wantYaw);
        tag.putFloat("wantPitch", target == null ? pitch : wantPitch);
    }

    public void readShown(CompoundTag tag) {
        // A client that is already turning its own copy keeps it, unless it has drifted far off
        if (age == 0 || Math.abs(Mth.wrapDegrees(tag.getFloat("yaw") - yaw)) >= 40) face(tag.getFloat("yaw"), tag.getFloat("pitch"));
        ready = tag.getBoolean("ready");
        wantYaw = tag.getFloat("wantYaw");
        wantPitch = tag.getFloat("wantPitch");
    }

    // ------------------------------------------------------------------ saving

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        if (!shells.isEmpty()) tag.put("shells", shells.save(registries));
        tag.putDouble("loaded", loaded);
        tag.putInt("mode", mode.ordinal());
        if (order == null) return;
        Spot.put(tag, "order", order);
        tag.putInt("orderShells", orderShells);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("yaw")) face(tag.getFloat("yaw"), tag.getFloat("pitch"));
        shells = tag.contains("shells") ? ItemStack.parseOptional(registries, tag.getCompound("shells")) : ItemStack.EMPTY;
        loaded = tag.getDouble("loaded");
        mode = Mode.values()[Math.floorMod(tag.getInt("mode"), Mode.values().length)];
        order = tag.contains("order") ? Spot.get(tag, "order") : null;
        orderShells = tag.getInt("orderShells");
    }
}
