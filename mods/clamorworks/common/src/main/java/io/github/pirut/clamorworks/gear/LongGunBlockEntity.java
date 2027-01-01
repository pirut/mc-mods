package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.gear.Blips;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.Works;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Drops heavy shells on nests far away: by itself on what is in reach, or where a player points. Shells come by arm or by hand, and it
 * takes power to load and turn. Whoever lives in a nest it hits comes to see where that came from.
 */
public final class LongGunBlockEntity extends DefenceBlockEntity implements ItemPort, PowerNode {
    public static final double POWER = 35, NEAR = 24, REACH = 128;
    public static final int SHELLS = 16;
    /** Ticks of full power to load one shell. */
    private static final int LOAD = 150;
    private static final int FIRE = 1;
    /** Ticks a nest that turned out to be gone is left alone. */
    private static final long GIVE_UP = 24_000;
    /** A column this thick is worth a shell. */
    private static final int CROWD = 14;

    /** What it does by itself. */
    enum Mode { NESTS, ALL, HOLD }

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

    // Client
    private int fired = -1000;
    private float wantYaw, wantPitch = 35;

    public LongGunBlockEntity(BlockPos pos, BlockState state) {
        super(GearContent.LONG_GUN_ENTITY.get(), pos, state);
        pitch = 35;
    }

