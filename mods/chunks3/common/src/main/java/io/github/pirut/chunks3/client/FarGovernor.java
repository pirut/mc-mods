package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.config.Chunks3Config;
import net.minecraft.client.Minecraft;

/**
 * Holds a frame rate the player asked for (the {@code targetFrameRate} setting) by stepping far
 * terrain's sharpness down a choice at a time while the game runs slower, and back up toward the
 * choice the player made when there is room again. Off unless a rate is set. It only ever moves
 * the sharpness, between Fast and the player's own choice: the far distance stays as set.
 *
 * <p>It counts frames over {@value #WINDOW} ms at a time. Two slow windows running step down. A
 * step up is a trial, as the frame rate one choice sharper can only be found by trying: it waits
 * for {@value #FIRST_WAIT} ms of fast windows first, and each trial that had to be taken back
 * doubles the wait for the next, up to {@value #LONGEST_WAIT} ms, so a computer that cannot hold
 * the next choice settles rather than flickering between two. With the frame rate uncapped a trial
 * also wants headroom ({@value #HEADROOM} times the rate asked for); capped at about the rate
 * asked for (the game's limit, or vsync) there is none to see, and holding the cap is enough.
 * After any step it looks away for {@value #SETTLE} ms while the columns of the new choice come in.
 *
 * <p>It also looks away while a zoomed view settles (see {@link #hold}): zooming in asks for thousands of columns at
 * once, and the frames slow while they come in. Counted, those frames stepped the sharpness down, and the step back
 * up then waited {@value #FIRST_WAIT} to {@value #LONGEST_WAIT} ms, so a zoom left the far view blurrier for minutes.
 * A hold that keeps being renewed ends {@link #MOST_HOLD} ms after it began all the same. While held, windows are not
 * counted and a slow one seen before is forgotten, but a run of fast ones toward the next step up is kept; a trial
 * step up under way is called off (it can't be judged on frames a zoom slowed) without counting as taken back.
 */
final class FarGovernor {
    static final int WINDOW = 2_000, SETTLE = 6_000, FIRST_WAIT = 20_000, LONGEST_WAIT = 320_000, TRIAL = 30_000;
    static final double SLOW = 0.9, HELD = 0.97, HEADROOM = 1.15;
    /** The longest one hold lasts however often it is renewed, in ms: {@code -Dchunks3.far.zoomHoldMaxMs}. */
    static final long MOST_HOLD = Math.max(0, Integer.getInteger("chunks3.far.zoomHoldMaxMs", 30_000));

    private long windowStart = Long.MIN_VALUE, quietUntil = Long.MIN_VALUE, raisedAt = Long.MIN_VALUE,
            heldUntil = Long.MIN_VALUE, holdStart = Long.MIN_VALUE, wantedUntil = Long.MIN_VALUE;
    private int frames, slow, fast, wait = FIRST_WAIT;

    /** Forgets what it has seen, as when the setting, the choice or the world changes, or the game was paused. */
    void reset() {
        windowStart = Long.MIN_VALUE;
        slow = fast = 0;
    }

    /** Forgets everything, trials and holds too, as when the setting or the choice changes or the world is left. */
    void forget() {
        reset();
        wait = FIRST_WAIT;
        raisedAt = Long.MIN_VALUE;
        heldUntil = holdStart = wantedUntil = Long.MIN_VALUE;
    }

