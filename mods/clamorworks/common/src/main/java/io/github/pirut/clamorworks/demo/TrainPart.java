package io.github.pirut.clamorworks.demo;

/** A loop with two stations. */
final class TrainPart extends Part {
    TrainPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "trains";
    }

    @Override
    protected void build() {
        throw new IllegalStateException("there are no trains yet");
    }

    @Override
    protected void facts(Facts f) {}
}
