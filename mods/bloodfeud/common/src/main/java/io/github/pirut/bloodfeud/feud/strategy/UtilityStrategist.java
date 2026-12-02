package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Weighted-utility decisions. Every awake pack weighs what it could do tonight against what it knows (not what is
 * true: it sizes up others with an error that grows with distance and with how little it has dealt with them), scores
 * each option as a sum of named factors scaled by its own character, and picks one with a softmax, so the best option
 * wins most nights but not every night.
 *
 * <pre>
 * RAID   gain(win odds, loot, greed) + grudge + ambition(same family) + hunger + fame
 *        - risk(caution) - fear - distance - cost of war [- betrayal, if sworn to peace]
 * PACT   peace(weak, afraid) + trust(honor) - old wrongs - boldness
 * SUBMIT (same family, a much stronger neighbour) kneels instead of being swallowed
 * TRADE  what it lacks and the other spares, both ways; only if both gain and no pact was broken between them
 * IDLE   a small constant
 * </pre>
 *
 * <p>Plans hold: while a pack's plan is active and nothing critical happened to it, it may only keep to the plan or
 * rest (see {@link Plan}).
 */
public final class UtilityStrategist implements Strategist {
    /** A trade must bring each side at least this much of what it wants, or it isn't worth the walk. */
    static final double MIN_TRADE_GAIN = 0.02;

    /** Turns off the softmax and the sight noise (for the ablation in DivergenceAblationTest). */
    public boolean deterministicChoice;

    @Override
    public List<Decision> decide(Snapshot s, Random random) {
        Tuning t = s.tuning();
        List<PackView> packs = new ArrayList<>(s.packs());
        Collections.shuffle(packs, random);
        Grid grid = new Grid(Feud.RIVAL_RANGE, packs);
        Set<UUID> used = new HashSet<>();
        List<Decision> out = new ArrayList<>();
        long night = s.night();
        for (PackView a : packs) {
            if (used.contains(a.id())) continue;
            List<Option> options = new ArrayList<>();
            options.add(new Option(Action.IDLE, null, "keeps to itself").add("rest", t.idle));
            List<PackView> near = grid.near(a, Feud.RIVAL_RANGE);
            for (PackView b : near) {
                if (used.contains(b.id()) || a.top().equals(b.top())) continue;
                double dist = Math.hypot(b.x() - a.x(), b.z() - a.z());
                double seen = sizeUp(a, b, dist, random, t);
                double win = winOdds(a.strength(), seen, t);
                Tie tie = a.ties().get(b.id());
                boolean pact = tie != null && tie.pact(night);
                options.add(raid(a, b, tie, win, dist, pact, s, t));
                if (!pact) {
                    Option o = pact(a, tie, win, t);
                    options.add(o.target(b.id()));
                }
                if (a.family() == b.family() && dist <= Feud.KING_RANGE) {
                    Option o = submit(a, b, seen, win, t);
                    if (o != null) options.add(o);
                }
                Option trade = trade(a, b, tie, dist, night, t);
                if (trade != null) options.add(trade);
            }
            Plan plan = a.plan();
            if (plan != null && plan.active(night)) {
                if (!a.alarmed()) { // it keeps to its plan or rests
                    options.removeIf(o -> o.action != Action.IDLE && !(o.action == plan.action() && Objects.equals(o.target, plan.target())));
                }
                for (Option o : options) {
                    if (o.action == plan.action() && Objects.equals(o.target, plan.target())) o.add("its plan", t.inertiaBonus);
                }
            }
            Option pick = deterministicChoice ? best(options) : softmax(options, t.temperature, random);
            if (pick.action == Action.IDLE) {
                out.add(pick.decision(a.id()));
                continue;
            }
            // a pact or a trade needs the other side's yes
            if (pick.action == Action.PACT && !acceptsPact(near, a, pick.target, s, t, random)) {
                out.add(new Decision(a.id(), Action.IDLE, null, pick.score(), "its offer of peace was refused", pick.factors()));
                continue;
            }
            if (pick.action == Action.TRADE && !acceptsTrade(near, a, pick, night, t, random)) {
                out.add(new Decision(a.id(), Action.IDLE, null, pick.score(), "its offer to trade was turned down", pick.factors()));
                continue;
            }
            used.add(a.id());
            used.add(pick.target);
            out.add(pick.decision(a.id()));
        }
        return out;
    }

