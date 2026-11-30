package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.net.CubePayloads;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless PR 3 tests: every band rule exercised through the real vanilla code paths in a booted Axis Mundi
 * preset, at Y -350 (Nether), -150 (lower transition), 64 (Overworld), 480 (upper transition) and 700 (End),
 * plus checks that the hidden vanilla source levels keep their own dimension rules.
 */
class AxisBandRulesIntegrationTest {
    private static final long WORLD_SEED = 424242L;
    private static final Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);
    private static final UUID PLAYER_UUID = UUID.fromString("33333333-2222-3333-4444-555555555555");
    private static final int[] YS = {-350, -150, 64, 480, 700};
    private static final int NETHER = 0;
    private static final int END = 4;

    @Test
    void bandRulesAcrossAllFiveSampleHeights(@TempDir Path tempDir) throws Exception {
        TestServer server = TestServer.boot(tempDir, WORLD_SEED);
        Throwable failure = null;
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerPlayer player = loginMockPlayer(server, PLAYER_UUID, "BandRules");

            for (int i = 0; i < YS.length; i++) {
                final int idx = i;
                final int y = YS[i];
                final int z = 400 + i * 32;
                final boolean nether = i == NETHER;

                step("rules at y=" + y);
                // ---- Water evaporates in the Nether band (vanilla bucket path and NeoForge FluidType) ----
                BlockPos waterPos = new BlockPos(400, y, z);
                onServer(server, () -> {
                    prepareSite(axis, waterPos);
                    boolean vaporizes = NeoForgeMod.WATER_TYPE.value()
                            .isVaporizedOnPlacement(axis, waterPos, new FluidStack(Fluids.WATER, 1000));
                    assertEquals(nether, vaporizes, "FluidType.isVaporizedOnPlacement at y=" + y);
                    BucketItem bucket = (BucketItem) Items.WATER_BUCKET;
                    // Pass no container so the vanilla ultraWarm branch decides (not the FluidType one).
                    assertTrue(bucket.emptyContents(null, axis, waterPos, null, null), "bucket empties at y=" + y);
                    assertEquals(!nether, axis.getBlockState(waterPos).is(Blocks.WATER),
                            "vanilla bucket water placed (or evaporated) at y=" + y);
                    // Container path (FluidType first) gives the same result.
                    axis.setBlockAndUpdate(waterPos, Blocks.AIR.defaultBlockState());
                    assertTrue(bucket.emptyContents(null, axis, waterPos, null, new ItemStack(Items.WATER_BUCKET)));
                    assertEquals(!nether, axis.getBlockState(waterPos).is(Blocks.WATER),
                            "NeoForge bucket water placed (or evaporated) at y=" + y);
                });

                // ---- Ice leaves no water, wet sponge dries ----
                BlockPos icePos = new BlockPos(408, y, z);
                onServer(server, () -> {
                    prepareSite(axis, icePos);
                    BlockState ice = Blocks.ICE.defaultBlockState();
                    axis.setBlockAndUpdate(icePos, ice);
                    Blocks.ICE.playerDestroy(axis, player, icePos, ice, null, ItemStack.EMPTY);
                    assertEquals(!nether, axis.getBlockState(icePos).is(Blocks.WATER), "broken ice turns to water at y=" + y);
                    axis.setBlockAndUpdate(icePos, Blocks.AIR.defaultBlockState());
                    axis.setBlockAndUpdate(icePos, Blocks.WET_SPONGE.defaultBlockState());
                    assertEquals(nether, axis.getBlockState(icePos).is(Blocks.SPONGE), "wet sponge dries at y=" + y);
                });

                // ---- Lava: fast and far in the Nether band, Overworld behaviour elsewhere ----
                onServer(server, () -> {
                    LavaFluid lava = (LavaFluid) Fluids.LAVA;
                    assertEquals(30, lava.getTickDelay(axis), "no fluid context means Overworld lava");
                    assertEquals(nether ? 10 : 30, AxisRules.withFluidY(y, () -> lava.getTickDelay(axis)), "tick delay y=" + y);
                    assertEquals(nether ? 1 : 2, AxisRules.withFluidY(y, () -> lava.getDropOff(axis)), "drop-off y=" + y);
                    assertEquals(nether ? 4 : 2, AxisRules.withFluidY(y, () -> lava.getSlopeFindDistance(axis)), "slope y=" + y);
                    assertEquals(AxisRules.FluidContext.NONE, AxisRules.FluidContext.current(), "context restored");
                });
                step("lava spread at y=" + y);
                BlockPos lavaPos = new BlockPos(440, y, z);
                int reach = onServerGet(server, () -> lavaReach(axis, lavaPos));
                assertEquals(nether ? 7 : 3, reach, "lava spread reach on a flat floor at y=" + y);

                // ---- Beds explode in the Nether and End bands ----
                BlockPos bedPos = new BlockPos(472, y, z);
                boolean bedSurvives = onServerGet(server, () -> {
                    prepareSite(axis, bedPos);
                    prepareSite(axis, bedPos.south());
                    axis.setBlockAndUpdate(bedPos, Blocks.RED_BED.defaultBlockState()
                            .setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.HEAD));
                    axis.setBlockAndUpdate(bedPos.south(), Blocks.RED_BED.defaultBlockState()
                            .setValue(BedBlock.FACING, Direction.NORTH).setValue(BedBlock.PART, BedPart.FOOT));
                    axis.getBlockState(bedPos).useWithoutItem(axis, player, hit(bedPos));
                    return axis.getBlockState(bedPos).is(Blocks.RED_BED);
                });
                assertEquals(idx != NETHER && idx != END, bedSurvives, "bed survives use at y=" + y);

                // ---- Respawn anchors work only in the Nether band ----
                BlockPos anchorPos = new BlockPos(504, y, z);
                boolean anchorSurvives = onServerGet(server, () -> {
                    prepareSite(axis, anchorPos);
                    axis.setBlockAndUpdate(anchorPos, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 2));
                    player.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    axis.getBlockState(anchorPos).useWithoutItem(axis, player, hit(anchorPos));
                    boolean survives = axis.getBlockState(anchorPos).is(Blocks.RESPAWN_ANCHOR);
                    if (nether) {
                        assertEquals(anchorPos, player.getRespawnPosition(), "anchor sets spawn in the Nether band");
                    }
                    player.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    return survives;
                });
                assertEquals(nether, anchorSurvives, "anchor survives use at y=" + y);

                // ---- Piglins and hoglins zombify outside the Nether band ----
                onServer(server, () -> {
                    Piglin piglin = EntityType.PIGLIN.create(axis);
                    Hoglin hoglin = EntityType.HOGLIN.create(axis);
                    assertNotNull(piglin);
                    assertNotNull(hoglin);
                    piglin.setPos(536.5, y, z + 0.5);
                    hoglin.setPos(536.5, y, z + 0.5);
                    assertEquals(!nether, piglin.isConverting(), "piglin converting at y=" + y);
                    assertEquals(!nether, hoglin.isConverting(), "hoglin converting at y=" + y);
                });

                // ---- Monster spawn darkness: Nether light rule only in the Nether band ----
                step("spawn light at y=" + y);
                BlockPos darkPos = new BlockPos(568, y, z);
                Object pin = new Object();
                AxisReadiness.pinBox(axis, pin, (568 >> 4) - 1, (568 >> 4) + 1, (y >> 4) - 1, (y >> 4) + 1, (z >> 4) - 1, (z >> 4) + 1)
                        .get(120, TimeUnit.SECONDS);
                try {
                    onServer(server, () -> buildDimRoom(axis, darkPos));
                    waitUntil(server, () -> axis.getBrightness(LightLayer.BLOCK, darkPos) == 5
                            && axis.getBrightness(LightLayer.SKY, darkPos) == 0, 30_000,
                            "dim room light at y=" + y);
                    boolean dark = onServerGet(server, () -> Monster.isDarkEnoughToSpawn(axis, darkPos, axis.getRandom()));
                    assertEquals(nether, dark, "block light 5 allows monsters only in the Nether band, y=" + y);
                } finally {
                    AxisReadiness.unpin(axis, pin);
                }
            }

            step("weather");
            // ---- Weather: rain only in the Overworld band ----
            // The Axis world's weather reads the primary (Overworld) level data.
            onServer(server, () -> server.overworld().setWeatherParameters(0, 12000, true, false));
            waitUntil(server, () -> axis.isRaining(), 30_000, "rain starts");
            int[] rainy = onServerGet(server, () -> findRainyColumn(axis));
            assertNotNull(rainy, "found a rainy open-sky surface column");
            int rx = rainy[0], rz = rainy[1], surface = rainy[2];
            onServer(server, () -> {
                BlockPos ground = new BlockPos(rx, surface, rz);
                assertTrue(axis.isRainingAt(ground), "rains on the Overworld surface at " + ground);
                for (int y : YS) {
                    if (y == 64) continue; // the Overworld sample is the surface above
                    BlockPos pos = new BlockPos(rx, y, rz);
                    AxisReadiness.ensureLoadedSync(axis, pos, 0);
                    boolean vanillaWouldRain = axis.canSeeSky(pos)
                            && axis.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() <= pos.getY()
                            && axis.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN;
                    AxisMundi.LOGGER.info("[AxisBandRulesTest] y={} vanilla rain checks would pass: {}", y, vanillaWouldRain);
                    assertFalse(axis.isRainingAt(pos), "no rain at y=" + y);
                }
            });

            // ---- Hidden vanilla source levels keep their own dimension rules ----
            onServer(server, () -> {
                ServerLevel nether = AxisWorlds.sourceNether(server);
                ServerLevel overworld = AxisWorlds.sourceOverworld(server);
                LavaFluid lava = (LavaFluid) Fluids.LAVA;
                assertEquals(10, lava.getTickDelay(nether));
                assertEquals(30, lava.getTickDelay(overworld));
                assertTrue(NeoForgeMod.WATER_TYPE.value().isVaporizedOnPlacement(nether, BlockPos.ZERO, new FluidStack(Fluids.WATER, 1000)));
                assertFalse(NeoForgeMod.WATER_TYPE.value().isVaporizedOnPlacement(overworld, BlockPos.ZERO, new FluidStack(Fluids.WATER, 1000)));
                Piglin netherPiglin = EntityType.PIGLIN.create(nether);
                netherPiglin.setPos(0, 300, 0); // a Y that would convert in the Axis world
                assertFalse(netherPiglin.isConverting());
            });

            onServer(server, () -> server.getPlayerList().remove(player));
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            try {
                server.stopAndJoin();
            } catch (Throwable stop) {
                if (failure == null) throw stop;
                failure.addSuppressed(stop);
            }
        }
    }

    private static void step(String what) {
        AxisMundi.LOGGER.info("[AxisBandRulesTest] {}", what);
    }

    /** Review round 1: void damage cutoff (S4), Axis snow stays snow (S6), phantoms by band (S3). */
    @Test
    void voidDamageSnowAndPhantoms(@TempDir Path tempDir) throws Exception {
        TestServer server = TestServer.boot(tempDir, WORLD_SEED + 1);
        Throwable failure = null;
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            step("void damage");
            onServer(server, () -> {
                for (double y : new double[]{-460.0, -463.9, -470.0, -1000.0}) {
                    Zombie zombie = EntityType.ZOMBIE.create(axis);
                    assertNotNull(zombie);
                    zombie.setPos(0.5, y, 0.5);
                    float before = zombie.getHealth();
                    zombie.baseTick();
                    boolean hurt = zombie.getHealth() < before;
                    assertEquals(y < AxisBands.VOID_DAMAGE_Y, hurt, "void damage at y=" + y);
                }
            });

            step("snow classification");
            onServer(server, () -> {
                Biome hills = axis.registryAccess().registryOrThrow(Registries.BIOME).getOrThrow(Biomes.WINDSWEPT_HILLS);
                assertTrue(hills.getBaseTemperature() >= 0.15F, "windswept hills is the case Chunks3 turns to rain");
                assertEquals(Biome.Precipitation.SNOW,
                        io.github.pirut.chunks3.CubicWeather.precipitation(axis, hills, Biome.Precipitation.SNOW),
                        "Axis keeps vanilla's altitude snow");
            });

            step("snow accumulates on an Overworld-band peak");
            int[] cold = onServerGet(server, () -> findColdSpot(server));
            assertNotNull(cold, "found a column cold enough to snow at Y 301");
            BlockPos peak = new BlockPos(cold[0], 300, cold[1]);
            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, peak, 1);
                axis.setBlockAndUpdate(peak, Blocks.STONE.defaultBlockState());
                for (int dy = 1; dy <= 3; dy++) axis.setBlockAndUpdate(peak.above(dy), Blocks.AIR.defaultBlockState());
                server.overworld().setWeatherParameters(0, 12000, true, false);
            });
            waitUntil(server, axis::isRaining, 30_000, "rain starts");
            boolean snowed = onServerGet(server, () -> {
                assertEquals(peak.above(), axis.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, peak),
                        "the stone peak is the column top");
                axis.tickPrecipitation(new BlockPos(peak.getX(), 0, peak.getZ()));
                return axis.getBlockState(peak.above()).is(Blocks.SNOW);
            });
            assertTrue(snowed, "snow settles at Y 301 at " + cold[0] + ", " + cold[1]);
            onServer(server, () -> server.overworld().setWeatherParameters(12000, 0, false, false));

            step("phantoms by band");
            ServerPlayer player = loginMockPlayer(server, UUID.fromString("44444444-2222-3333-4444-555555555555"), "Phantoms");
            onServer(server, () -> {
                server.overworld().setDayTime(18000L);
                player.getStats().setValue(player, Stats.CUSTOM.get(Stats.TIME_SINCE_REST), Integer.MAX_VALUE);
            });
            tickServer(server, 3);
            int[] rainy = onServerGet(server, () -> findRainyColumn(axis));
            assertNotNull(rainy, "found an open-sky surface column");
            int[][] spots = {
                    {rainy[0], -350, rainy[1]}, {rainy[0], -150, rainy[1]}, {rainy[0], rainy[2], rainy[1]},
                    {rainy[0], 480, rainy[1]}, {rainy[0], 700, rainy[1]}};
            boolean[] expected = {false, false, true, true, false};
            for (int i = 0; i < spots.length; i++) {
                int[] spot = spots[i];
                int spawned = onServerGet(server, () -> {
                    BlockPos at = new BlockPos(spot[0], spot[1], spot[2]);
                    AxisReadiness.ensureLoadedSync(axis, at, 1);
                    AxisReadiness.ensureLoadedSync(axis, at.above(27), 2);
                    player.teleportTo(axis, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
                    int total = 0;
                    for (int attempt = 0; attempt < 30; attempt++) {
                        total += new PhantomSpawner().tick(axis, true, false);
                    }
                    for (Phantom phantom : axis.getEntitiesOfClass(Phantom.class, new net.minecraft.world.phys.AABB(at).inflate(64))) {
                        phantom.discard();
                    }
                    return total;
                });
                step("phantoms at y=" + spot[1] + ": " + spawned);
                assertEquals(expected[i], spawned > 0, "phantoms spawn for a player at y=" + spot[1]);
            }
            onServer(server, () -> server.getPlayerList().remove(player));
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            try {
                server.stopAndJoin();
            } catch (Throwable stop) {
                if (failure == null) throw stop;
                failure.addSuppressed(stop);
            }
        }
    }

    /** {x, z} of a column whose biome is cold enough to snow at Y 301, read from the source biome source. */
    private static int[] findColdSpot(TestServer server) {
        ServerLevel source = AxisWorlds.sourceOverworld(server);
        var biomes = source.getChunkSource().getGenerator().getBiomeSource();
        var sampler = source.getChunkSource().randomState().sampler();
        for (int r = 0; r <= 4096; r += 64) {
            for (int x = -r; x <= r; x += 64) {
                for (int z = -r; z <= r; z += 64) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
                    var holder = biomes.getNoiseBiome(x >> 2, 301 >> 2, z >> 2, sampler);
                    Biome biome = holder.value();
                    if (biome.hasPrecipitation() && !biome.warmEnoughToRain(new BlockPos(x, 301, z))) {
                        AxisMundi.LOGGER.info("[AxisBandRulesTest] cold spot {} {} {}", x, z, holder.getRegisteredName());
                        return new int[]{x, z, 0};
                    }
                }
            }
        }
        return null;
    }

    private static void tickServer(TestServer server, int ticks) throws Exception {
        int start = server.getTickCount();
        long deadline = System.currentTimeMillis() + 120_000;
        while (server.getTickCount() < start + ticks) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for " + ticks + " server ticks");
            Thread.sleep(20);
        }
    }

    /** The client-only mixins are woven into their targets (class loaded, not initialised). Client dist only. */
    @Test
    void clientBlendMixinsApply() throws Exception {
        // FML's JUnit target is always a dedicated server, so this reports as skipped there.
        Assumptions.assumeTrue(FMLEnvironment.dist == Dist.CLIENT, "client mixins only weave on a client dist");
        String[][] expected = {
                {"net.minecraft.client.multiplayer.ClientLevel", "axismundi$effectsByBand", "axismundi$skyColorByBand", "axismundi$starsByBand"},
                {"net.minecraft.client.renderer.FogRenderer", "axismundi$fogColorByBand", "axismundi$fogStartByBand", "axismundi$fogEndByBand"},
                {"net.minecraft.client.renderer.LightTexture", "axismundi$ambientByBand", "axismundi$towardEndLightmap"},
                {"net.minecraft.client.renderer.LevelRenderer", "axismundi$rainOnlyInOverworldBand"},
                {"net.minecraft.world.level.Level", "axismundi$weatherByBand", "axismundi$rainOnlyInOverworldBand"},
        };
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (String[] row : expected) {
            Class<?> type = Class.forName(row[0], false, loader);
            List<String> names = Arrays.stream(type.getDeclaredMethods()).map(Method::getName).toList();
            for (int k = 1; k < row.length; k++) {
                String handler = row[k];
                assertTrue(names.stream().anyMatch(n -> n.contains(handler)), row[0] + " is missing " + handler);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }

    /** Stone floor under a 5x3x5 air pocket around {@code pos}. Server thread. */
    private static void prepareSite(ServerLevel axis, BlockPos pos) {
        AxisReadiness.ensureLoadedSync(axis, pos, 1);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                axis.setBlockAndUpdate(pos.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 2; dy++) {
                    axis.setBlockAndUpdate(pos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /**
     * Places a lava source on a flat stone floor walled in by air and runs fluid ticks by hand until it settles.
     * Returns how many blocks the lava spread along +X. Nether lava (drop-off 1) reaches 7, Overworld lava 3.
     */
    private static int lavaReach(ServerLevel axis, BlockPos source) {
        int r = 9;
        AxisReadiness.ensureLoadedSync(axis, source, 1);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                axis.setBlockAndUpdate(source.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                for (int dy = 0; dy <= 2; dy++) {
                    axis.setBlockAndUpdate(source.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        axis.setBlockAndUpdate(source, Blocks.LAVA.defaultBlockState());
        for (int pass = 0; pass < 24; pass++) {
            List<BlockPos> fluid = new ArrayList<>();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = source.offset(dx, 0, dz);
                    if (!axis.getFluidState(p).isEmpty()) fluid.add(p);
                }
            }
            for (BlockPos p : fluid) {
                FluidState state = axis.getFluidState(p);
                if (!state.isEmpty()) state.tick(axis, p);
            }
        }
        int reach = 0;
        for (int dx = 1; dx <= r; dx++) {
            if (axis.getFluidState(source.offset(dx, 0, 0)).is(Fluids.FLOWING_LAVA)) reach = dx;
        }
        return reach;
    }

    /** A sealed 3x3x3 stone room with a level-6 light block beside {@code pos}, so pos has block light 5. */
    private static void buildDimRoom(ServerLevel axis, BlockPos pos) {
        AxisReadiness.ensureLoadedSync(axis, pos, 1);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean shell = Math.abs(dx) == 2 || Math.abs(dy) == 2 || Math.abs(dz) == 2;
                    axis.setBlockAndUpdate(pos.offset(dx, dy, dz),
                            shell ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                }
            }
        }
        axis.setBlockAndUpdate(pos.east(), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 6));
    }

    /** An open-sky Overworld surface column where the biome rains, as {x, z, surfaceY}. */
    private static int[] findRainyColumn(ServerLevel axis) {
        // Columns the earlier steps already loaded first, then a few more.
        int[][] candidates = {{400, 400}, {400, 432}, {400, 464}, {400, 496}, {400, 528}, {0, 0}, {64, 64}, {-64, 64}, {128, 0}, {0, 128}};
        for (int[] c : candidates) {
            BlockPos probe = new BlockPos(c[0], 64, c[1]);
            AxisReadiness.ensureLoadedSync(axis, probe, 0);
            BlockPos top = axis.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, probe);
            if (top.getY() < AxisBands.OVERWORLD_MIN_Y || top.getY() > AxisBands.OVERWORLD_MAX_Y) continue;
            AxisReadiness.ensureLoadedSync(axis, top, 0);
            top = axis.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, probe);
            step("rain probe " + top + " biome " + axis.getBiome(top).unwrapKey().map(k -> k.location().toString()).orElse("?"));
            if (axis.canSeeSky(top) && axis.getBiome(top).value().getPrecipitationAt(top) == Biome.Precipitation.RAIN) {
                return new int[]{c[0], c[1], top.getY()};
            }
        }
        return null;
    }

    private static ServerPlayer loginMockPlayer(TestServer server, UUID uuid, String name) throws Exception {
        return onServerGet(server, () -> {
            CommonListenerCookie cookie = new CommonListenerCookie(
                    new GameProfile(uuid, name), 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            ServerPlayer player = server.getPlayerList().getPlayerForLogin(cookie.gameProfile(), cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
            var playChannels = ChannelAttributes.getOrCreateCommonChannels(connection, ConnectionProtocol.PLAY);
            playChannels.add(SpawnReady.TYPE.id());
            playChannels.add(CubePayloads.CubeData.TYPE.id());
            playChannels.add(CubePayloads.CubeUnload.TYPE.id());
            playChannels.add(CubePayloads.BlockChanges.TYPE.id());
            playChannels.add(CubePayloads.ColumnTops.TYPE.id());
            playChannels.add(CubePayloads.FarRequest.TYPE.id());
            playChannels.add(CubePayloads.FarColumnData.TYPE.id());
            playChannels.add(CubePayloads.FarScale.TYPE.id());
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            return player;
        });
    }

    private static void onServer(TestServer server, Runnable action) throws Exception {
        onServerGet(server, () -> {
            action.run();
            return null;
        });
    }

    private static <T> T onServerGet(TestServer server, java.util.concurrent.Callable<T> action) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(action.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return f.get(120, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof AssertionError ae) throw ae;
            throw e;
        }
    }

    private static void waitUntil(TestServer server, BooleanSupplier condition, long timeoutMs, String message) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (onServerGet(server, condition::getAsBoolean)) return;
            Thread.sleep(25);
        }
        fail("Timed out: " + message);
    }

    /** Minimal headless MinecraftServer booting the Axis Mundi preset (same as AxisCoreIntegrationTest's). */
    private static final class TestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private volatile boolean ready;

        static TestServer boot(Path saveRoot, long seed) throws Exception {
            LevelStorageSource source = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess("axis-band-rules-test");
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            packs.reload();

            Dynamic<?> existingData = access.hasWorldData() ? access.getDataTag() : null;
            WorldDataConfiguration dataConfig = existingData != null
                    ? LevelStorageSource.readDataConfig(existingData)
                    : new WorldDataConfiguration(
                            new DataPackConfig(new ArrayList<>(packs.getAvailableIds()), List.of()),
                            FeatureFlags.REGISTRY.allFlags());
            WorldLoader.PackConfig packConfig = new WorldLoader.PackConfig(packs, dataConfig, false, true);
            WorldLoader.InitConfig initConfig = new WorldLoader.InitConfig(packConfig, Commands.CommandSelection.DEDICATED, 4);

            WorldStem stem = Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(
                    initConfig,
                    context -> {
                        Registry<LevelStem> stemRegistry = context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM);
                        if (existingData != null) {
                            LevelDataAndDimensions loaded = LevelStorageSource.getLevelDataAndDimensions(
                                    existingData, context.dataConfiguration(), stemRegistry, context.datapackWorldgen());
                            return new WorldLoader.DataLoadOutput<>(loaded.worldData(), loaded.dimensions().dimensionsRegistryAccess());
                        }
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis Band Rules Test", GameType.SURVIVAL, false, Difficulty.NORMAL, true, rules, context.dataConfiguration());
                        WorldOptions options = new WorldOptions(seed, true, false);
                        WorldDimensions dims = context.datapackWorldgen()
                                .registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(AxisWorlds.PRESET)
                                .value()
                                .createWorldDimensions();
                        var ops = RegistryOps.create(NbtOps.INSTANCE, context.datapackWorldgen());
                        dims = WorldDimensions.CODEC.encoder().encodeStart(ops, dims)
                                .flatMap(encoded -> WorldDimensions.CODEC.decoder().parse(ops, encoded))
                                .result()
                                .orElse(dims);
                        WorldDimensions.Complete complete = dims.bake(stemRegistry);
                        Lifecycle lifecycle = complete.lifecycle().add(context.datapackWorldgen().allRegistriesLifecycle());
                        return new WorldLoader.DataLoadOutput<>(
                                new PrimaryLevelData(settings, options, complete.specialWorldProperty(), lifecycle),
                                complete.dimensionsRegistryAccess());
                    },
                    WorldStem::new,
                    Util.backgroundExecutor(),
                    executor
            )).get(120, TimeUnit.SECONDS);

            AtomicReference<Throwable> bootError = new AtomicReference<>();
            TestServer server = MinecraftServer.spin(thread -> {
                thread.setUncaughtExceptionHandler((t, e) -> bootError.set(e));
                return new TestServer(thread, access, packs, stem);
            });
            long deadline = System.currentTimeMillis() + 120_000;
            while (!server.ready && server.isRunning() && bootError.get() == null) {
                if (System.currentTimeMillis() > deadline) {
                    server.stopAndJoin();
                    fail("Timed out waiting for TestServer to finish initServer");
                }
                Thread.sleep(25);
            }
            if (bootError.get() != null) throw new AssertionError("TestServer failed during boot", bootError.get());
            assertTrue(server.ready, "TestServer did not reach ready state");
            return server;
        }

        private TestServer(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem) {
            super(thread, access, packs, stem, Proxy.NO_PROXY, DataFixers.getDataFixer(),
                    NO_SERVICES, LoggerChunkProgressListener::createFromGameruleRadius);
            this.access = access;
        }

        @Override
        protected boolean initServer() {
            PlayerList pl = new PlayerList(this, this.registries(), this.playerDataStorage, 8) {};
            pl.setViewDistance(2);
            pl.setSimulationDistance(2);
            this.setPlayerList(pl);
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerAboutToStart(this);
            this.loadLevel();
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerStarting(this);
            this.ready = true;
            return true;
        }

        void stopAndJoin() throws InterruptedException, IOException {
            this.halt(false);
            Thread thread = this.getRunningThread();
            if (thread != null) {
                thread.join(60_000);
                if (thread.isAlive()) fail("Server thread still alive after 60s stop");
            }
            this.access.close();
        }

        @Override public int getOperatorUserPermissionLevel() { return 4; }
        @Override public int getFunctionCompilationLevel() { return 4; }
        @Override public boolean shouldRconBroadcast() { return false; }
        @Override public boolean isDedicatedServer() { return true; }
        @Override public int getRateLimitPacketsPerSecond() { return 0; }
        @Override public boolean isEpollEnabled() { return false; }
        @Override public boolean isCommandBlockEnabled() { return true; }
        @Override public boolean isPublished() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
        @Override public boolean isSingleplayerOwner(GameProfile profile) { return false; }
        @Override public SampleLogger getTickTimeLogger() { return sampleLogger; }
        @Override public boolean isTickTimeLoggingEnabled() { return false; }
        @Override public SystemReport fillServerSystemReport(SystemReport report) { return report; }
    }
}
