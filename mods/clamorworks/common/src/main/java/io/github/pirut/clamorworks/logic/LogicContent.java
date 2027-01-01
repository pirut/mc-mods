package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Reg;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;

/** Signal cable, sensors, the ledger and the map. */
public final class LogicContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static void init() {}

    private LogicContent() {}
}
