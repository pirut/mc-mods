package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests the view-ray + occlusion + movement/pan safe-area zoom planner in {@link FarZoom}
 * and angle wraparound helper in {@link FarRenderer}.
 */
class FarZoomRayOcclusionTest {
    private static final double WIDE = 16.0 / 9.0;
    private static final double SPREAD = Math.tan(Math.toRadians(35.0)) * Math.hypot(WIDE, 1.0);
    private static final double TH_H = 0.15;
    private static final double TH_V = 0.085;

    @BeforeEach void enableBlockLevel() {
        FarZoom.finest = Far.FINEST_LEVEL;
        FarZoom.nearBlocks = 12 * 16;
    }

    @AfterEach void reset() {
        FarZoom.finest = Far.MIN_LEVEL;
        FarZoom.nearBlocks = 0;
    }

    /** Builds a {@link FarZoom.Held} backed by an analytical heightfield {@code topY(bx, bz)}. */
    private static FarZoom.Held heightfield(double baseLow, double maxHigh, BiFunction<Integer, Integer, Double> topY) {
        return (level, cx, cz) -> {
            int width = Far.width(level);
            int x0 = cx * width, z0 = cz * width;
            // Sample corners, center, and midpoints to bound lowY/highY accurately even for small features.
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            int step = Math.max(8, width / 8);
            for (int dz = 0; dz < width; dz += step) {
                for (int dx = 0; dx < width; dx += step) {
                    double h = topY.apply(x0 + dx, z0 + dz);
                    if (Double.isFinite(h)) {
                        if (h < low) low = h;
                        if (h > high) high = h;
                    }
                }
            }
            double finalLow = Double.isFinite(low) ? Math.min(low, baseLow) : baseLow;
            double finalHigh = Double.isFinite(high) ? Math.max(high, low) : maxHigh;
            return new FarZoom.Box() {
                @Override public double lowY() { return finalLow; }
                @Override public double highY() { return finalHigh; }
                @Override public double voxel() { return Far.voxel(level); }
                @Override public double topAt(int bx, int bz) { return topY.apply(bx, bz); }
            };
        };
    }

