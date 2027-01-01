package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.PowerNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One eye of light: near silent, never runs out, and burns hotter the longer it stays on one target. Wants power. */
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
    private float glow, glowO;

    public LensTurretBlockEntity(BlockPos pos, BlockState state) {
        super(SkarnContent.LENS_TURRET_ENTITY.get(), pos, state);
    }

    @Override
    public double range() {
        return 18;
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
            if (burn) level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1, 1.5f);
        }
        if (!burn) {
            heat = Math.max(0, heat - 0.03f);
            return;
        }
        heat = (float) Math.min(1, heat + power / WARM_UP);
        long now = level.getGameTime();
        if (now % PULSE == 0) damage(level, (COOL + (HOT - COOL) * heat) * power);
        if (now % 40 == 0) level.playSound(null, worldPosition, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.8f, 1.2f + heat * 0.6f);
    }

    /** A new target starts cooler, not cold. */
    @Override
    protected void retargeted() {
        heat *= 0.4f;
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void animate(Level level) {
        age++;
        glowO = glow;
        boolean burning = firing && hasTarget();
        glow = Mth.approach(glow, burning ? 1 : 0, burning ? 0.25f : 0.12f);
        heat = Mth.clamp(heat + (burning ? 1f / WARM_UP : -0.03f), 0, 1);
        Vec3 aim = burning ? aim(1) : null;
        // A wisp now and then where it burns; the beam itself says the rest
        if (aim != null && level.random.nextFloat() < 0.15f) level.addParticle(ParticleTypes.SMOKE, aim.x, aim.y, aim.z, 0, 0.03, 0);
    }

    /** Client: 0..1, how far the beam is up. */
    public float glow(float partialTick) {
        return Mth.lerp(partialTick, glowO, glow);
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
