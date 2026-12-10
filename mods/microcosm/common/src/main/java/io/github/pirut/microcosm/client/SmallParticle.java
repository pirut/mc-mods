package io.github.pirut.microcosm.client;

/** A splash, a bubble or a puff made by something small: as small as it, and moving as far a tick for its size. */
public interface SmallParticle {
    /** One for one of the usual size. */
    float microcosm$size();

    void microcosm$size(float size);
}
