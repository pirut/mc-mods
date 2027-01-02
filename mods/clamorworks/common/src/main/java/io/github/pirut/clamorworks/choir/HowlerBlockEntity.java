package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.choir.Howl;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * A turret that is loaded with noise. It fills itself out of what the works round it make, the faster the louder they are, and once it is full it
 * shouts all of that back at a pack of Skarn: the small ones break, the others fall over, stones in the air burst. Against a big one alone it does little.
 */
public final class HowlerBlockEntity extends DefenceBlockEntity implements PowerNode {
    private static final int SHOUT = 1;
    private static final float TURN = 9;

    private final Shout shout = new Shout();
    /** How full it is, 0..1. */
    private double breath;
    private double power, loud, bonus;
    private Shout.Crowd crowd = Shout.Crowd.NOBODY;
    /** Ticks there has been anybody at all in front of it. */
    private int waited;
    private int shownBreath, shouts;
    private float wantYaw, wantPitch;
    private boolean aims;

    // Client
    private int shouted = -1000;
    private float fill, fillO;
    private boolean drinks;
    /** 0..1: how fast it fills, of the fastest. */
    private float pace;

    public HowlerBlockEntity(BlockPos pos, BlockState state) {
        super(ChoirContent.HOWLER_ENTITY.get(), pos, state);
        // Away from who sets it down
        wantYaw = yaw = Mth.wrapDegrees(yaw + 180);
    }