    // ------------------------------------------------------------------ what it thinks it sees

    /** How strong {@code b} looks to {@code a}: the truth, give or take an error that grows with distance. */
    double sizeUp(PackView a, PackView b, double dist, Random random, Tuning t) {
        double noise = t.sightNoiseNear + (t.sightNoiseFar - t.sightNoiseNear) * Math.min(1, dist / Feud.RIVAL_RANGE);
        Tie tie = a.ties().get(b.id());
        if (tie == null || tie.lastNight == Long.MIN_VALUE) noise += t.sightNoiseStranger; // never dealt with them
        double roll = random.nextDouble() * 2 - 1; // always drawn, so the dice stay in step either way
        if (deterministicChoice) return b.strength();
        return Math.max(0.1, b.strength() * (1 + noise * roll));
    }

    static double winOdds(double mine, double theirs, Tuning t) {
        double ratio = mine / Math.max(0.1, theirs * 1.1); // they fight at home
        return 1 / (1 + Math.exp(-t.winSharpness * Math.log(Math.max(1e-6, ratio))));
    }

    // ------------------------------------------------------------------ the options

    /**
     * How much of what {@code a} lacks {@code b}'s land gives beyond ordinary land, when their lands touch (a raid won
     * takes border land, TERRITORY.md); 0 otherwise.
     */
    static double richGround(PackView a, PackView b, Tuning t) {
        if (!a.borders().contains(b.id())) return 0;
        double sum = 0;
        for (int r = 0; r < Resource.COUNT; r++) {
            double want = t.want(r);
            double lack = want > 0 ? Math.max(0, Math.min(1, (want - a.stores()[r]) / want)) : 0;
            // what its land has beyond ordinary land, of what we lack
            sum += lack * Math.max(0, b.ground()[r] / Math.max(1e-9, Terrain.AVERAGE[r]) - 0.8);
        }
        return Math.min(2, sum);
    }

    static Option raid(PackView a, PackView b, Tie tie, double win, double dist, boolean pact, Snapshot s, Tuning t) {
        Profile p = a.profile();
        double hunger = Math.max(0, 1 - a.provisions() / 10);
        double loot = Math.min(1, 0.5 * b.provisions() / 10 + 0.5 * b.grunts() / Math.max(1, s.maxGrunts()));
        double gain = win * (loot + 0.5) * (0.5 + p.greed);
        double grudge = tie == null ? 0 : Math.min(Tie.MAX_GRUDGE, tie.grudge);
        double fear = tie == null ? 0 : tie.fear;
        boolean kin = a.family() == b.family();
        double swallow = kin ? p.ambition * win : 0;
        double risk = (1 - win) * (0.5 * a.grunts() / Math.max(1, s.maxGrunts()) + 0.3);
        Option o = new Option(Action.RAID, b.id(), null)
                .add(win > 0.6 ? "a weaker neighbour" : "a gamble", t.wGain * gain * (0.6 + p.aggression))
                .add("revenge", t.wGrudge * grudge * (0.5 + p.aggression))
                .add("a pack of its kind to swallow", t.wAmbition * swallow)
                .add("hunger", t.wHunger * hunger * win)
                .add("rich ground at its border", t.wGround * win * richGround(a, b, t))
                .add("a famous name to beat", t.wFame * Math.min(1, b.fame()) * (p.ambition * win - p.caution * (1 - win)))
                .add("the risk of losing", -t.wRisk * (0.4 + p.caution) * risk)
                .add("fear of them", -t.wFear * fear * (0.5 + p.caution))
                .add("the distance", -t.wDistance * dist / Feud.RIVAL_RANGE)
                .add("the cost of war", -t.raidCost);
        if (pact) o.add("its sworn word", -t.betrayalCost * (0.5 + p.honor));
        return o;
    }

