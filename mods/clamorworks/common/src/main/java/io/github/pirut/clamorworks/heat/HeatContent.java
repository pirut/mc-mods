package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.Reg;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;

/** Tuning plates, oil in depth and the ember reactor. */
public final class HeatContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static void init() {}

    private HeatContent() {}
}
