package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Decides what each awake pack does tonight. It works only on an immutable {@link Snapshot} and a source of
 * randomness, and returns {@link Decision}s: it changes nothing. That lets it run on the server thread, on another
 * thread (snapshot now, apply next tick) or in another process, with the same result for the same snapshot and seed.
 */
public interface Strategist {
    enum Action { IDLE, RAID, PACT, SUBMIT, TRADE }

    /**
     * What one pack knows about itself, exactly.
     *
     * @param boss    its Boss when the snapshot was taken; a decision made under another Boss is stale
     * @param alarmed something critical happened to it since its plan was made (raided, new Boss, settlement fell)
     * @param stores  its typed resources, one entry per {@link Resource}
     * @param yields  what its ground gives a night, one entry per {@link Resource}
     * @param fame    how far its name carries, 0 and up
     * @param bossAlive whether its Boss was alive; one that died since makes a decision about the pack stale
     */
    /**
     * What a pack is, as seen by the others. {@code ground} is what its land gives on average, by resource, and
     * {@code borders} the packs whose land touches its own (TERRITORY.md; empty without territory).
     */
    record PackView(UUID id, Family family, String dimension, int x, int z, double strength, int grunts, int members,
                    double provisions, UUID top, Profile profile, Map<UUID, Tie> ties, Plan plan, int crowd,
                    UUID boss, boolean alarmed, double[] stores, double[] yields, double fame,
                    boolean bossAlive, double[] ground, java.util.Set<UUID> borders) {
        public PackView {
            stores = stores == null ? new double[Resource.COUNT] : stores.clone();
            yields = yields == null ? new double[Resource.COUNT] : yields.clone();
            ground = ground == null ? new double[Resource.COUNT] : ground.clone();
            borders = borders == null ? java.util.Set.of() : java.util.Set.copyOf(borders);
        }

        public PackView(UUID id, Family family, String dimension, int x, int z, double strength, int grunts, int members,
                        double provisions, UUID top, Profile profile, Map<UUID, Tie> ties, Plan plan, int crowd,
                        UUID boss, boolean alarmed, double[] stores, double[] yields, double fame, boolean bossAlive) {
            this(id, family, dimension, x, z, strength, grunts, members, provisions, top, profile, ties, plan, crowd, boss,
                    alarmed, stores, yields, fame, bossAlive, null, null);
        }
    }

    record Snapshot(long night, List<PackView> packs, Tuning tuning, int maxGrunts) {
        public Snapshot {
            packs = List.copyOf(packs);
        }
    }

    /**
     * One pack's choice. {@code score}, {@code why} (the dominant reason, in words) and {@code factors} (the factors that
     * weighed most, with their weight) are for the pack's chronicle and for debugging.
     *
     * @param give for a trade, what the pack hands over ({@link Resource} index), else -1
     * @param take for a trade, what it gets back, else -1
     */
    record Decision(UUID pack, Action action, UUID target, double score, String why, String factors, int give, int take) {
        public Decision(UUID pack, Action action, UUID target, double score, String why, String factors) {
            this(pack, action, target, score, why, factors, -1, -1);
        }
    }

    /** At most one decision per pack, and no pack both acting and being acted on twice. */
    List<Decision> decide(Snapshot snapshot, Random random);
}
