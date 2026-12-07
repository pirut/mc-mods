package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.util.Java17;

/**
 * Counts the times the level is drawn. The game usually draws it once a frame, but a VR mod draws
 * it once for each eye (and again for a mirror or a handheld camera), each pass from its own
 * camera; anything worked out from the camera, or drawn only once, goes by the pass, not the frame.
 * Work that only has to happen once a frame, such as uploads, still goes by the frame.
 * <p>
 * A frame's first pass starts with the frame itself, before anything draws, as every frame did
 * before passes were counted; only a second or later pass in the same frame starts where the level
 * is drawn again. Starting the first pass there too, as one build did, left its timing to the order of
 * other mods' hooks on that method, and on a Mac under a shader pack near terrain then drew
 * stretched and missing blocks and a dark wall; without VR, frames now go exactly as before.
 */
public final class LevelPasses {
    /** How many passes in a frame keep their own history (see {@link #inFrame}); more share the last. */
    public static final int TRACKED = 8;

    // Sequential views get fresh IDs. A recursive view borrows a slot while its caller is suspended.
    static final class Pass {
        int id, index;
        boolean opaque, translucent, farPrepared, patchDraws;

        void reset(int id, int index) {
            this.id = id;
            this.index = index;
            opaque = translucent = farPrepared = patchDraws = false;
        }
    }

    private static final java.util.ArrayList<Pass> stack = new java.util.ArrayList<>(java.util.List.of(new Pass()));
    private static int serial, ordinal, depth;

    static Pass active() { return stack.get(Math.max(0, depth - 1)); }
    public static boolean renderingLevel() { return depth > 0; }
    /** Whether the level was drawn yet this frame; the first time it is, the frame's pass is already under way. */
    private static boolean drawn;

    private LevelPasses() {}

    /** A new frame, and its first pass. */
    public static void beginFrame() {
        ordinal = 0;
        active().reset(++serial, ordinal);
        drawn = false;
        FarLod.beginPass();
    }

    /** The level is about to be drawn: the frame's first pass goes on, a later one starts afresh. */
    public static void begin() {
        if (depth == stack.size()) stack.add(new Pass());
        depth++;
        if (!drawn) { drawn = true; return; }
        active().reset(++serial, ++ordinal);
        FarLod.beginPass();
    }

    /** Resume the calling camera after a recursive render. The last top-level pass stays available to post effects. */
    public static void end() { depth--; }

    /** Unique ID for this invocation, including after a child returns. */
    public static int current() { return active().id; }

    /** Which pass of this frame is under way, from 0, capped at {@link #TRACKED} - 1. */
    public static int inFrame() { return Java17.clamp(active().index, 0, TRACKED - 1); }
}
