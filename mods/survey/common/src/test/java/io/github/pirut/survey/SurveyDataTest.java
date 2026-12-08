package io.github.pirut.survey;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SurveyDataTest {
    @Test
    void tallPositionsSurviveASave() {
        // High ground and deep ground: all past the 12 bits of Y a packed long keeps.
        for (BlockPos pos : new BlockPos[]{new BlockPos(9000000, 8900, -3000000), new BlockPos(-7000000, 6300, 130000),
                new BlockPos(-1000000, -3000, -1900000), new BlockPos(1, 64, -1)}) {
            CompoundTag t = new CompoundTag();
            SurveyData.putPos(t, pos);
            assertEquals(pos, SurveyData.getPos(t));
        }
    }

    @Test
    void oldSavesStillLoad() {
        BlockPos pos = new BlockPos(-1000000, 500, -1900000);
        CompoundTag t = new CompoundTag();
        t.putLong("pos", pos.asLong());
        assertEquals(pos, SurveyData.getPos(t));
    }
}
