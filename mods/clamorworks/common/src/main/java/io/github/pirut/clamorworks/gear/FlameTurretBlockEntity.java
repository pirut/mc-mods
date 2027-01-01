package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Works;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Burns whatever stands in front of it, all at once, on oil from a pipe. Short of reach, and worth ten others in a crush. */
public final class FlameTurretBlockEntity extends DefenceBlockEntity {
    public static final int TANK = 320;
    public static final double RANGE = 11.5, HALF = 17;
    /** Oil and damage of one lick, one every four ticks; how many it can hurt at once. */
    private static final int OIL = 5, MOST = 40;
    private static final double DAMAGE = 5.5;
    /** Oils it burns, the best first, with how hot they burn. Names of ones that don't exist are skipped. */
    private static final String[] OILS = {"light", "crude", "heavy"};
    private static final double[] HEAT = {1.35, 1, 0.8};

    private int oil;
    @Nullable
    private Fluid kind;
    private boolean firing;
    @Nullable
    private LivingEntity foe;
    private int foeId = -1, shownOil;
    private double bonus = 1;
    /** There are only such about as it can't hurt. */
    private boolean cinders;

    // Client
    private float flare, flareO;

    public FlameTurretBlockEntity(BlockPos pos, BlockState state) {
        super(GearContent.FLAME_TURRET_ENTITY.get(), pos, state);
    }

    public Vec3 pivot() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 25 / 16.0, worldPosition.getZ() + 0.5);
    }

    /** Where the fire leaves it. */
    public Vec3 mouth() {
        return pivot().add(way());
    }

    /** Which way it points. */
    public Vec3 way() {
        float y = yaw * Mth.DEG_TO_RAD, p = pitch * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(y) * Mth.cos(p), Mth.sin(p), -Mth.cos(y) * Mth.cos(p));
    }

    @Override
    protected void serve(ServerLevel level) {
        if (age % 10 == 1) drink(level);
        if (age % 40 == 1) bonus = GearDamage.turrets(Teams.research(this));
        if (age % 6 == 0) look(level);
        boolean on = foe != null && foe.isAlive() && turnTo(pivot(), Targets.middle(foe), 11, 9) && oil >= OIL && allowed();
        if (on != firing) {
            firing = on;
            markStale();
        }
        if (!firing || age % 4 != 0) return;
        oil -= OIL;
        if (kind != null) Works.used(level, kind, OIL, Teams.team(this));
        setChanged();
        double heat = heat();
        GunPlay.flame(level, null, worldPosition.hashCode(), pivot().add(way().scale(0.9)), way(), RANGE, HALF, DAMAGE * heat * bonus, MOST);
        if (age % 20 == 0) Din.emit(level, worldPosition, 1.4);
    }

    private double heat() {
        for (int i = 0; i < OILS.length; i++) if (kind != null && kind.id().equals(OILS[i])) return HEAT[i];
        return 1;
    }

    private void drink(ServerLevel level) {
        if (oil <= TANK - 20) {
            FluidGrid grid = FluidGrid.of(level);
            for (String id : OILS) {
                Fluid f = Fluid.byId(id);
                // One kind at a time, until it is as good as dry
                if (f == null || kind != null && kind != f && oil > OIL * 4) continue;
                int got = grid.pull(worldPosition, f, TANK - oil);
                if (got <= 0) continue;
                oil += got;
                kind = f;
                setChanged();
                break;
            }
        }
        if (Math.abs(oil - shownOil) > TANK / 16) markStale();
    }

    /** Looks from just outside its own blocks, which would hide everything from it. */
    private static boolean sees(ServerLevel level, Vec3 from, LivingEntity e) {
        Vec3 to = Targets.middle(e), way = to.subtract(from);
        double d = way.length();
        return d < 1.5 || Targets.clear(level, from.add(way.scale(1.2 / d)), to);
    }

    private static boolean burns(LivingEntity e) {
        return !(e instanceof SkarnEntity s && s.cinder());
    }

    private void look(ServerLevel level) {
        Vec3 from = pivot();
        LivingEntity t = foe;
        if (t == null || !t.isAlive() || t.level() != level || Targets.gap(from, t.getBoundingBox()) > RANGE - 0.5 || !sees(level, from, t)) {
            t = oil < OIL || !allowed() ? null : Targets.nearest(level, from, RANGE - 0.5, e -> burns(e) && sees(level, from, e));
        }
        // Nobody it could hurt, but some it can't: it says why it stands still
        if (age % 30 == 0) cinders = t == null && Targets.nearest(level, from, RANGE, e -> !burns(e)) != null;
        if (oil < OIL && age % 60 == 0 && Targets.nearest(level, from, RANGE, FlameTurretBlockEntity::burns) != null) {
            Works.alert(level, worldPosition, Works.Alert.NO_AMMO, getBlockState().getBlock().getName());
        }
        if (t == foe) return;
        foe = t;
        foeId = t == null ? -1 : t.getId();
        markStale();
    }

    @Override
    public Component status() {
        if (oil < OIL) return todo(Txt.of("flame_turret.dry", "No oil. Lead a pipe to it"));
        if (cinders) return todo(Txt.of("flame_turret.cinders", "Cinder Skarn don't burn. Crossbow and beam turrets hurt them"));
        if (firing) return Txt.of("flame_turret.firing", "Burning, %s%% oil left", oil * 100 / TANK);
        return Txt.of("flame_turret.ready", "Ready: %s%% full of %s", oil * 100 / TANK, kind == null ? "" : Status.fluid(kind));
    }

    @Override
    public int comparator() {
        return oil <= 0 ? 0 : 1 + oil * 14 / TANK;
    }

    @Override
    public void writeSignals(Out out) {
        if (kind != null) out.fluid(kind, oil);
        out.add(Sig.WORKING, firing ? 1 : 0);
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void show(Level level) {
        flareO = flare;
        flare = Mth.approach(flare, firing ? 1 : 0, firing ? 0.25f : 0.15f);
        Entity t = foeId < 0 ? null : level.getEntity(foeId);
        if (t != null) turnTo(pivot(), Targets.middle(t), 11, 9);
        else pitch = Mth.approach(pitch, 0, 2);
        if (firing) Hum.block(level, worldPosition, Sounds.TURRET_FLAME, 1, 1);
        if (firing && t != null) Flames.jet(level, mouth(), way(), RANGE, HALF, 5);
    }

    /** Client: 0..1, how far the fire is up. */
    public float flare(float partial) {
        return Mth.lerp(partial, flareO, flare);
    }

    /** Client: 0..1, how full it is. */
    public float fill() {
        return Mth.clamp(oil / (float) TANK, 0, 1);
    }

    @Nullable
    public Fluid kind() {
        return kind;
    }

    @Override
    protected void writeShown(CompoundTag tag) {
        shownOil = oil;
        tag.putBoolean("firing", firing);
        tag.putInt("foe", foeId);
        writeOil(tag);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        firing = tag.getBoolean("firing");
        foeId = tag.getInt("foe");
    }

    private void writeOil(CompoundTag tag) {
        tag.putInt("oil", oil);
        if (kind != null) tag.putString("kind", kind.id());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeOil(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        oil = Mth.clamp(tag.getInt("oil"), 0, TANK);
        kind = tag.contains("kind") ? Fluid.byId(tag.getString("kind")) : null;
    }
}
