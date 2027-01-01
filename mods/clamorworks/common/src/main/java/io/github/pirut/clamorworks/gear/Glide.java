package io.github.pirut.clamorworks.gear;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/** An entity that is no creature, and that other players' clients see glide from one place they are told to the next. */
abstract class Glide extends Entity {
    private int steps;
    private double toX, toY, toZ;
    private float toYaw, toPitch;

    Glide(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        toX = x;
        toY = y;
        toZ = z;
        toYaw = yRot;
        toPitch = xRot;
        this.steps = glideTicks();
    }

    /** About as many ticks as lie between two updates, and a few more against a shaky line. */
    abstract int glideTicks();

    /** One tick nearer to where the server says it is. Call it while somebody else moves this. */
    final void glide() {
        if (steps <= 0) return;
        double k = 1.0 / steps--;
        setPos(getX() + (toX - getX()) * k, getY() + (toY - getY()) * k, getZ() + (toZ - getZ()) * k);
        setYRot((float) (getYRot() + Mth.wrapDegrees(toYaw - getYRot()) * k));
        setXRot((float) (getXRot() + (toPitch - getXRot()) * k));
    }

    /** This side moves it itself from now on. */
    final void ownWay() {
        steps = 0;
        syncPacketPositionCodec(getX(), getY(), getZ());
    }

    @Override
    public double lerpTargetX() {
        return steps > 0 ? toX : getX();
    }

    @Override
    public double lerpTargetY() {
        return steps > 0 ? toY : getY();
    }

    @Override
    public double lerpTargetZ() {
        return steps > 0 ? toZ : getZ();
    }

    @Override
    public float lerpTargetXRot() {
        return steps > 0 ? toPitch : getXRot();
    }

    @Override
    public float lerpTargetYRot() {
        return steps > 0 ? toYaw : getYRot();
    }
}
