package io.github.pirut.clamorworks.core.gear;

/**
 * How a vehicle answers the driver: it gathers way, leans into turns, and a buggy slides when it is thrown round. Runs on the driver's own
 * client, and on the server when nobody drives. Angles as in the game: yaw 0 looks along +z, 90 along -x.
 */
public final class Drive {
    private final Rig rig;
    /** Along the nose, and to its right; blocks per tick. */
    public double speed, slide;
    /** Degrees the front wheels stand to the right, for show and for steering. */
    public double steer;
    /** Degrees turned this tick. */
    public double turned;
    /** Set by {@link #tick}: how far to go this tick. */
    public double moveX, moveZ;

    public Drive(Rig rig) {
        this.rig = rig;
    }

    /** Full lock of the front wheels. */
    public static final double LOCK = 32;

    /**
     * One tick.
     *
     * @param throttle -1 back, 0, 1 ahead
     * @param turn -1 left, 0, 1 right
     * @param hand the hand brake
     * @param ground how good the ground is: 1 road or stone, 0.85 grass, 0.6 sand or snow, 0.3 water
     * @param grip 0.1 on ice, 1 elsewhere, 0 in the air
     * @param engine there is fuel and it runs
     */
    public void tick(double yaw, double throttle, double turn, boolean hand, double ground, double grip, boolean engine) {
        if (!engine) throttle = 0;
        double top = throttle < 0 ? rig.back * ground : rig.top * ground;
        if (throttle != 0 && grip > 0) {
            if (speed * throttle < 0) {
                // Against the way it rolls: brake first
                speed = toward(speed, 0, rig.brake * Math.max(0.15, grip));
            } else {
                double room = 1 - Math.min(1, Math.abs(speed) / Math.max(1e-6, top));
                speed += throttle * rig.accel * (0.35 + 0.9 * room) * Math.max(0.3, grip);
                if (Math.abs(speed) > top) speed = toward(speed, Math.signum(speed) * top, rig.coast * 2);
            }
        } else if (grip > 0) {
            speed = toward(speed, 0, rig.coast * (0.4 + 0.6 * Math.min(1, Math.abs(speed) / rig.top)));
        }
        if (hand && grip > 0) speed = toward(speed, 0, rig.brake * 0.25 * Math.max(0.2, grip));

        steer += (turn * LOCK - steer) * 0.3;
        if (Math.abs(steer) < 0.05 && turn == 0) steer = 0;
        double rate;
        if (rig.turnsInPlace()) {
            rate = rig.turn * steer / LOCK * (engine ? 1 : 0);
        } else {
            // Wheels: the tighter the lock the smaller the circle, but never faster than the tyres can hold
            double bend = Math.toDegrees(speed * Math.tan(Math.toRadians(steer)) / 1.9), most = rig.turn * (hand ? 1.7 : 1);
            rate = Math.max(-most, Math.min(most, bend)) * (grip > 0 ? 1 : 0.15);
        }
        turned = rate;
        // What was going ahead now goes partly sideways; the tyres bite it back into line
        double r = Math.toRadians(rate), ahead = speed * Math.cos(r) + slide * Math.sin(r), side = slide * Math.cos(r) - speed * Math.sin(r);
        double hold = rig == Rig.BUGGY ? (hand ? 0.05 : 0.28) * grip : grip > 0 ? 1 : 0.2;
        double gone = side * hold;
        side -= gone;
        // Most of it comes back as way ahead
        speed = ahead + Math.signum(ahead) * Math.abs(gone) * 0.5;
        double cap = Math.max(rig.top, Math.abs(ahead));
        speed = Math.max(-cap, Math.min(cap, speed));
        slide = Math.abs(side) < 1e-4 ? 0 : side;
        if (throttle == 0 && Math.abs(speed) < 0.002) speed = 0;

        double y = Math.toRadians(yaw + rate);
        // Nose along (-sin, cos); its right hand is (-cos, -sin)
        moveX = -Math.sin(y) * speed - Math.cos(y) * slide;
        moveZ = Math.cos(y) * speed - Math.sin(y) * slide;
    }

    /** It ran into something: {@code kept} 0..1 of the way it wanted is what it got. */
    public void bumped(double kept) {
        kept = Math.max(0, Math.min(1, kept));
        speed *= kept;
        slide *= kept;
    }

    public void stop() {
        speed = slide = steer = turned = moveX = moveZ = 0;
    }

    private static double toward(double v, double to, double by) {
        return v < to ? Math.min(to, v + by) : Math.max(to, v - by);
    }
}