    /**
     * Counts a frame drawn at {@code now} (ms) and, at the end of a window, says how many choices
     * below the player's own the sharpness should be held: {@code steps} as it is, one more or one
     * less, from 0 to {@code most}.
     */
    int frame(long now, int target, boolean capped, int steps, int most) {
        // Held: the frames count for nothing, and a slow window seen before the hold is forgotten too; fast ones are kept.
        if (held(now)) {
            windowStart = Long.MIN_VALUE;
            slow = 0;
            return steps;
        }
        if (windowStart == Long.MIN_VALUE) { windowStart = now; frames = 0; return steps; }
        frames++;
        long elapsed = now - windowStart;
        if (elapsed < WINDOW) return steps;
        double rate = frames * 1000.0 / elapsed;
        windowStart = now;
        frames = 0;
        if (now < quietUntil) return steps;
        // A trial that held: the next one need not wait as long.
        if (raisedAt != Long.MIN_VALUE && now - raisedAt >= TRIAL) { raisedAt = Long.MIN_VALUE; wait = FIRST_WAIT; }
        if (rate < SLOW * target) {
            fast = 0;
            if (++slow < 2 || steps >= most) return steps;
            slow = 0;
            if (raisedAt != Long.MIN_VALUE) { raisedAt = Long.MIN_VALUE; wait = Math.min(2 * wait, LONGEST_WAIT); }
            quietUntil = now + SETTLE;
            return steps + 1;
        }
        slow = 0;
        if (rate >= (capped ? HELD : HEADROOM) * target) {
            if (++fast * WINDOW < wait || steps <= 0) return steps;
            fast = 0;
            raisedAt = now;
            quietUntil = now + SETTLE;
            return steps - 1;
        }
        fast = 0;
        return steps;
    }

    /**
     * Holds the sharpness where it is from {@code now} (ms, as {@link #frame} is given) for {@code millis}, or longer
     * if held so already, but never past {@link #MOST_HOLD} from when the hold began. A hold asked for before the last
     * would have ended, had it no limit, goes on the same hold: asking again and again never holds it for good.
     */
    void hold(long now, long millis) {
        // No hold: nothing is cleared either.
        if (millis <= 0 || MOST_HOLD <= 0) return;
        if (now >= wantedUntil) {
            holdStart = now;
            // A trial under way can't be judged on frames a zoom slows: called off, and not counted as taken back.
            raisedAt = Long.MIN_VALUE;
        }

        wantedUntil = Math.max(wantedUntil, now + millis);
        heldUntil = Math.min(wantedUntil, holdStart + MOST_HOLD);
        // Once the hold holds, the window under way and a slow one before it are forgotten here, not only by a frame
        // drawn while held: one stall that outlasts the hold would otherwise close that window slow and pair it with the
        // one before. Asked for past its limit, it holds nothing and forgets nothing.
        if (held(now)) {
            windowStart = Long.MIN_VALUE;
            slow = 0;
        }
    }

    boolean held(long now) { return now < heldUntil; }

    /** Whether a step-up trial is under way, for tests. */
    boolean trying() { return raisedAt != Long.MIN_VALUE; }

    private static final FarGovernor INSTANCE = new FarGovernor();

    /** Holds the sharpness for {@code millis} from now, on the render thread: while a zoomed view settles. */
    static void hold(long millis) { INSTANCE.hold(net.minecraft.Util.getMillis(), millis); }
    private static int lastTarget;
    private static Chunks3Config.Sharpness lastChoice;

    /** Called once a frame drawn in a cubic world, on the render thread. */
    static void drawn() {
        int target = Chunks3Config.FAR_TARGET_FPS.get();
        Chunks3Config.Sharpness choice = Chunks3Config.FAR_SHARPNESS.get();
        if (target != lastTarget || choice != lastChoice) {
            lastTarget = target;
            lastChoice = choice;
            INSTANCE.forget();
            if (target <= 0) Chunks3Config.sharpnessSteps(0);
        }
        if (target <= 0) return;
        Minecraft minecraft = Minecraft.getInstance();
        // A paused or background game says nothing of how fast it plays.
        if (minecraft.isPaused() || !minecraft.isWindowActive()) { INSTANCE.reset(); return; }
        int limit = minecraft.getWindow().getFramerateLimit();
        boolean capped = minecraft.options.enableVsync().get() || limit <= HEADROOM * target;
        long now = net.minecraft.Util.getMillis();
        Chunks3Config.sharpnessSteps(INSTANCE.frame(now, target, capped, Chunks3Config.sharpnessSteps(), Chunks3Config.mostSharpnessSteps()));
    }

    /** Lets go of the sharpness when the world is left, so the next one starts from the player's choice. */
    static void left() {
        INSTANCE.forget();
        Chunks3Config.sharpnessSteps(0);
    }
}
