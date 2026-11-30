package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Only audited structures are laid out for far terrain: the villages and the pillager outpost. */
class FarStructuresAllowlistTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    @Test void onlyTheVillageAndOutpostSetsAreLaidOut() {
        Set<String> laidOut = new TreeSet<>(), left = new TreeSet<>();
        VanillaRegistries.createLookup().lookupOrThrow(Registries.STRUCTURE_SET).listElements().forEach(set ->
                (FarStructures.laidOut(set.value()) ? laidOut : left).add(set.key().location().toString()));
        assertEquals(Set.of("minecraft:villages", "minecraft:pillager_outposts"), laidOut);
        for (String excluded : new String[]{"minecraft:desert_pyramids", "minecraft:jungle_temples", "minecraft:ocean_monuments",
                "minecraft:ocean_ruins", "minecraft:woodland_mansions", "minecraft:shipwrecks", "minecraft:igloos", "minecraft:swamp_huts",
                "minecraft:ruined_portals", "minecraft:trail_ruins"}) assertTrue(left.contains(excluded), excluded + " is left out");
    }

    @Test void theAllowlistIsExactlyTheAuditedStructures() {
        assertEquals(6, FarStructures.ALLOWED.size());
        for (String id : new String[]{"village_plains", "village_desert", "village_savanna", "village_snowy", "village_taiga", "pillager_outpost"})
            assertTrue(FarStructures.allowed(ResourceLocation.withDefaultNamespace(id)), id);
        for (String id : new String[]{"jungle_pyramid", "desert_pyramid", "monument", "ocean_ruin_cold", "mansion", "shipwreck", "igloo", "swamp_hut"})
            assertFalse(FarStructures.allowed(ResourceLocation.withDefaultNamespace(id)), id);
        assertFalse(FarStructures.allowed((ResourceLocation) null));
    }

    @Test void layoutKeysCarryTheSetAndChunkExactly() {
        for (int[] c : new int[][]{{0, 0, 0}, {5, -1, -1}, {63, 1_000_000, -2_000_000}, {12, -134_217_728, 134_217_727}}) {
            long key = FarStructures.key(c[0], c[1], c[2]);
            assertEquals(c[0], FarStructures.index(key));
            assertEquals(c[1], FarStructures.chunkX(key));
            assertEquals(c[2], FarStructures.chunkZ(key));
        }
    }
}