    @Test void anIsolatedPillarGetsACompleteTransitionEvenAcrossRootBoundaries() {
        FarZoom.nearBlocks = 0;
        FarZoom.Held world = heightfield(0, 220, (x, z) ->
                z >= 960 && z < 992 && x >= 0 && x < 32 ? 220.0 : Double.NEGATIVE_INFINITY);
        FarZoom view = FarZoom.at(10, SPREAD, WIDE, false, 0, 0, 200, 0, 200, 0, 0, null);
        for (int budget : new int[]{67, 12000}) {
            LongOpenHashSet split = new LongOpenHashSet();
            var asked = view.plan(null, 0, 200, 0, 0, 0, 0, 0, 2, world, k -> false,
                    budget, split, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
            assertTrue(asked.size() <= budget);
            assertEquals(4 * split.size(), asked.size());
            LongOpenHashSet seen = new LongOpenHashSet();
            for (long k : asked) {
                assertTrue(seen.add(k));
                if (Far.level(k) + 1 < Far.MAX_LEVEL)
                    assertTrue(seen.contains(Far.key(Far.level(k) + 1, Far.x(k) >> 1, Far.z(k) >> 1)));
            }
            if (budget < 12000) continue;
            assertTrue(split.contains(Far.key(1, 0, Far.column(976, 1))));
            for (long key : split) {
                int l = Far.level(key), x = Far.x(key), z = Far.z(key);
                if (l == Far.MAX_LEVEL) continue;
                for (int offset : new int[]{-1, 1}) {
                    assertTrue(split.contains(Far.key(l + 1, (x + offset) >> 1, z >> 1)));
                    assertTrue(split.contains(Far.key(l + 1, x >> 1, (z + offset) >> 1)));
                }
            }
        }
    }

    @Test void foregroundHillAndDistantMountainBothSharpenWhileOccludedValleyIsSkipped() {
        // Eye at (0, 100, 0) looking slightly up (+3 deg -> pitch = -3) along +Z.
        // Foreground hill at z=240..272 (height 118, elevation +4.0 deg) blocks valley at z=300..2200 (height 64),
        // while a sloped distant mountain rises from z=2300 toward its peak at z=2500 (height 310, elevation +4.8 deg)
        // so both the foreground hill and the distant mountain peak face the camera above the hill crest.
        FarZoom.Held world = heightfield(64.0, 310.0, (bx, bz) -> {
            if (bz >= 240 && bz <= 272 && Math.abs(bx) <= 120) return 118.0;
            if (bz >= 2300 && bz <= 2650 && Math.abs(bx) <= 220) {
                double t = Math.clamp((bz - 2300.0) / 200.0, 0.0, 1.0);
                return 64.0 + t * (310.0 - 64.0);
            }
            return 64.0;
        });

        float pitch = -3.0F;
        FarZoom view = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 0, pitch, null);
        assertNotNull(view);
        LongOpenHashSet split = new LongOpenHashSet();
        int outer = Far.outer(), hole = Far.hole();
        view.plan(null, 0, 100, 0, 0, pitch, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, split, null, FarZoom.Motion.STILL, TH_H, TH_V, null);

        long hillL1 = Far.key(1, Far.column(0, 1), Far.column(256, 1));
        long mountainL1 = Far.key(1, Far.column(0, 1), Far.column(2500, 1));
        long valleyL1 = Far.key(1, Far.column(0, 1), Far.column(800, 1));
        long valleyL2 = Far.key(2, Far.column(0, 2), Far.column(800, 2));

        assertTrue(split.contains(hillL1), "foreground hill at ~250m must sharpen to L0");
        assertTrue(split.contains(mountainL1), "distant mountain at ~2500m visible above hill must sharpen to L0");
        assertFalse(split.contains(valleyL1), "occluded valley at ~800m behind hill must be skipped (L1)");
        assertFalse(split.contains(valleyL2), "occluded valley at ~800m behind hill must be skipped (L2)");
    }

    @Test void noForegroundDeadBandRightOutsideNearBlocks() {
        FarZoom.nearBlocks = 192.0; // 12 chunks
        FarZoom.Held flat = (level, cx, cz) -> new FarZoom.Box() {
            @Override public double lowY() { return 64.0; }
            @Override public double highY() { return 65.0; }
            @Override public double voxel() { return Far.voxel(level); }
        };
        float pitch = 10.0F; // looking down at foreground terrain right outside 192m
        FarZoom view = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 0, pitch, null);
        assertNotNull(view);
        LongOpenHashSet split = new LongOpenHashSet();
        int outer = Far.outer(), hole = Far.hole();
        LongArrayList asked = view.plan(null, 0, 100, 0, 0, pitch, 0, 0, outer, flat,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, split, null, FarZoom.Motion.STILL, TH_H, TH_V, null);

