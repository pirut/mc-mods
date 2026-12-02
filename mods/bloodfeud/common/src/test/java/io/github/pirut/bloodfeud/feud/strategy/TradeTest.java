package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-22, AC-23: what the ground gives shapes trade; a trade leaves both better off, and a broken pact ends trade. */
class TradeTest {
    /** Trades in 4 worlds of 64 packs over 200 nights: [all, of materials only (no food)]. */
    static int[] trades(boolean varied) {
        int all = 0, materials = 0;
        for (long s = 1; s <= 4; s++) {
            StrategyLab lab = StrategyLab.of(64, s, s * 7 + 3, true, 1500, varied);
            for (int n = 0; n < 200; n++) {
                lab.night();
                for (Strategist.Decision d : lab.feud().lastDecisions) {
                    if (d.action() != Strategist.Action.TRADE) continue;
                    all++;
                    if (d.give() != Resource.FOOD.ordinal() && d.take() != Resource.FOOD.ordinal()) materials++;
                }
            }
        }
        return new int[]{all, materials};
    }

    @Test
    void groundShapesTrade() {
        int[] uniform = trades(false), varied = trades(true);
        String report = "uniform " + uniform[0] + " (" + uniform[1] + " of materials), varied " + varied[0] + " (" + varied[1] + ")";
        System.out.println("AC-22 " + report);
        assertTrue(uniform[0] < 0.6 * varied[0], report);
        assertTrue(uniform[1] < 0.25 * varied[1], report);
    }

    @Test
    void tradesOnlyWhenBothGain() {
        StrategyLab lab = StrategyLab.of(48, 5, 6, true, 1500, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        int trades = 0;
        for (int n = 0; n < 150; n++) {
            lab.night();
            Feud.PendingStrategy job = f.pendingStrategy();
            Map<UUID, Strategist.PackView> views = new HashMap<>();
            for (Strategist.PackView v : job.snapshot().packs()) views.put(v.id(), v);
            var decisions = job.decide(f.strategist);
            long night = job.snapshot().night();
            for (Strategist.Decision d : decisions) {
                if (d.action() != Strategist.Action.TRADE) continue;
                trades++;
                Strategist.PackView a = views.get(d.pack()), b = views.get(d.target());
                Tuning t = job.snapshot().tuning();
                assertTrue(UtilityStrategist.tradeGain(a.stores(), d.give(), d.take(), t) > 0, "the trader loses by it");
                assertTrue(UtilityStrategist.tradeGain(b.stores(), d.take(), d.give(), t) > 0, "the other side loses by it");
                Tie ab = a.ties().get(b.id()), ba = b.ties().get(a.id());
                assertTrue(ab == null || !ab.betrayedSince(night, t.betrayalNights), "trading after a broken pact");
                assertTrue(ba == null || !ba.betrayedSince(night, t.betrayalNights), "trading after a broken pact");
            }
            f.applyStrategy(job, decisions, lab.now());
        }
        assertTrue(trades > 0, "no trade at all");
    }

    @Test
    void aBrokenPactCostsTrustAndTrade() {
        Feud f = StrategyTesting.strategic(3);
        Pack a = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 10);
        Pack b = StrategyTesting.pack(f, Family.WITCHES, 300, 0, 1, 10);
        Tie theirs = f.tie(b, a.id);
        theirs.trust = 0.9;
        f.tie(a, b.id).pactUntil = 100;
        theirs.pactUntil = 100;
        f.deferStrategy = true;
        f.night(Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        Feud.PendingStrategy job = f.pendingStrategy();
        f.applyStrategy(job, java.util.List.of(new Strategist.Decision(a.id, Strategist.Action.RAID, b.id, 1, "goes for test", "test +1")), f.lastNight);
        assertEquals(0, theirs.trust, 1e-9, "trust survived a broken pact");
        assertTrue(theirs.betrayedSince(job.snapshot().night(), f.tuning.betrayalNights));
        a.stores[Resource.STONE.ordinal()] = 10;
        b.stores[Resource.ORE.ordinal()] = 10;
        Strategist.PackView va = null, vb = null;
        Strategist.Snapshot snap = job.snapshot();
        for (Strategist.PackView v : snap.packs()) {
            if (v.id().equals(a.id)) va = v;
            if (v.id().equals(b.id)) vb = v;
        }
        java.util.Map<UUID, Tie> ties = new HashMap<>();
        ties.put(a.id, theirs.copy());
        Strategist.PackView wronged = new Strategist.PackView(vb.id(), vb.family(), vb.dimension(), vb.x(), vb.z(), vb.strength(),
                vb.grunts(), vb.members(), vb.provisions(), vb.top(), vb.profile(), ties, null, 0, vb.boss(), false,
                b.stores, vb.yields(), 0, vb.bossAlive());
        assertEquals(null, UtilityStrategist.trade(va, wronged, f.tie(a, b.id), 300, snap.night(), f.tuning));
    }
}
