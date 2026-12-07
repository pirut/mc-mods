package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.util.Java17;

/** Keep mapped writes and water vertex translation bounded, always ending on a full texel or quad. */
final class UploadSlice {
    static final int BYTES = Java17.clamp(Integer.getInteger("chunks3.far.uploadSliceKb", 16), 1, 256) * 1024;

    static int count(int remaining, int stride) {
        return Math.min(remaining, Math.max(1, BYTES / stride));
    }

    private UploadSlice() {}
}
