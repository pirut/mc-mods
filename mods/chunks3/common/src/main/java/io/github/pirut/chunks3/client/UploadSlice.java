package io.github.pirut.chunks3.client;

/** Keep mapped writes and water vertex translation bounded, always ending on a full texel or quad. */
final class UploadSlice {
    static final int BYTES = Math.clamp(Integer.getInteger("chunks3.far.uploadSliceKb", 16), 1, 256) * 1024;

    static int count(int remaining, int stride) {
        return Math.min(remaining, Math.max(1, BYTES / stride));
    }

    private UploadSlice() {}
}
