package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One eye of light: near silent, never runs out, burns hotter the longer it shines, and goes through everything in its line. Wants power. */
public class LensTurretBlockEntity extends TurretBlockEntity implements PowerNode {
    public static final double POWER = 20;
    /** Ticks on one target until the beam is as hot as it gets. */
    private static final int WARM_UP = 90;
    private static final int PULSE = 4;
    private static final double COOL = 1, HOT = 5;

    private double power;
    private boolean firing;
    /** 0..1. The client keeps its own. */
    private float heat;

    // Client
    private int age;
    private float glow, glowO, beam;

    public LensTurretBlockEntity(BlockPos pos, BlockState state) {
        super(SkarnContent.LENS_TURRET_ENTITY.get(), pos, state);
    }

    @Override
    public double range() {
        return 22;
    }

    @Override
    public double pivotHeight() {
        return 23.2 / 16;
    }

    /** Without power it still follows its target, which shows the player what is missing. */
    @Override
    protected boolean able() {
        return true;
    }

    @Override
    public Component status() {
        if (power <= 0.05 && hasTarget()) return Txt.of("turret.dark", "No power");
        return firing ? Txt.of("turret.burning", "Burning, %s of 100 hot", Math.round(heat * 100)) : Txt.of("turret.waiting", "Waiting for Skarn");
    }

    @Override
    public double demand() {
        return hasTarget() ? POWER : 0;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        power = satisfaction;
    }

    @Override
    protected void work(ServerLevel level, boolean onTarget) {
        boolean burn = onTarget && power > 0.05;
        if (burn != firing) {
            firing = burn;
            markStale();
            if (burn) Sounds.TURRET_BEAM_START.at(level, worldPosition);
        }
        if (!burn) {
            heat = Math.max(0, heat - 0.03f);
            return;
        }
        heat = (float) Math.min(1, heat + power / WARM_UP);
        long now = level.getGameTime();
        if (now % PULSE == 0) pierce(level, (COOL + (HOT - COOL) * heat) * power);
    }

    private static final SkarnEntity[] IN_LINE = new SkarnEntity[600];

    /** Burns everyone who stands in the light, and the Cinder Skarn twice as much: what is baked so hard bursts. */
    private void pierce(ServerLevel level, double amount) {
        SkarnEntity first = creature();
        if (first == null) {
            damage(level, amount);
            return;
        }
        Vec3 from = pivot(), end = beamEnd(level, aim(1)), way = end.subtract(from);
        double long2 = Math.max(0.01, way.lengthSqr()), half = Math.sqrt(long2) / 2;
        int n = SkarnWorld.near(level, from.x + way.x / 2, from.z + way.z / 2, half + 1, IN_LINE);
        float dealt = raised(level, amount);
        for (int i = 0; i < n; i++) {
            SkarnEntity e = IN_LINE[i];
            IN_LINE[i] = null;
            Vec3 at = e.position().add(0, e.getBbHeight() * 0.5, 0), d = at.subtract(from);
            double along = Mth.clamp(d.dot(way) / long2, 0, 1), miss = d.subtract(way.scale(along)).length();
            if (miss <= Math.max(e.getBbWidth(), e.getBbHeight()) * 0.5 + 0.15) shoot(level, e, e.cinder() ? 2 * dealt : dealt);
        }
    }

    @Override
    protected double moreDamage() {
        return Teams.research(this).bonus(NetherBook.BEAM);
    }

    /** A new target takes little of the heat away: in a crowd there is always a new one. */
    @Override
    protected void retargeted() {
        heat *= 0.9f;
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void animate(Level level) {
        age++;
        glowO = glow;
        boolean burning = firing && hasTarget();
        glow = Mth.approach(glow, burning ? 1 : 0, burning ? 0.25f : 0.12f);
        heat = Mth.clamp(heat + (burning ? 1f / WARM_UP : -0.03f), 0, 1);
        if (burning) Hum.block(level, worldPosition, Sounds.TURRET_BEAM, 0.85f + 0.4f * heat, 0.6f + 0.4f * heat);
        Vec3 aim = burning ? aim(1) : null;
        // A wisp now and then where it burns; the beam itself says the rest
        if (aim != null) beam = (float) beamEnd(level, aim).distanceTo(pivot());
        if (aim != null && level.random.nextFloat() < 0.15f) level.addParticle(ParticleTypes.SMOKE, aim.x, aim.y, aim.z, 0, 0.03, 0);
    }

    /** Client: 0..1, how far the beam is up. */
    public float glow(float partialTick) {
        return Mth.lerp(partialTick, glowO, glow);
    }

    /** Client: how far the beam goes, in blocks from the pivot. */
    public float beamLength() {
        return beam;
    }

    /** Client: 0..1, how hot the beam is. */
    public float heat() {
        return heat;
    }

    public float seconds(float partialTick) {
        return (age + partialTick) / 20f;
    }

    @Override
    protected void writeShown(CompoundTag tag) {
        tag.putBoolean("firing", firing);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        firing = tag.getBoolean("firing");
    }
}