    /** What the barrel turns on. */
    public Vec3 pivot() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 26 / 16.0, worldPosition.getZ() + 0.5);
    }

    private double distance(Vec3 to) {
        return Math.hypot(to.x - worldPosition.getX() - 0.5, to.z - worldPosition.getZ() - 0.5);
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
        setChanged();
    }

    private boolean wants() {
        return !shells.isEmpty() && (loaded < LOAD || target != null);
    }

    @Override
    public double demand() {
        return wants() && allowed() ? POWER : 0;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        power = satisfaction;
    }

    @Override
    protected void serve(ServerLevel level) {
        Orders.know(level, this);
        if (age % 40 == 1) reach = REACH * GearDamage.reach(level);
        boolean on = power > 0.1 && allowed();
        if (!on) {
            tell(false);
            return;
        }
        if (!shells.isEmpty() && loaded < LOAD) {
            loaded = Math.min(LOAD, loaded + power);
            if (loaded >= LOAD) level.playSound(null, worldPosition, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.2f, 0.5f);
        }
        if (age % 20 == 0) choose(level);
        tell(loaded >= LOAD);
        if (target == null) return;
        Vec3 d = target.subtract(pivot());
        float yaw = (float) Mth.atan2(-d.x, -d.z) * Mth.RAD_TO_DEG, pitch = (float) Blast.elevation(distance(target));
        if (Math.abs(Mth.wrapDegrees(yaw - wantYaw)) > 0.5f || Math.abs(pitch - wantPitch) > 0.5f) {
            wantYaw = yaw;
            wantPitch = pitch;
            markStale();
        }
        if (turnTo(yaw, pitch, (float) (1.6 * power), 1) && loaded >= LOAD) fire(level);
    }

    private void tell(boolean now) {
        if (now == ready) return;
        ready = now;
        markStale();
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
        long now = level.getGameTime();
        BlockPos[] best = {null};
        double[] bestD = {Double.MAX_VALUE};
        SkarnWorld.of(level).forEachGeode((pos, fill) -> {
            double d = distance(Vec3.atCenterOf(pos));
            if (d >= bestD[0] || !reaches(pos) || duds.getOrDefault(pos, 0L) > now) return;
            best[0] = pos;
            bestD[0] = d;
        });
        if (mode == Mode.ALL) {
            // A crowd on its way here is more urgent than a nest that sleeps
            Vec3 crowd = crowd(level);
            if (crowd != null) {
                target = crowd;
                return;
            }
        }
        if (best[0] != null) target = Vec3.atBottomCenterOf(best[0]);
    }

    /** The thickest column a listening post hears in reach, led by the time the shell takes. */
    @Nullable
    private Vec3 crowd(ServerLevel level) {
        for (Blips.Column c : ListeningPostBlockEntity.heard(level)) {
            if (c.size < CROWD || c.age < 2 || Math.hypot(c.goX, c.goZ) < 0.6) continue;
            double ticks = Blast.flight(Math.hypot(c.x - worldPosition.getX(), c.z - worldPosition.getZ())) / (double) ListeningPostBlockEntity.LOOK;
            int x = Mth.floor(c.x + c.goX * ticks), z = Mth.floor(c.z + c.goZ * ticks);
            BlockPos at = new BlockPos(x, worldPosition.getY(), z);
            if (!reaches(at) || !level.isLoaded(at)) continue;
            // Never on top of friends
            if (level.hasNearbyAlivePlayer(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z, 9)) continue;
            return new Vec3(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z + 0.5);
        }
        return null;
    }

    private void fire(ServerLevel level) {
        loaded = 0;
        Works.used(level, shells.getItem(), 1);
        shells.shrink(1);
        if (shells.isEmpty()) Works.alert(level, worldPosition, Works.Alert.NO_AMMO, getBlockState().getBlock().getName());
        boolean told = order != null && target.distanceToSqr(Vec3.atBottomCenterOf(order)) < 1;
        if (told) orderShells--;
        float y = yaw * Mth.DEG_TO_RAD, p = pitch * Mth.DEG_TO_RAD;
        Vec3 dir = new Vec3(-Mth.sin(y) * Mth.cos(p), Mth.sin(p), -Mth.cos(y) * Mth.cos(p)), mouth = pivot().add(dir.scale(3.4));
        int ticks = Blast.flight(distance(target));
        LongShots.launch(level, worldPosition, mouth, target, ticks, 150 * GearDamage.turrets(level));
        level.blockEvent(worldPosition, getBlockState().getBlock(), FIRE, 0);
        level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 6, 0.55f);
        level.sendParticles(ParticleTypes.EXPLOSION, mouth.x, mouth.y, mouth.z, 2, 0.3, 0.3, 0.3, 0);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, mouth.x, mouth.y, mouth.z, 14, 0.4, 0.3, 0.4, 0.02);
        Din.emit(level, worldPosition, 14);
        target = null;
        setChanged();
    }

    /** What the shell found: nothing there any more means not to try again for a while. */
    void landed(ServerLevel level, BlockPos at, boolean nest) {
        if (!nest) duds.put(at.immutable(), level.getGameTime() + GIVE_UP);
    }

    // ------------------------------------------------------------------ for players

    @Override
    void touched(Player player) {
        if (!player.isSecondaryUseActive()) return;
        mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
        target = null;
        order = null;
        setChanged();
    }

    @Override
    public Component status() {
        Component does = switch (mode) {
            case NESTS -> Txt.of("long_gun.nests", "Fires at nests");
            case ALL -> Txt.of("long_gun.all", "Fires at nests and crowds");
            case HOLD -> Txt.of("long_gun.hold", "Holds its fire");
        };
        int n = shells.getCount();
        if (n == 0) return todo(Txt.of("long_gun.empty", "%s. No shells. Put long shells in", does));
        if (power <= 0.1 && wants()) return todo(Txt.of("long_gun.dark", "%s. Needs power", does));
        if (target != null) return Txt.of("long_gun.aims", "%s. Target %s blocks away, %s shells", does, Mth.floor(distance(target)), n);
        return Txt.of("long_gun.waits", "%s, up to %s blocks away. %s shells", does, Mth.floor(reach), n);
    }

    boolean empty() {
        return shells.isEmpty();
    }

    @Override
    public int comparator() {
        return shells.isEmpty() ? 0 : 1 + shells.getCount() * 14 / SHELLS;
    }

    @Override
    public void writeSignals(Out out) {
        out.item(shells);
        out.add(Sig.SHOTS, shells.getCount());
    }

    @Override
    public boolean takes(ItemStack stack) {
        return stack.is(GearContent.LONG_SHELL.get());
    }

    @Override
    void loadFrom(Player player, ItemStack held) {
        ItemStack left = insert(held, 0, 0, false);
        int took = held.getCount() - left.getCount();
        if (took > 0) {
            held.consume(took, player);
            if (level != null) level.playSound(null, worldPosition, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.9f, 0.7f);
        }
        player.displayClientMessage(status(), true);
    }

    @Override
    void dropAll() {
        if (level != null) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, shells);
        shells = ItemStack.EMPTY;
    }

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        if (!takes(stack)) return stack;
        int n = Math.min(stack.getCount(), SHELLS - shells.getCount());
        if (n <= 0) return stack;
        if (!simulate) {
            if (shells.isEmpty()) shells = stack.copyWithCount(n);
            else shells.grow(n);
            setChanged();
        }
        return n == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - n);
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void show(Level level) {
        // As fast as the real one at full power
        if (ready || Math.abs(Mth.wrapDegrees(wantYaw - yaw)) > 0.5f) turnTo(wantYaw, wantPitch, 1.6f, 1);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != FIRE) return super.triggerEvent(id, param);
        fired = age;
        return true;
    }

    /** Client: seconds since it last fired. */
    public float firedSeconds(float partial) {
        return (age - fired + partial) / 20;
    }

    /** Client: a shell is in the barrel. */
    public boolean ready() {
        return ready;
    }

    @Override
    protected void writeShown(CompoundTag tag) {
        tag.putBoolean("ready", ready);
        tag.putFloat("wantYaw", target == null ? yaw : wantYaw);
        tag.putFloat("wantPitch", target == null ? pitch : wantPitch);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        ready = tag.getBoolean("ready");
        wantYaw = tag.getFloat("wantYaw");
        wantPitch = tag.getFloat("wantPitch");
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!shells.isEmpty()) tag.put("shells", shells.save(registries));
        tag.putDouble("loaded", loaded);
        tag.putInt("mode", mode.ordinal());
        if (order != null) {
            tag.putLong("order", order.asLong());
            tag.putInt("orderShells", orderShells);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.getBoolean("shown")) return;
        shells = tag.contains("shells") ? ItemStack.parseOptional(registries, tag.getCompound("shells")) : ItemStack.EMPTY;
        loaded = tag.getDouble("loaded");
        mode = Mode.values()[Math.floorMod(tag.getInt("mode"), Mode.values().length)];
        order = tag.contains("order") ? BlockPos.of(tag.getLong("order")) : null;
        orderShells = tag.getInt("orderShells");
    }
}
