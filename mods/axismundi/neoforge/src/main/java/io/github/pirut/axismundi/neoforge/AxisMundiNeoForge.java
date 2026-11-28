package io.github.pirut.axismundi.neoforge;

import io.github.pirut.axismundi.AxisMundi;
import net.neoforged.fml.common.Mod;

@Mod(AxisMundi.MOD_ID)
public final class AxisMundiNeoForge {
    public AxisMundiNeoForge() {
        AxisMundi.init("neoforge");
    }
}
