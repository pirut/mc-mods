package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.Vehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/** The engine of a vehicle: the rumble of a mine cart, slower and lower the heavier it is, and higher the faster it goes. */
final class EngineSound extends AbstractTickableSoundInstance {
    /** Ticks it stays ready after the engine has stopped. */
    private static final int LINGERS = 60;

    private final Vehicle v;
    private int still;

    private EngineSound(Vehicle v) {
        super(SoundEvents.MINECART_RIDING, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.v = v;
        looping = true;
        delay = 0;
        volume = 0;
        pitch = low();
        x = v.getX();
        y = v.getY();
        z = v.getZ();
    }

    /** From every vehicle that runs, every client tick. */
    static void hear(Vehicle v) {
        if (v.engine instanceof EngineSound s && !s.isStopped()) return;
        EngineSound s = new EngineSound(v);
        v.engine = s;
        Minecraft.getInstance().getSoundManager().play(s);
    }

    private float low() {
        return v.rig == Rig.BUGGY ? 0.6f : v.rig == Rig.CRAWLER ? 0.5f : 0.55f;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        boolean runs = v.running();
        still = runs ? 0 : still + 1;
        if (v.isRemoved() || still > LINGERS) {
            v.engine = null;
            stop();
            return;
        }
        x = v.getX();
        y = v.getY();
        z = v.getZ();
        float fast = (float) Math.min(1, v.speed() / 20 / v.rig.top);
        float loud = v.rig == Rig.BUGGY ? 0.18f + 0.4f * fast : v.rig == Rig.CRAWLER ? 0.3f + 0.45f * fast : 0.15f + 0.15f * fast;
        volume = Mth.lerp(0.2f, volume, runs ? loud : 0);
        pitch = Mth.lerp(0.15f, pitch, low() + (v.rig == Rig.BUGGY ? 0.8f : 0.35f) * fast);
    }
}
