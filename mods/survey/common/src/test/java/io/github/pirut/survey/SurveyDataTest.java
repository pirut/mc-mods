package io.github.pirut.survey;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SurveyDataTest {
    @Test
    void tallPositionsSurviveASave() {
        // Everest's summit, Chimborazo, and a Dead Sea depth: all past the 12 bits of Y a packed long keeps.
        for (BlockPos pos : new BlockPos[]{new BlockPos(9675384, 8911, -3106551), new BlockPos(-6939888, 6323, 129377),
                new BlockPos(-1003947, -3000, -1903598), new BlockPos(1, 64, -1)}) {
            CompoundTag t = new CompoundTag();
            SurveyData.putPos(t, pos);
            assertEquals(pos, SurveyData.getPos(t));
        }
    }

    @Test
    void oldSavesStillLoad() {
        BlockPos pos = new BlockPos(-1003947, 505, -1903598);
        CompoundTag t = new CompoundTag();
        t.putLong("pos", pos.asLong());
        assertEquals(pos, SurveyData.getPos(t));
    }
}
