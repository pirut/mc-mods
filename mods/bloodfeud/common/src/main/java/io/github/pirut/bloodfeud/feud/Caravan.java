package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;

import java.util.UUID;

/**
 * A trade on its way (TRADE.md): the buyer's caravan walks to the seller with what it pays, hands it over, takes the
 * goods and walks home. What it carries is out of both packs' stores while it travels. The engine moves it at a walking
 * pace; while players see it, the game moves it and says where it got to.
 */
public final class Caravan {
    public final long id;
    public final UUID buyer, seller;
    public final String dimension;
    /** What the buyer pays (resource and units) and what it buys. */
    public final int give, take;
    public final double giveAmount, takeAmount;
    /** The way from the buyer's camp to the seller's, chunk by chunk ({@code Territory.key}); walked back to come home. */
    public final long[] route;
    /** How long the route is, in blocks. */
    public final double length;
    /** On the way back home with the goods. */
    public boolean back;
    /** How far along the route it is on this leg, in blocks. */
    public double progress;
    /** What it carries now, by resource. */
    public final double[] load = new double[Resource.COUNT];
    /** Game time it was last moved (by the engine or the game). */
    public long movedAt;
    /** In the world right now: the game moves it, not the clock. Not saved. */
    public transient boolean shown;

    public Caravan(long id, UUID buyer, UUID seller, String dimension, int give, double giveAmount, int take,
                   double takeAmount, long[] route, double length, long now) {
        this.id = id;
        this.buyer = buyer;
        this.seller = seller;
        this.dimension = dimension;
        this.give = give;
        this.giveAmount = giveAmount;
        this.take = take;
        this.takeAmount = takeAmount;
        this.route = route;
        this.length = length;
        this.movedAt = now;
    }

    public double carried() {
        double v = 0;
        for (double l : load) v += l;
        return v;
    }

    /**
     * Where along its route it is now, as a fraction of the route from the buyer's camp (0) to the seller's (1),
     * whichever leg it is on.
     */
    public double along() {
        double f = length <= 0 ? 1 : Math.min(1, progress / length);
        return back ? 1 - f : f;
    }
}
