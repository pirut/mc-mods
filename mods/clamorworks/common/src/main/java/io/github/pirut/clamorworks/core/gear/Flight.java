package io.github.pirut.clamorworks.core.gear;

/**
 * How the Skyship answers the helm: a great deal of wood under a great deal of hot air. It gathers way slowly and loses it slowly, goes on where it was going
 * for a while after its nose has turned, and is late in rising and in stopping to rise. Runs on the pilot's own client, and on the server when nobody is
 * at the wheel. Blocks and degrees per tick; angles as in the game: yaw 0 looks along +z, 90 along -x.
 */
public final class Flight {
    /** As fast as it goes ahead, back, up, down; and how fast it comes down by itself without a fire, and when it is put down empty. */
    public static final double TOP = 0.5, BACK = 0.14, CLIMB = 0.17, DIVE = 0.2, FALLS = 0.09, SETTLES = 0.11;
    /** Degrees it turns in a tick at full speed, and on the spot. */
    public static final double TURN = 1.5, TURN_STILL = 0.85;
    /** Leans and points no farther than that. */
    public static final double BANK = 12, NOSE = 8;

    /** What share of the difference to what is wanted it makes up in a tick. */
    private static final double GATHERS = 0.018, COASTS = 0.013, RUDDER = 0.06, LIFT = 0.04, BITES = 0.05;
    /** And what the air takes off in a tick whatever it does, so that it comes to rest in the end. */
    private static final double DRAG = 0.0007;

    /** Along the nose, to its right, and up. */
    public double speed, drift, rise;
    /** Degrees it turned in this tick. */
    public double turned;
    /** Set by {@link #tick}: how far to go. */
    public double moveX, moveY, moveZ;

    /**
     * One tick.
     *
     * @param throttle -1 back, 0, 1 ahead
     * @param turn     -1 left, 0, 1 right
     * @param lift     -1 down, 0 keep this height, 1 up
     * @param fire     the burner is lit: without it there is no thrust, and it sinks
     */
    public void tick(double yaw, double throttle, double turn, double lift, boolean fire) {
        if (!fire) {
            throttle = 0;
            lift = Math.min(lift, 0);
        }
        speed += (throttle > 0 ? TOP * throttle - speed : throttle < 0 ? BACK * throttle - speed : -speed) * (throttle == 0 ? COASTS : GATHERS);
        if (throttle == 0) speed = rest(speed);
        double way = Math.min(1, Math.abs(speed) / TOP), most = TURN_STILL + (TURN - TURN_STILL) * way;
        // Without the propeller's wind the rudder only works by what way is left
        turned += (turn * (fire ? most : TURN * way * 0.6) - turned) * RUDDER;
        double wants = lift > 0 ? CLIMB * lift : lift < 0 ? DIVE * lift : 0;
        rise += ((fire ? wants : Math.min(wants, -FALLS)) - rise) * LIFT;
        if (wants == 0 && fire) rise = rest(rise);

        // The nose turns first; the ship follows when the air has pushed it round
        double r = Math.toRadians(turned), ahead = speed * Math.cos(r) + drift * Math.sin(r), side = drift * Math.cos(r) - speed * Math.sin(r);
        double gone = side * BITES;
        side -= gone;
        ahead += Math.signum(ahead) * Math.abs(gone) * 0.6;
        speed = Math.max(-TOP, Math.min(TOP, ahead));
        drift = side;
        if (Math.abs(drift) < 1e-4) drift = 0;
        if (turn == 0 && Math.abs(turned) < 0.005) turned = 0;
        // Right after a hard turn it may go aslant; never faster than straight on
        double all = Math.hypot(speed, drift), k = all > TOP ? TOP / all : 1;
        double y = Math.toRadians(yaw + turned), a = speed * k, s = drift * k;
        // Nose along (-sin, cos); its right hand is (-cos, -sin)
        moveX = -Math.sin(y) * a - Math.cos(y) * s;
        moveZ = Math.cos(y) * a - Math.sin(y) * s;
        moveY = rise;
    }

    /** Takes over a ship as somebody else has moved it: so far in the last tick, and turned so much to {@code yaw}. */
    public void follow(double dx, double dy, double dz, double yaw, double rate) {
        double y = Math.toRadians(yaw);
        speed = clamp(-Math.sin(y) * dx + Math.cos(y) * dz, TOP);
        drift = clamp(-Math.cos(y) * dx - Math.sin(y) * dz, TOP);
        rise = clamp(dy, DIVE);
        turned = clamp(rate, TURN);
    }

    /** Something kept it from going where it wanted to: this is what it did instead. */
    public void held(double dx, double dz, double yaw) {
        follow(dx, rise, dz, yaw, turned);
    }

    /** It ran into something, level: {@code kept} 0..1 of the way it wanted is what it got. */
    public void bumped(double kept) {
        kept = Math.max(0, Math.min(1, kept));
        speed *= kept;
        drift *= kept;
    }

    public void stop() {
        speed = drift = rise = turned = moveX = moveY = moveZ = 0;
    }

    private static double rest(double v) {
        return Math.abs(v) <= DRAG ? 0 : v - Math.signum(v) * DRAG;
    }

    private static double clamp(double v, double most) {
        // No number at all counts as nothing
        return v > most ? most : v < -most ? -most : v == v ? v : 0;
    }

    /**
     * How it hangs, from how it is seen to move: the same on every side, so nobody has to be told. {@link #bank} above 0: the right side is down;
     * {@link #nose} above 0: the nose is up. Degrees.
     */
    public static final class Lean {
        public double bank, nose;
        private double way, sway;

        /** One tick: blocks it went along its nose and up, and degrees it turned. */
        public void tick(double ahead, double up, double turned) {
            double wantBank = clamp(turned / TURN * (0.35 + 0.65 * Math.min(1, Math.abs(ahead) / TOP)), 1) * BANK;
            // It squats when it gathers way, and dips when it is held back
            double push = ahead - way;
            way += push * 0.1;
            double wantNose = clamp(up / CLIMB * 0.75 + push * 0.9, 1) * NOSE;
            // A pendulum: it swings a little past, and back
            sway += (wantBank - bank) * 0.006 - sway * 0.13;
            bank = clamp(bank + sway, BANK * 1.2);
            nose += (wantNose - nose) * 0.05;
            if (Math.abs(bank) < 1e-3 && Math.abs(sway) < 1e-3 && wantBank == 0) bank = sway = 0;
            if (Math.abs(nose) < 1e-3) nose = 0;
        }

        /**
         * Where a point of the ship is when it hangs like this: it turns about {@code pivot} blocks above its keel. {@code p}: x to the right, y up, z to the back,
         * as in the model; is changed.
         */
        public static void hang(double[] p, double bank, double nose, double pivot) {
            double b = Math.toRadians(bank), n = Math.toRadians(nose), x = p[0], y = p[1] - pivot, z = p[2];
            // Right side down: about the long axis
            double x1 = x * Math.cos(b) + y * Math.sin(b), y1 = y * Math.cos(b) - x * Math.sin(b);
            // Nose (-z) up: about the cross axis
            double y2 = y1 * Math.cos(n) - z * Math.sin(n), z2 = z * Math.cos(n) + y1 * Math.sin(n);
            p[0] = x1;
            p[1] = y2 + pivot;
            p[2] = z2;
        }
    }
}