        // Old formula (flat - 0.75*32 - 32 < 192) skipped L1 cz=6 (192..224m) and cz=7 (224..256m).
        assertTrue(split.contains(Far.key(1, 0, 6)), "L1 cz=6 (192..224m) right outside nearBlocks must split to L0");
        assertTrue(split.contains(Far.key(1, 0, 7)), "L1 cz=7 (224..256m) must split to L0");
        assertFalse(split.contains(Far.key(1, 0, 5)), "L1 cz=5 (160..192m) wholly inside nearBlocks must not split");
        for (long key : asked) {
            if (Far.level(key) != Far.FINEST_LEVEL) continue;
            double cx = (Far.x(key) + 0.5) * Far.width(0), cz = (Far.z(key) + 0.5) * Far.width(0);
            assertTrue(Math.hypot(cx, cz) > FarZoom.nearBlocks, "no L0 column center under nearBlocks");
        }
    }

    @Test void safeAreaAndYawPanLeadExtendInExactMinecraftTurnDirection() {
        // Facing +Z (yaw = 0, pitch = 0):
        //   +yaw turns RIGHT -> toward -X (+screenRight, +u)
        //   -yaw turns LEFT  -> toward +X (-screenRight, -u)
        // At z = 1000, thH = 0.15 => 1 screen half-width = 150 blocks.
        //   u = +1.25 -> x = -187.5 (inside static 1.40 safe area)
        //   u = +1.75 -> x = -262.5 (outside 1.40, inside +yawRate 2.05 right-pan lead)
        //   u = -1.75 -> x = +262.5 (outside 1.40, inside -yawRate -2.05 left-pan lead)
        FarZoom.Held world = heightfield(-500.0, 200.0, (bx, bz) -> {
            if (bz >= 992 && bz < 1024) {
                if (bx >= -32 && bx < 32) return 200.0;        // center pillar (u=0)
                if (bx >= -208 && bx < -176) return 200.0;     // static safe-area pillar (u=+1.25)
                if (bx >= -288 && bx < -240) return 200.0;     // right-pan pillar (u=+1.75, -X)
                if (bx >= 240 && bx < 288) return 200.0;       // left-pan pillar (u=-1.75, +X)
            }
            return Double.NEGATIVE_INFINITY;
        });

        FarZoom view = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 0, 0, null);
        assertNotNull(view);
        int outer = Far.outer(), hole = Far.hole();

        long safeCol = Far.key(1, Far.column(-192, 1), Far.column(1000, 1));
        long rightPanCol = Far.key(1, Far.column(-264, 1), Far.column(1000, 1));
        long leftPanCol = Far.key(1, Far.column(264, 1), Far.column(1000, 1));

        // 1. Static: safe area (u=+1.25) pre-sharpens, ±1.75 targets do not.
        LongOpenHashSet stillSplit = new LongOpenHashSet();
        view.plan(null, 0, 100, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, stillSplit, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
        assertTrue(stillSplit.contains(safeCol), "static 1.40x safe area pre-sharpens u=+1.25");
        assertFalse(stillSplit.contains(rightPanCol), "u=+1.75 outside static safe area");
        assertFalse(stillSplit.contains(leftPanCol), "u=-1.75 outside static safe area");

        // 2. Panning RIGHT (+yawRate > 0): extends toward -X (+u).
        LongOpenHashSet panRightSplit = new LongOpenHashSet();
        view.plan(null, 0, 100, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, panRightSplit, null, new FarZoom.Motion(0, 0, 0, 45.0F, 0.0F), TH_H, TH_V, null);
        assertTrue(panRightSplit.contains(rightPanCol), "+yawRate (turning right toward -X) must extend safe area to u=+1.75");
        assertFalse(panRightSplit.contains(leftPanCol), "+yawRate must not extend opposite left edge u=-1.75");

        // 3. Panning LEFT (-yawRate < 0): extends toward +X (-u).
        LongOpenHashSet panLeftSplit = new LongOpenHashSet();
        view.plan(null, 0, 100, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, panLeftSplit, null, new FarZoom.Motion(0, 0, 0, -45.0F, 0.0F), TH_H, TH_V, null);
        assertTrue(panLeftSplit.contains(leftPanCol), "-yawRate (turning left toward +X) must extend safe area to u=-1.75");
        assertFalse(panLeftSplit.contains(rightPanCol), "-yawRate must not extend opposite right edge u=+1.75");
    }

    @Test void pitchPanLeadExtendsDownForPositivePitchRateAndUpForNegativePitchRate() {
        // Eye at (0, 200, 0), yaw = 0 (+Z), pitch = 0, thV = 0.085.
        //   Wall at z=992..1024, height=325 blocks all rays up to v = +1.47 (above static vMax = +1.40).
        //   Lower ledge at z=672..704, height=100 sits at v = -1.71 (below static vMin = -1.40, inside +pitchRate -2.05).
        //   Upper peak behind wall at z=1472..1504, height=450 sits at v = +1.98 (only reachable when -pitchRate extends vMax to +2.05).
        FarZoom.Held world = heightfield(0.0, 450.0, (bx, bz) -> {
            if (bz >= 672 && bz < 704 && Math.abs(bx) <= 64) return 100.0;
            if (bz >= 992 && bz < 1024 && Math.abs(bx) <= 400) return 325.0;
            if (bz >= 1472 && bz < 1504 && Math.abs(bx) <= 64) return 450.0;
            return Double.NEGATIVE_INFINITY;
        });

        FarZoom view = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 200, 0, 100, 0, 0, null);
        assertNotNull(view);
        int outer = Far.outer(), hole = Far.hole();

        long lowerL1 = Far.key(1, Far.column(0, 1), Far.column(688, 1));
        long upperL1 = Far.key(1, Far.column(0, 1), Far.column(1488, 1));

        // 1. Static: neither lower (v=-1.71) nor occluded upper (v=+1.98) splits.
        LongOpenHashSet stillSplit = new LongOpenHashSet();
        view.plan(null, 0, 200, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, stillSplit, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
        assertFalse(stillSplit.contains(lowerL1), "lower ledge below static safe area");
        assertFalse(stillSplit.contains(upperL1), "upper peak above static safe area");

        // 2. +pitchRate (looking DOWN in Minecraft): extends vMin downward to catch lower ledge.
        LongOpenHashSet panDownSplit = new LongOpenHashSet();
        view.plan(null, 0, 200, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, panDownSplit, null, new FarZoom.Motion(0, 0, 0, 0.0F, 45.0F), TH_H, TH_V, null);
        assertTrue(panDownSplit.contains(lowerL1), "+pitchRate (tilting down) must extend safe area down to lower ledge");
        assertFalse(panDownSplit.contains(upperL1), "+pitchRate must not extend top edge upward");

        // 3. -pitchRate (looking UP in Minecraft): extends vMax upward to clear wall and hit upper peak.
        LongOpenHashSet panUpSplit = new LongOpenHashSet();
        view.plan(null, 0, 200, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, panUpSplit, null, new FarZoom.Motion(0, 0, 0, 0.0F, -45.0F), TH_H, TH_V, null);
        assertTrue(panUpSplit.contains(upperL1), "-pitchRate (tilting up) must extend safe area up to upper peak");
        assertFalse(panUpSplit.contains(lowerL1), "-pitchRate must not extend bottom edge downward");
    }

    @Test void parallaxLeadRaysPreSharpenTerrainDisoccludingBehindRidgeWhenMovingLaterally() {
        // Eye at (0, 100, 0) looking along +Z.
        // Foreground ridge at z=256..288, x=-32..+64, height=220 completely hides target at z=992..1024, x=-64..-32, height=140
        // from the static eye (all rays from x=0 to x=-64..-32 pass through x=-17..-8 at z=272, hitting the ridge!).
        // Moving laterally at velX = -120 blocks/s shifts eyeLead to x = -42, clearing the ridge and exposing the target!
        FarZoom.Held world = heightfield(64.0, 220.0, (bx, bz) -> {
            if (bz >= 256 && bz < 288 && bx >= -32 && bx < 64) return 220.0;
            if (bz >= 992 && bz < 1024 && bx >= -64 && bx < -32) return 140.0;
            return Double.NEGATIVE_INFINITY;
        });

        FarZoom view = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 0, 0, null);
        assertNotNull(view);
        int outer = Far.outer(), hole = Far.hole();
        long targetL1 = Far.key(1, Far.column(-48, 1), Far.column(1008, 1));

        LongOpenHashSet stillSplit = new LongOpenHashSet();
        view.plan(null, 0, 100, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, stillSplit, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
        assertFalse(stillSplit.contains(targetL1), "target hidden behind foreground ridge while standing still");

        LongOpenHashSet movingSplit = new LongOpenHashSet();
        view.plan(null, 0, 100, 0, 0, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, movingSplit, null, new FarZoom.Motion(-120.0, 0.0, 0.0, 0.0F, 0.0F), TH_H, TH_V, null);
        assertTrue(movingSplit.contains(targetL1), "lateral parallax lead rays must pre-sharpen disoccluding target");
    }

    @Test void hysteresisRetainsPreviouslySplitEdgeColumnsAndDropsOutsideOuterFrustum() {
        // Tower at x=-256..-224, z=992..1024 (center x=-240, z=1008) plus center pillar at (0, 1000).
        // At yaw=0, thH=0.15: nearest tower edge x=-224 is at u = +224 / (0.15 * 1008) = +1.48 (> 1.40 ray safe area),
        // while tower center x=-240 sits at u=+1.59 (strictly inside 1.65x hysteresis frustum!).
        FarZoom.Held world = heightfield(-500.0, 200.0, (bx, bz) -> {
            if (bz >= 992 && bz < 1024) {
                if (bx >= -32 && bx < 32) return 200.0;
                if (bx >= -256 && bx < -224) return 200.0;
            }
            return Double.NEGATIVE_INFINITY;
        });

        int outer = Far.outer(), hole = Far.hole();
        long edgeCol = Far.key(1, Far.column(-240, 1), Far.column(1008, 1));

        // 1. Looking right at the tower (yaw = +13 deg -> toward -X): tower splits cleanly.
        FarZoom aimed = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 13.0F, 0, null);
        assertNotNull(aimed);
        LongOpenHashSet prevSplit = new LongOpenHashSet();
        aimed.plan(null, 0, 100, 0, 13.0F, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, prevSplit, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
        assertTrue(prevSplit.contains(edgeCol), "tower splits when directly viewed");

        // 2. Rotate to yaw = 0: tower sits at u=+1.48..1.69 (outside 1.40 ray safe area, inside 1.65 hysteresis frustum).
        FarZoom turned = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, 0.0F, 0, null);
        assertNotNull(turned);
        LongOpenHashSet withoutHysteresis = new LongOpenHashSet();
        turned.plan(null, 0, 100, 0, 0.0F, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, withoutHysteresis, null, FarZoom.Motion.STILL, TH_H, TH_V, null);
        assertFalse(withoutHysteresis.contains(edgeCol), "without previousSplit, u=+1.59 is outside 1.40 ray grid");

        LongOpenHashSet withHysteresis = new LongOpenHashSet();
        turned.plan(null, 0, 100, 0, 0.0F, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, withHysteresis, null, FarZoom.Motion.STILL, TH_H, TH_V, prevSplit);
        assertTrue(withHysteresis.contains(edgeCol), "hysteresis retains previously split column inside 1.65x outer zone");

        // 3. Rotate far away (yaw = -20 deg): well outside 1.65x frustum, cleanly dropped even with previousSplit.
        FarZoom farAway = FarZoom.at(10.0, SPREAD, WIDE, false, 0, 0, 100, 0, 36, -20.0F, 0, null);
        assertNotNull(farAway);
        LongOpenHashSet dropped = new LongOpenHashSet();
        farAway.plan(null, 0, 100, 0, -20.0F, 0, 0, 0, outer, world,
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer),
                FarZoom.MAX_COLUMNS, dropped, null, FarZoom.Motion.STILL, TH_H, TH_V, prevSplit);
        assertFalse(dropped.contains(edgeCol), "column outside 1.65x hysteresis frustum is cleanly dropped");
    }

    @Test void wrapDegreesHandlesPlusMinus180SeamCleanly() {
        assertEquals(2.0F, FarRenderer.wrapDegrees(-179.0F - 179.0F), 1e-4F);
        assertEquals(-2.0F, FarRenderer.wrapDegrees(179.0F - (-179.0F)), 1e-4F);
        assertEquals(0.0F, FarRenderer.wrapDegrees(360.0F), 1e-4F);
        assertEquals(-180.0F, FarRenderer.wrapDegrees(180.0F), 1e-4F);
        assertEquals(5.0F, FarRenderer.wrapDegrees(725.0F), 1e-4F);
    }
}
