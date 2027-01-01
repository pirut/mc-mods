package io.github.pirut.clamorworks.core.heat;

/**
 * The ember reactor's own rules, without the world round it. Each tick it is told how hot it is and gives the heat it makes.
 *
 * <p>It is pushed in steps, the drive. Each step makes more heat than the last and wrings less out of a cell, and it is louder by far. Kept
 * between {@link #SONG_LOW} and {@link #SONG_HIGH} degrees an ember slowly finds its note: the song. A singing reactor burns its cells
 * more slowly, and a cell that spent most of its life in a song comes out glowing instead of spent, with a bright ember in it.
 * Whoever jolts it, lets it cool or overdrives it starts that over. So the best reactor is one whose cooling is steady.
 *
 * <p>Cut off, it goes on warming for a while. Above {@link #ALARM} it cries out, at {@link #CRACK} it cracks: the cell is lost, and it has to be mended.
 */
public final class Reactor {
    public static final int DRIVES = 5;
    /** Added to the drive's number on the way to the screen while redstone holds it down. */
    public static final int CUT = 8;
    /** Heat units to warm the reactor by a degree. */
    public static final double MASS = 900;
    public static final double SONG_LOW = 560, SONG_HIGH = 760, ALARM = 900, CRACK = 1150;
    /** A cell is glowing when its song, averaged over its life, was at least this. */
    public static final double GLOWS = 0.70;
    /** A bright cell lasts this many times as long. */
    public static final double BRIGHT = 4;
    /** Ticks of work to mend a crack, once it is down to {@link #COOL} degrees. */
    public static final int MEND_TICKS = 300;
    public static final double COOL = 300;
    /** A crack lets so much heat out that this many degrees are left. */
    public static final double VENTED = 500;

    /** By drive: heat a tick, all the heat in a cell, noise a tick. */
    private static final double[] HEAT = {0, 180, 400, 680, 1020, 1440};
    private static final double[] CELL = {1_250_000, 1_250_000, 1_200_000, 1_120_000, 1_000_000, 850_000};
    private static final double[] NOISE = {0, 0.8, 1.7, 3.2, 5.6, 9.5};

    /** A full song makes cells last this much longer. */
    private static final double SONG_SAVES = 0.35;
    private static final double SONG_RISE = 1 / 2400.0, SONG_FALL = 1 / 300.0, JOLT = 0.25;
    private static final double SPEED_UP = 0.02, SPEED_DOWN = 0.25;
    /** What goes on glowing after the cut: this much of the heat before it, fading by this part a tick. */
    private static final double AFTER = 0.18, FADE = 0.004;
    /** Heat lost to the air a tick for every degree above it. */
    private static final double LEAK = 0.06;

    /** What came of a tick. */
    public enum Event { NONE, SPENT, GLOWING, CRACKED, MENDED }

    /** What it is set to, 0..{@link #DRIVES}. */
    private int drive = 1;
    /** What it runs at, following the drive. */
    private double level;
    private double song;
    /** Part of the cell still there, and how well it has sung so far. */
    private double left, sung;
    private boolean bright;
    private double after;
    private boolean cracked;
    private int mending;
    private double made;

    /** One tick of a reactor at {@code temp} degrees. {@code cut}: held down by redstone. Read {@link #made} afterwards, for the heat to put into it. */
    public Event tick(double temp, boolean cut) {
        made = -LEAK * (temp - HeatNet.AIR);
        after *= 1 - FADE;
        if (cracked) {
            level = 0;
            made += after;
            return Event.NONE;
        }
        double want = cut || left <= 0 ? 0 : drive;
        level = level < want ? Math.min(want, level + SPEED_UP) : Math.max(want, level - SPEED_DOWN);
        boolean singing = level > 0.5 && temp >= SONG_LOW && temp <= SONG_HIGH;
        song = clamp(song + (singing ? SONG_RISE : -SONG_FALL));

        double heat = left > 0 ? at(HEAT, level) : 0;
        Event event = Event.NONE;
        if (heat > 0) {
            double used = heat / (at(CELL, level) * (1 + SONG_SAVES * song) * (bright ? BRIGHT : 1));
            used = Math.min(used, left);
            sung += song * used;
            left -= used;
            if (left <= 1e-9) {
                event = sung >= GLOWS ? Event.GLOWING : Event.SPENT;
                left = 0;
            }
        }
        after = Math.max(after, AFTER * heat);
        made += Math.max(heat, after);
        if (temp < CRACK) return event;
        cracked = true;
        mending = 0;
        song = level = 0;
        left = 0;
        after = 0;
        return Event.CRACKED;
    }

    /** Heat units made in the last tick, less what the air took. */
    public double made() {
        return made;
    }

    /** True when it wants a cell. */
    public boolean empty() {
        return !cracked && left <= 0;
    }

    public void load(boolean brightCell) {
        left = 1;
        sung = 0;
        bright = brightCell;
    }

    /** One tick of mending a cracked reactor that has cooled down. */
    public Event mend() {
        if (!cracked || ++mending < MEND_TICKS) return Event.NONE;
        cracked = false;
        mending = 0;
        return Event.MENDED;
    }

    public void drive(int to) {
        int next = Math.max(0, Math.min(DRIVES, to));
        if (next == drive) return;
        // A step up or down puts it off its note
        song = Math.max(0, song - JOLT);
        drive = next;
    }

    /** Noise a tick, at this temperature. */
    public double noise(double temp) {
        // In tune it is a hum; too hot it howls
        return at(NOISE, level) * (1 - 0.3 * song) * (temp >= ALARM ? 2 : 1);
    }

    public int drive() { return drive; }
    public double level() { return level; }
    /** 0..1, how well it has found its note. */
    public double song() { return song; }
    /** 0..1, what is left of the cell. */
    public double left() { return left; }
    public boolean cracked() { return cracked; }
    /** 0..1 */
    public double mended() { return mending / (double) MEND_TICKS; }

    /** Heat a tick at a whole drive, for texts. */
    public static double heatAt(int drive) {
        return HEAT[Math.max(0, Math.min(DRIVES, drive))];
    }

    /** All heat in one plain cell at a whole drive, without a song. */
    public static double cellAt(int drive) {
        return CELL[Math.max(0, Math.min(DRIVES, drive))];
    }

    /** Everything that has to be kept, in a fixed order. */
    public double[] save() {
        return new double[] {drive, level, song, left, sung, bright ? 1 : 0, after, cracked ? 1 : 0, mending};
    }

    public void restore(double[] s) {
        if (s.length < 9) return;
        for (double d : s) if (Double.isNaN(d)) return;
        drive = (int) Math.max(0, Math.min(DRIVES, s[0]));
        level = Math.max(0, Math.min(DRIVES, s[1]));
        song = clamp(s[2]);
        left = clamp(s[3]);
        sung = clamp(s[4]);
        bright = s[5] > 0;
        after = Math.max(0, s[6]);
        cracked = s[7] > 0;
        mending = (int) s[8];
    }

    private static double at(double[] table, double level) {
        int i = (int) Math.min(DRIVES - 1, level);
        return table[i] + (table[i + 1] - table[i]) * (level - i);
    }

    private static double clamp(double d) {
        return d < 0 ? 0 : d > 1 ? 1 : d;
    }
}
