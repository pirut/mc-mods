package io.github.pirut.clamorworks.core;

import java.util.Arrays;
import java.util.List;

/** What the ground holds, where that can be worked out without a world. */
final class LandChecks {
    /** Smooth hills: {@code sea} is what part of it lies under water, roughly. */
    private static HomeLodes.Land hills(long seed, double level, double rough) {
        double a = seed * 0.7, b = seed * 1.3;
        return new HomeLodes.Land() {
            @Override
            public int height(int x, int z) {
                double h = Math.sin(x * 0.013 + a) + Math.sin(z * 0.011 + b) + 0.6 * Math.sin((x + z) * 0.031 + b) + 0.4 * Math.sin((x - z) * 0.047 + a);
                return (int) Math.round(63 + level + h * rough);
            }

            @Override
            public int sea() {
                return 63;
            }
        };
    }

    static void homeLodes() {
        int wet = 0, asked = 0, level = 0;
        long most = 0;
        for (int seed = 0; seed < 600; seed++) {
            // From dry plains to a sea with a few islands
            double high = 12 - 8 * (seed % 5);
            int x = seed * 977 % 5000 - 2500, z = seed * 631 % 5000 - 2500;
            HomeLodes.Land land = hills(seed, high, 9);
            int[] count = {0};
            List<HomeLodes.Spot> spots = HomeLodes.plan(seed * 31L, x, z, new HomeLodes.Land() {
                @Override
                public int height(int px, int pz) {
                    count[0]++;
                    return land.height(px, pz);
                }

                @Override
                public int sea() {
                    return 63;
                }
            });
            Check.equal(spots, HomeLodes.plan(seed * 31L, x, z, land), "the same world, the same lodes");
            Check.equal(HomeLodes.KINDS, spots.size(), "all four");
            boolean anyLand = false;
            for (int dz = -180; dz <= 180; dz += 20) for (int dx = -180; dx <= 180; dx += 20) {
                double d = Math.hypot(dx, dz);
                // A patch of land, not a lone rock
                if (d > 70 && d < 170 && land.height(x + dx, z + dz) >= 70) anyLand = true;
            }
            for (int i = 0; i < spots.size(); i++) {
                HomeLodes.Spot s = spots.get(i);
                double d = Math.hypot(s.x() - x, s.z() - z);
                Check.equal(i, s.kind(), "by kind");
                Check.that(d >= HomeLodes.NEAR && d <= HomeLodes.FAR, "near the start: " + d);
                Check.equal(land.height(s.x(), s.z()) >= 63, s.dry(), "dry is dry");
                if (i == HomeLodes.IRON) Check.that(s.dry() || !anyLand, "iron on land if there is any");
                for (HomeLodes.Spot o : spots) Check.that(o == s || Math.hypot(o.x() - s.x(), o.z() - s.z()) > 2 * HomeLodes.WIDE, "not on top of each other");
                if (!s.dry()) wet++;
                int blocks = 0, units = 0;
                for (int bz = -12; bz <= 12; bz++) for (int bx = -12; bx <= 12; bx++) {
                    int rich = HomeLodes.rich(seed * 31L, s, s.x() + bx, s.z() + bz);
                    Check.that(rich <= 7 && (rich < 0 || Math.hypot(bx, bz) <= HomeLodes.WIDE), "within its rim");
                    if (rich < 0) continue;
                    blocks++;
                    units += (rich + 1) * 120;
                }
                most += units;
                Check.that(blocks >= 110 && blocks <= 260 && units > 38_000, "enough for the first hours: " + blocks + " blocks, " + units);
            }
            if (high > 10) {
                asked += count[0];
                level++;
            }
        }
        Check.that(asked / level < 120, "cheap on good land: " + asked / level + " heights asked for");
        // Nothing but water: on its bed, at the shallowest
        List<HomeLodes.Spot> sea = HomeLodes.plan(5, 0, 0, hills(5, -60, 9));
        Check.that(sea.size() == 4 && sea.stream().noneMatch(HomeLodes.Spot::dry), "a world of water has them too");
        // One small island has room for all of them if need be
        HomeLodes.Land island = new HomeLodes.Land() {
            @Override
            public int height(int x, int z) {
                return Math.hypot(x - 90, z + 40) < 46 ? 66 : 40;
            }

            @Override
            public int sea() {
                return 63;
            }
        };
        int[] dry = new int[20];
        for (int i = 0; i < 20; i++) dry[i] = (int) HomeLodes.plan(i, 0, 0, island).stream().filter(HomeLodes.Spot::dry).count();
        Check.that(Arrays.stream(dry).min().getAsInt() >= 3, "an island is used: " + Arrays.toString(dry));
        System.out.printf("      home lodes: %d heights asked for on good land, %d of %d under water, %,d units each%n", asked / level, wet, 600 * 4, most / 2400);
    }

    private LandChecks() {}
}
