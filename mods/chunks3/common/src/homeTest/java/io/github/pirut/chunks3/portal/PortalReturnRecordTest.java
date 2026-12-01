package io.github.pirut.chunks3.portal;

import static org.junit.jupiter.api.Assertions.*;
import io.github.pirut.chunks3.compat.PortalReturn;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import org.junit.jupiter.api.Test;

public class PortalReturnRecordTest {
    @Test void oldCoordinatesRemainReadableAndOnlySuccessfulCompletionConsumes() {
        for (String key : new String[]{PortalReturn.AETHER_RETURN, "earthplatform:twilight_return", "pirutcompat:otherside_return"}) {
            CompoundTag data = new CompoundTag();
            var legacy = NbtUtils.writeBlockPos(new BlockPos(-123, -900, 456));
            data.put(key, legacy);
            CompoundTag disk = data.copy();
            assertEquals(new BlockPos(-123, -900, 456), NbtUtils.readBlockPos(disk, key).orElseThrow());
            assertEquals(data, disk, "reading legacy NBT preserves its coordinate-only shape");
            CompoundTag modern = new CompoundTag();
            modern.put("pos", legacy.copy());
            modern.putString("chunks3:origin", "earthplatform:cubic");
            modern.putUUID("chunks3:trip", UUID.randomUUID());
            disk.put(key, modern);
            PortalReturn.consume(disk, key, legacy);
            assertEquals(modern, disk.get(key), "completion of old trip cannot erase a newer departure");
            PortalReturn.consume(disk, key, modern.copy());
            assertFalse(disk.contains(key));
            assertEquals(legacy, data.get(key), "original snapshot stays unchanged");
        }
    }

    @Test void departureToSamePortalStillHasIndependentCompletionIdentity() {
        CompoundTag oldTrip = new CompoundTag();
        oldTrip.put("pos", NbtUtils.writeBlockPos(new BlockPos(1, 2, 3)));
        oldTrip.putString("chunks3:origin", "earthplatform:cubic");
        oldTrip.putUUID("chunks3:trip", UUID.randomUUID());
        CompoundTag newTrip = oldTrip.copy();
        newTrip.putUUID("chunks3:trip", UUID.randomUUID());
        CompoundTag data = new CompoundTag(); data.put("return", newTrip);
        PortalReturn.consume(data, "return", oldTrip);
        assertEquals(newTrip, data.get("return"));
    }

    @Test void pirutCompatPublicDescriptorsRemainAvailable() throws Exception {
        Class<?> level = net.minecraft.server.level.ServerLevel.class, entity = net.minecraft.world.entity.Entity.class;
        assertEquals(boolean.class, PortalReturn.class.getMethod("rememberIfEarth", String.class, level, entity, BlockPos.class).getReturnType());
        assertEquals(net.minecraft.world.level.portal.DimensionTransition.class,
                PortalReturn.class.getMethod("back", String.class, level, entity).getReturnType());
    }
}
