package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Reg;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;

/** Player weapons, armour plug-ins, vehicles and more turrets. */
public final class GearContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static void init() {}

    private GearContent() {}
}
