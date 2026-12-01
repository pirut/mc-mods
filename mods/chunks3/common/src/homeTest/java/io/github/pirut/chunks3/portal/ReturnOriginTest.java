package io.github.pirut.chunks3.portal;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/** Same contract compiled and executed by both loader projects. No global Cubic registrations. */
public class ReturnOriginTest {
    private static ResourceKey<Level> key(String id) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
    }
    private static final ResourceKey<Level> EARTH = key("earthplatform:cubic"), AXIS = key("axismundi:overworld");

    @Test void explicitOriginsIgnoreRegistrationOrder() {
        for (var order : List.of(List.of(EARTH, AXIS), List.of(AXIS, EARTH))) {
            for (var origin : order) {
                Set<String> tags = new HashSet<>();
                ReturnOrigin.remember(tags, origin);
                assertEquals(origin, ReturnOrigin.resolve(tags, true, order));
            }
        }
    }

    @Test void vanillaTagsSurviveSavingAndOriginReplacement() {
        Set<String> tags = new HashSet<>(Set.of("custom_role", CubicPortals.HOME_TAG));
        ReturnOrigin.remember(tags, AXIS);
        ReturnOrigin.remember(tags, EARTH);
        // Vanilla's Tags field persists these strings without a loader-specific attachment.
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        tags.forEach(tag -> list.add(net.minecraft.nbt.StringTag.valueOf(tag)));
        CompoundTag saved = new CompoundTag();
        saved.put("Tags", list);
        Set<String> restored = new HashSet<>();
        saved.copy().getList("Tags", net.minecraft.nbt.Tag.TAG_STRING).forEach(tag -> restored.add(tag.getAsString()));
        assertEquals(EARTH, ReturnOrigin.resolve(restored, true, List.of(AXIS, EARTH)));
        ReturnOrigin.clear(restored);
        assertEquals(Set.of("custom_role", CubicPortals.HOME_TAG), restored);
    }

    @Test void legacyEarthAndStandaloneOnlyResolveWhenUnambiguous() {
        assertEquals(EARTH, ReturnOrigin.resolve(Set.of(), true, List.of(EARTH)));
        assertEquals(AXIS, ReturnOrigin.resolve(Set.of(), true, List.of(AXIS)));
        for (var order : List.of(List.of(EARTH, AXIS), List.of(AXIS, EARTH)))
            assertNull(ReturnOrigin.resolve(Set.of(), true, order));
        assertNull(ReturnOrigin.resolve(Set.of(), true, List.of()));
        assertNull(ReturnOrigin.resolve(Set.of(), false, List.of(EARTH)));
    }

    @Test void invalidExplicitOriginsNeverUseLegacyFallback() {
        for (String id : List.of("", "bad id", "missing:level"))
            assertNull(ReturnOrigin.resolve(Set.of(ReturnOrigin.PREFIX + id), true, List.of(EARTH)));
        assertNull(ReturnOrigin.resolve(Set.of(ReturnOrigin.PREFIX + EARTH.location(), ReturnOrigin.PREFIX + AXIS.location()),
                true, List.of(EARTH, AXIS)));
        assertNull(ReturnOrigin.resolve(Set.of(ReturnOrigin.PREFIX + EARTH.location()), true, List.of(AXIS)));
    }
}
