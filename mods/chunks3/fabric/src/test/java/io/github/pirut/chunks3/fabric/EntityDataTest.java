package io.github.pirut.chunks3.fabric;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class EntityDataTest {
    @Test void portalRecordsSurviveReloadWithoutInventingHistoricalCoordinates() {
        EntityData first = new EntityData();
        CompoundTag oldPlayer = new CompoundTag(); oldPlayer.putString("unrelated", "keep");
        first.load(oldPlayer);
        assertTrue(first.get().isEmpty());
        CompoundTag portal = new CompoundTag();
        portal.putInt("X", -123); portal.putInt("Y", -900); portal.putInt("Z", 456);
        portal.putString("chunks3:origin", "earthplatform:cubic");
        first.get().put("earthplatform:aether_return", portal);
        first.save(oldPlayer);
        EntityData reopened = new EntityData(); reopened.load(oldPlayer);
        assertEquals(first.get(), reopened.get());
        assertEquals("keep", oldPlayer.getString("unrelated"));
        reopened.get().remove("earthplatform:aether_return");
        reopened.save(oldPlayer);
        EntityData third = new EntityData(); third.load(oldPlayer);
        assertTrue(third.get().isEmpty());
        assertTrue(first.get().contains("earthplatform:aether_return"), "copies do not alias across entities or disk");
    }
}