    public Vec3 pivot() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 23 / 16.0, worldPosition.getZ() + 0.5);
    }

    /** Which way it points. */
    public Vec3 way() {
        float y = yaw * Mth.DEG_TO_RAD, p = pitch * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(y) * Mth.cos(p), Mth.sin(p), -Mth.cos(y) * Mth.cos(p));
    }

    // ------------------------------------------------------------------ power

    @Override
    public double demand() {
        return allowed() && (breath < 1 || waited > 0) ? Howl.POWER : 0;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        power = satisfaction;
    }

    // ------------------------------------------------------------------ the server

    @Override
    protected void serve(ServerLevel level) {
        shout.tick();
        boolean on = allowed();
        if (age % 20 == 1) {
            loud = Din.at(level, worldPosition);
            bonus = Math.max(0, Teams.research(this).bonus(NetherBook.HOWL));
            if (on && breath < 1 && power > 0) drink(level);
        }
        if (on && breath < 1) {
            breath = Math.min(1, breath + Howl.draws(loud, power));
            if (breath >= 1) Sounds.HOWL_FULL.at(level, worldPosition);
            if (age % 20 == 0) setChanged();
        }
        if (Math.round(breath * 20) != shownBreath) markStale();
        // An empty one needn't look: that is the dear part
        if (!on || breath < 0.7) {
            crowd = Shout.Crowd.NOBODY;
        } else if (age % (crowd.any() ? 5 : 12) == 0) {
            crowd = Shout.listen(level, pivot(), Howl.RANGE);
        }
        waited = crowd.bodies() > 0 ? waited + 1 : 0;
        if (!crowd.any()) {
            aims(false);
            return;
        }
        float toYaw = Mth.wrapDegrees((float) (-90 - crowd.aim())), toPitch = (float) crowd.pitch();
        if (!aims || Math.abs(Mth.wrapDegrees(toYaw - wantYaw)) > 4 || Math.abs(toPitch - wantPitch) > 4) {
            wantYaw = toYaw;
            wantPitch = toPitch;
            markStale();
        }
        aims(true);
        if (power <= 0.1 || !turnTo(wantYaw, wantPitch, TURN, 6)) return;
        if (breath >= 1 && Howl.worth(crowd.bodies(), crowd.shards(), crowd.nearest(), waited)) shout(level);
    }

    private void aims(boolean now) {
        if (aims == now) return;
        aims = now;
        markStale();
    }

    /** What it takes in a second. It may be less than it wants: then the land is that much quieter all the same. */
    private void drink(ServerLevel level) {
        double want = Howl.draws(loud, power) * 20 * Howl.DRINKS;
        if (want > 0) Din.swallow(level, worldPosition, 0, want);
    }

    private void shout(ServerLevel level) {
        breath = 0;
        shouts++;
        waited = 0;
        crowd = Shout.Crowd.NOBODY;
        shout.out(level, pivot(), way(), Howl.RANGE, bonus);
        level.blockEvent(worldPosition, getBlockState().getBlock(), SHOUT, 0);
        Sounds.HOWL_SHOUT.at(level, worldPosition);
        Din.emit(level, worldPosition, Howl.SHOUTS);
        setChanged();
        markStale();
    }

    /** As if it had listened to loud works all day: for the demo. */
    public void fill() {
        breath = 1;
        markStale();
    }

    // ------------------------------------------------------------------ for players and cables

    @Override
    public Component status() {
        int full = Mth.floor(breath * 100);
        if (breath >= 1) return power <= 0.1 && waited > 0 ? todo(Txt.of("howler.dark", "Full, but it needs power to turn")) : Txt.of("howler.full", "Full. Waits for a pack of Skarn");
        if (level != null && Deafened.at(level, worldPosition)) return todo(Txt.of("howler.deaf", "%s%% full. Deafened by a roar, for some seconds", full));
        if (!allowed()) return Txt.of("howler.held", "%s%% full. Held by its signal cable", full);
        if (power <= 0.1) return todo(Txt.of("howler.no_power", "%s%% full. Needs power to listen", full));
        if (loud < Howl.LEAST) return todo(Txt.of("howler.quiet", "%s%% full. Too quiet here: noise %s, and it needs %s", full, Mth.floor(loud), Mth.ceil(Howl.LEAST)));
        return Txt.of("howler.fills", "%s%% full. Full in %s seconds at this noise", full, Mth.ceil((1 - breath) * Howl.seconds(loud) / power));
    }

    @Override
    public int comparator() {
        return breath <= 0 ? 0 : 1 + Mth.floor(breath * 14);
    }

    @Override
    public void writeSignals(Out out) {
        out.add(Sig.FULL, Mth.floor(breath * 100));
        out.add(Sig.NOISE, Mth.floor(loud));
    }

    public double breath() {
        return breath;
    }

    /** How often it has shouted since its land was loaded. */
    public int shouts() {
        return shouts;
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void show(Level level) {
        fillO = fill;
        fill = Mth.approach(fill, (float) breath, seconds(0) - shouted / 20f < 0.5f ? 0.4f : 0.02f);
        if (aims) turnTo(wantYaw, wantPitch, TURN, 6);
        else pitch = Mth.approach(pitch, 0, 2);
        // The faster it fills, the higher the draught
        if (drinks) Hum.block(level, worldPosition, Sounds.HOWL_DRINK, 0.7f + 0.8f * pace, 0.4f + 0.6f * pace);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != SHOUT) return super.triggerEvent(id, param);
        shouted = age;
        breath = 0;
        return true;
    }

    /** Client: seconds since it last shouted. */
    public float shoutSeconds(float partial) {
        return (age - shouted + partial) / 20;
    }

    /** Client: 0..1, how full it looks. */
    public float fill(float partial) {
        return Mth.lerp(partial, fillO, fill);
    }

    /** Client: it hears something and has room for it. */
    public boolean drinks() {
        return drinks;
    }

    @Override
    protected void writeShown(CompoundTag tag) {
        shownBreath = (int) Math.round(breath * 20);
        tag.putFloat("breath", (float) breath);
        if (breath < 1 && power > 0.1 && loud >= Howl.LEAST) tag.putFloat("pace", (float) (Howl.FASTEST / Howl.seconds(loud)));
        if (!aims) return;
        tag.putFloat("wantYaw", wantYaw);
        tag.putFloat("wantPitch", wantPitch);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        breath = Mth.clamp(tag.getFloat("breath"), 0, 1);
        drinks = tag.contains("pace");
        pace = Mth.clamp(tag.getFloat("pace"), 0, 1);
        aims = tag.contains("wantYaw");
        if (!aims) return;
        wantYaw = tag.getFloat("wantYaw");
        wantPitch = tag.getFloat("wantPitch");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("store", breath);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("store")) breath = Mth.clamp(tag.getDouble("store"), 0, 1);
    }
}
