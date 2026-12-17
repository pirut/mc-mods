package io.github.pirut.microcosm;

/** The eight chapters of journal_v1, four consecutive stamps apiece. */
public final class SailProgress {
    private SailProgress() {}

    public static int completed(long seen) {
        int count = 0;
        for (int shift = 0; shift < 32; shift += 4) {
            if ((seen >>> shift & 15) == 15) count++;
        }
        return count;
    }

    public static int rank(long seen) {
        int chapters = completed(seen);
        return chapters == 8 ? 3 : chapters >= 4 ? 2 : chapters >= 2 ? 1 : 0;
    }
}