    static Option pact(PackView a, Tie tie, double win, Tuning t) {
        Profile p = a.profile();
        double trust = tie == null ? 0 : tie.trust;
        double wronged = tie == null ? 0 : Math.min(Tie.MAX_GRUDGE, tie.grudge);
        // a pack that is losing, or afraid, or whose neighbour has been decent, wants peace; a bold one that would win doesn't
        return new Option(Action.PACT, null, null)
                .add("peace with a neighbour it can't beat", t.wPeace * ((0.4 + p.caution) * (1 - win) + 0.3 * (tie == null ? 0 : tie.fear)))
                .add("trust in its neighbour", t.wTrust * (0.3 + p.honor) * trust)
                .add("old wrongs", -t.wGrudge * 0.5 * wronged * p.aggression)
                .add("the odds of winning a raid", -0.8 * p.aggression * win)
                .add("its pride", -0.35);
    }

    static Option submit(PackView a, PackView b, double seen, double win, Tuning t) {
        if (seen < a.strength() * t.submitRatio) return null;
        Profile p = a.profile();
        return new Option(Action.SUBMIT, b.id(), "would rather kneel than be swallowed")
                .add("safety under a stronger pack", t.wSubmit * ((1 - p.ambition) * (1 - win) + 0.3 * p.caution))
                .add("its pride", -0.5 * p.aggression - 0.3);
    }

    /**
     * The best trade between {@code a} and {@code b}: {@code a} gives one resource and takes another, a lot of each.
     * Null if no swap leaves both better off, or if either broke a pact with the other lately.
     */
    static Option trade(PackView a, PackView b, Tie tie, double dist, long night, Tuning t) {
        if (tie != null && tie.betrayedSince(night, t.betrayalNights)) return null;
        Tie theirs = b.ties().get(a.id());
        if (theirs != null && theirs.betrayedSince(night, t.betrayalNights)) return null;
        int give = -1, take = -1;
        double bestGain = MIN_TRADE_GAIN;
        for (int r = 0; r < Resource.COUNT; r++) {
            for (int q = 0; q < Resource.COUNT; q++) {
                if (r == q) continue;
                double mine = tradeGain(a.stores(), r, q, t), their = tradeGain(b.stores(), q, r, t);
                if (mine > bestGain && their > MIN_TRADE_GAIN) {
                    bestGain = mine;
                    give = r;
                    take = q;
                }
            }
        }
        if (give < 0) return null;
        Profile p = a.profile();
        double trust = tie == null ? 0 : tie.trust, grudge = tie == null ? 0 : Math.min(Tie.MAX_GRUDGE, tie.grudge);
        Option o = new Option(Action.TRADE, b.id(), null)
                .add(Resource.values()[take].title + " it lacks", t.wTrade * bestGain * (0.5 + p.greed))
                .add("trust in its neighbour", 0.5 * trust)
                .add("old wrongs", -t.wGrudge * 0.5 * grudge)
                .add("the distance", -0.5 * t.wDistance * dist / Feud.RIVAL_RANGE)
                .add("the walk", -0.2);
        o.give = give;
        o.take = take;
        return o;
    }

    /**
     * What swapping a lot of {@code give} for a lot of {@code take} is worth to a pack with these stores: how much
     * closer it gets to what it wants of {@code take}, less how far it falls from what it wants of {@code give}.
     * Negative or zero if it can't spare the lot.
     */
    public static double tradeGain(double[] stores, int give, int take, Tuning t) {
        double lot = t.tradeLot;
        if (stores[give] < lot) return -1;
        return worth(stores[take] + lot, take, t) - worth(stores[take], take, t)
                - (worth(stores[give], give, t) - worth(stores[give] - lot, give, t));
    }

    private static double worth(double have, int r, Tuning t) {
        double want = Math.max(1e-6, t.want(r));
        return Math.sqrt(Math.max(0, Math.min(have, want)) / want); // the first units matter most
    }

    /** Whether {@code b} says yes to a pact with {@code a}: it weighs peace with {@code a} against raiding it. */
    private static boolean acceptsPact(List<PackView> near, PackView a, UUID target, Snapshot s, Tuning t, Random random) {
        PackView b = find(near, target);
        if (b == null) return false;
        double dist = Math.hypot(b.x() - a.x(), b.z() - a.z());
        double theirWin = winOdds(b.strength(), a.strength(), t);
        Tie theirs = b.ties().get(a.id());
        Option peace = pact(b, theirs, theirWin, t);
        Option war = raid(b, a, theirs, theirWin, dist, false, s, t);
        double p = 1 / (1 + Math.exp(-(peace.score() - war.score()) / Math.max(0.05, t.temperature)));
        return random.nextDouble() < p;
    }

