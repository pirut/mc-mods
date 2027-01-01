package io.github.pirut.clamorworks.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Worlds that are much taller than usual: Earth Platform's, Axis Mundi's and the Cubic ones of Chunks3. */
final class TallChecks {
    /** Positions as numbers: told apart at every height, and the game's own numbers wherever those will do. */
    static void spots() {
        Random r = new Random(1);
        Map<Long, String> seen = new HashMap<>();
        for (int i = 0; i < 200_000; i++) {
            int x = r.nextInt(60_000_000) - 30_000_000, y = r.nextInt(32_768) - 16_384, z = r.nextInt(60_000_000) - 30_000_000;
            // Many close together as well, where mixing them up would show
            if (i % 2 == 0) {
                x %= 300;
                z %= 300;
            }
            long k = Spots.key(x, y, z);
            String here = x + "," + y + "," + z;
            Check.equal(here, Spots.x(k) + "," + Spots.y(k) + "," + Spots.z(k), "there and back");
            String other = seen.put(k, here);
            Check.that(other == null || other.equals(here), here + " and " + other + " are one number");
            if (y > -2048 && y < 2048) Check.equal((x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL, k, "as the game has it");
        }
        // 4096 blocks over one another: the same to the game
        Check.that(Spots.key(5, 70, 5) != Spots.key(5, 70 + 4096, 5), "a valley and a mountain");
        Check.equal(Spots.key(-3, 9001, 8), Spots.move(Spots.key(-4, 9000, 7), 1, 1, 1), "next to it");
        Check.equal(Spots.key(0, 2048, -1), Spots.move(Spots.key(0, 2047, 0), 0, 1, -1), "over the edge");

        long[] usual = {Spots.key(1, 2, 3), Spots.key(-1, -64, 30_000), 0};
        Check.that(Spots.out(usual) == usual && Spots.in(usual) == usual, "nothing changes in saved worlds");
        for (int tries = 0; tries < 400; tries++) {
            long[] keys = new long[r.nextInt(12)];
            for (int i = 0; i < keys.length; i++) keys[i] = Spots.key(r.nextInt(4000) - 2000, r.nextInt(3) == 0 ? r.nextInt(32_768) - 16_384 : r.nextInt(5) == 0 ? -2048 : 60, r.nextInt(4000) - 2000);
            long[] out = Spots.out(keys);
            Check.that(Arrays.equals(keys, Spots.in(out)), "saved and loaded");
        }
    }

    /** Ore near the start where every lake has a height of its own and dry land may lie below the sea. */
    static void ore() {
        for (int seed = 0; seed < 200; seed++) {
            int s = seed, base = seed % 4 == 0 ? -90 : seed % 4 == 1 ? 70 : seed % 4 == 2 ? 1600 : 4300;
            HomeLodes.Column ground = (x, z) -> base + (int) Math.round(5 * Math.sin(x * 0.02 + s) + 5 * Math.sin(z * 0.017 + s * 2));
            // Lakes in the hollows
            HomeLodes.Column water = (x, z) -> ground.top(x, z) < base - 3 ? base - 3 : HomeLodes.NONE;
            HomeLodes.Land land = HomeLodes.tall(ground, water);
            List<HomeLodes.Spot> spots = HomeLodes.plan(seed, 0, 0, land);
            Check.equal(HomeLodes.KINDS, spots.size(), "all four");
            for (HomeLodes.Spot p : spots) {
                Check.equal(water.top(p.x(), p.z()) == HomeLodes.NONE, p.dry(), "dry is dry, however low");
                Check.that(p.dry(), "there is dry land, and that is where it lies");
                for (int x = p.x() - p.radius(); x <= p.x() + p.radius(); x++) {
                    for (int z = p.z() - p.radius(); z <= p.z() + p.radius(); z++) {
                        int g = ground.top(x, z), w = water.top(x, z);
                        Check.equal(w == HomeLodes.NONE ? g : w, HomeLodes.layTall(p, g, w, w == HomeLodes.NONE ? g : HomeLodes.NONE), "on the ground, or closing the water at its edge");
                        Check.equal(g, HomeLodes.layTall(p, g, HomeLodes.NONE, g + 9), "under a house, not on its roof");
                        Check.equal(g - 2, HomeLodes.layTall(p, g, HomeLodes.NONE, g - 2), "a little lower is fine");
                        Check.equal(HomeLodes.NONE, HomeLodes.layTall(p, HomeLodes.NONE, HomeLodes.NONE, HomeLodes.NONE), "nothing is known, nothing is done");
                    }
                }
            }
        }
    }

    /** Which chunks have had their share. */
    static void marks() {
        ChunkMarks m = new ChunkMarks();
        Set<Long> want = new HashSet<>();
        Random r = new Random(3);
        for (int i = 0; i < 4000; i++) {
            int x = r.nextInt(300) - 150 + (i % 7 == 0 ? 1_870_000 : 0), z = r.nextInt(300) - 150 - (i % 5 == 0 ? 1_870_000 : 0);
            m.put(x, z);
            want.add((long) x << 32 | z & 0xFFFFFFFFL);
        }
        ChunkMarks back = new ChunkMarks();
        back.load(m.save());
        for (ChunkMarks c : List.of(m, back)) {
            Check.equal(want.size(), c.size(), "as many");
            for (int x = -160; x < 160; x++) for (int z = -160; z < 160; z++) Check.equal(want.contains((long) x << 32 | z & 0xFFFFFFFFL), c.has(x, z), "the same chunks");
        }
    }

    /** What goes wrong in such worlds, and who may say it all the same: those that know of them. */
    private static final Map<String, Set<String>> ONLY = Map.of(
            "getChunkNow\\([^)]*\\)\\s*\\.get|\\.getBlockEntities\\(\\)", Set.of("world/Chunks.java"),
            "level(\\(\\))?\\.(getMinBuildHeight|getMaxBuildHeight|isOutsideBuildHeight)\\(", Set.of("world/Chunks.java", "world/Lands.java", "skarn/Ground.java", "skarn/Home.java", "skarn/LodeScan.java", "logic/MapGround.java"),
            "(?<!Chunk|Section|Global)Pos\\.(asLong|of)\\(|(pos|Pos\\(\\)|centre|target)\\.asLong\\(\\)(?! \\*| \\^| &)", Set.of("world/Spot.java", "logistics/PostBlockEntity.java", "client/drone/GhostMesh.java", "client/logistics/PoleRange.java",
                    "client/logistics/PostRenderer.java", "rail/RailWords.java", "demo/Keeps.java"));

    /** Goes through our own sources, if they are here, for what asks an ordinary world's questions. */
    static void sources() {
        Path main = null;
        for (String at : new String[] {"common/src/main/java", "../common/src/main/java", "src/main/java", "main/java", "mods/clamorworks/common/src/main/java"}) {
            Path p = Path.of(at, "io/github/pirut/clamorworks");
            if (Files.isDirectory(p)) main = p;
        }
        if (main == null) return;
        List<String> bad = new ArrayList<>();
        try (Stream<Path> all = Files.walk(main)) {
            for (Path p : all.filter(f -> f.toString().endsWith(".java")).toList()) {
                String name = main.relativize(p).toString().replace('\\', '/'), text = Files.readString(p);
                for (Map.Entry<String, Set<String>> e : ONLY.entrySet()) {
                    if (e.getValue().contains(name)) continue;
                    Matcher m = Pattern.compile(e.getKey()).matcher(text);
                    while (m.find()) {
                        int from = text.lastIndexOf('\n', m.start()) + 1;
                        String line = text.substring(from, Math.max(from, text.indexOf('\n', m.start()))).strip();
                        if (!line.startsWith("*") && !line.startsWith("//")) bad.add(name + ": " + line);
                    }
                }
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        Check.that(bad.isEmpty(), "goes wrong in tall worlds (use world/Lands, world/Chunks, world/Spot): " + String.join(" | ", bad));
    }

    /** What {@code world/CubeEngine} looks for by name in Chunks3, and in the copy of it in Earth Platform: nothing but this notices if it changes. */
    private static final String[][] ENGINE = {
            {"CubicLevel", "static CubeWorld of\\(Level \\w+\\)"},
            {"CubeKey", "public static long pack\\(int \\w+, int \\w+, int \\w+\\)"},
            {"CubeWorld", "public Cube cube\\(long \\w+\\)"},
            {"CubeWorld", "public int\\[] columnTops\\(int \\w+, int \\w+\\)"},
            {"CubeWorld", "public int heightTop\\(Heightmap\\.Types \\w+, int \\w+, int \\w+, int \\w+, int \\w+\\)"},
            {"CubeWorld", "MIN_Y = -16384, MAX_Y = 16383"},
            {"Cube", "public final LevelChunkSection section;"},
            {"Cube", "public Map<BlockPos, BlockEntity> blockEntities\\(\\)"},
            {"ServerCubeWorld", "public CubeGenerator generator\\(\\)"},
            {"ServerCubeWorld", "public void keepFor\\(Object \\w+, int \\w+, long\\[] \\w+\\)"},
            {"gen/CubeGenerator", "int surfaceY\\(int x, int z\\)"},
            {"gen/CubeGenerator", "default int surfaceYIfKnown\\(int x, int z\\)"},
            {"gen/CubeGenerator", "default int waterY\\(int x, int z\\)"},
            {"gen/CubeGenerator", "int UNKNOWN_Y = Integer.MIN_VALUE"},
            {"Cubic", "public static @Nullable CubicDimension dimension\\(ResourceKey<Level> \\w+\\)"},
            {"CubicDimension", "public SkylightPolicy skylight\\(\\)"},
            {"CubicDimension", "public int\\[] spawnBands\\(\\)"},
            {"SkylightPolicy", "record SkylightPolicy\\(int skyMinY, int skyMaxY, int skyTopMaxY\\)"},
            {"portal/PortalIndex", "public static PortalIndex of\\(ServerLevel \\w+\\)"},
            {"portal/PortalIndex", "public BlockPos nearest\\(BlockPos \\w+, int \\w+\\)"},
            {"portal/PortalIndex", "public BlockPos linked\\(BlockPos \\w+\\)"}};

    static void engine() {
        for (String at : new String[] {"../chunks3", "../../chunks3", "../../../chunks3", "mods/chunks3"}) {
            Path p = Path.of(at, "common/src/main/java/io/github/pirut/chunks3");
            if (Files.isDirectory(p)) engine(p);
        }
    }

    private static void engine(Path home) {
        for (String[] e : ENGINE) {
            try {
                Check.that(Pattern.compile(e[1]).matcher(Files.readString(home.resolve(e[0] + ".java"))).find(), "world/CubeEngine needs " + e[1] + " in " + e[0]);
            } catch (IOException x) {
                throw new AssertionError("world/CubeEngine needs " + e[0], x);
            }
        }
    }

    private TallChecks() {}
}