    /** Whether {@code b} takes the trade: it must gain by it too, and it weighs that against what it feels about {@code a}. */
    private static boolean acceptsTrade(List<PackView> near, PackView a, Option offer, long night, Tuning t, Random random) {
        PackView b = find(near, offer.target);
        if (b == null) return false;
        double gain = tradeGain(b.stores(), offer.take, offer.give, t);
        if (gain <= MIN_TRADE_GAIN) return false;
        Tie theirs = b.ties().get(a.id());
        if (theirs != null && theirs.betrayedSince(night, t.betrayalNights)) return false;
        double trust = theirs == null ? 0 : theirs.trust, grudge = theirs == null ? 0 : Math.min(Tie.MAX_GRUDGE, theirs.grudge);
        double score = t.wTrade * gain * (0.5 + b.profile().greed) + 0.5 * trust - t.wGrudge * 0.5 * grudge - 0.1;
        return random.nextDouble() < 1 / (1 + Math.exp(-score / Math.max(0.05, t.temperature)));
    }

    private static PackView find(List<PackView> near, UUID id) {
        for (PackView q : near) if (q.id().equals(id)) return q;
        return null;
    }

    // ------------------------------------------------------------------ choosing

    /** One thing a pack could do, its score as a sum of named factors. */
    static final class Option {
        final Action action;
        UUID target;
        final String fixedWhy;
        final List<String> names = new ArrayList<>();
        final List<Double> values = new ArrayList<>();
        int give = -1, take = -1;

        Option(Action action, UUID target, String why) {
            this.action = action;
            this.target = target;
            this.fixedWhy = why;
        }

        Option target(UUID id) {
            target = id;
            return this;
        }

        Option add(String name, double value) {
            names.add(name);
            values.add(value);
            return this;
        }

        double score() {
            double s = 0;
            for (double v : values) s += v;
            return s;
        }

        /** The factor that pushed hardest for this option, in words. */
        String why() {
            if (fixedWhy != null) return fixedWhy;
            int best = -1;
            for (int i = 0; i < values.size(); i++) {
                if (values.get(i) > 0 && !names.get(i).equals("its plan") && (best < 0 || values.get(i) > values.get(best))) best = i;
            }
            String what = best < 0 ? "nothing better to do" : names.get(best);
            return switch (action) {
                case RAID -> "goes for " + what;
                case PACT -> "wants " + what;
                case TRADE -> "trades for " + what;
                default -> what;
            };
        }

        /** The three factors that weighed most either way: "revenge +0.82, the cost of war -1.40, ...". */
        String factors() {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < values.size(); i++) order.add(i);
            order.sort((x, y) -> Double.compare(Math.abs(values.get(y)), Math.abs(values.get(x))));
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < Math.min(3, order.size()); k++) {
                int i = order.get(k);
                if (sb.length() > 0) sb.append(", ");
                sb.append(names.get(i)).append(String.format(java.util.Locale.ROOT, " %+.2f", values.get(i)));
            }
            return sb.toString();
        }

        Decision decision(UUID pack) {
            return new Decision(pack, action, action == Action.IDLE ? null : target, score(), why(), factors(), give, take);
        }
    }

    private static Option best(List<Option> options) {
        Option best = options.get(0);
        for (Option o : options) if (o.score() > best.score()) best = o;
        return best;
    }

    private static Option softmax(List<Option> options, double temperature, Random random) {
        double max = Double.NEGATIVE_INFINITY;
        double[] scores = new double[options.size()];
        for (int i = 0; i < scores.length; i++) {
            scores[i] = options.get(i).score();
            max = Math.max(max, scores[i]);
        }
        double[] w = new double[scores.length];
        double sum = 0;
        double temp = Math.max(0.05, temperature);
        for (int i = 0; i < w.length; i++) {
            w[i] = Math.exp((scores[i] - max) / temp);
            sum += w[i];
        }
        double r = random.nextDouble() * sum;
        for (int i = 0; i < w.length; i++) {
            r -= w[i];
            if (r <= 0) return options.get(i);
        }
        return options.get(options.size() - 1);
    }
}
