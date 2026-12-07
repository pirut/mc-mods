package io.github.pirut.chunks3.config;

import com.google.common.collect.ImmutableList;
import io.github.pirut.chunks3.far.Far;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import me.jellysquid.mods.sodium.client.gui.options.OptionFlag;
import me.jellysquid.mods.sodium.client.gui.options.OptionGroup;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpact;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.OptionPage;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlValueFormatter;
import me.jellysquid.mods.sodium.client.gui.options.control.CyclingControl;
import me.jellysquid.mods.sodium.client.gui.options.control.SliderControl;
import me.jellysquid.mods.sodium.client.gui.options.control.TickBoxControl;
import me.jellysquid.mods.sodium.client.gui.options.storage.OptionStorage;
import net.minecraft.network.chat.Component;

/**
 * A Chunks3 page in Embeddium's Video Settings (Embeddium 0.3.31, Sodium's Forge port for Minecraft 1.20.1, keeps
 * Sodium 0.5's option API): the far terrain's distance, sharpness, smoothing, frame rate to hold and textured levels,
 * and the engine's switches. The Forge glue adds the page through Embeddium's event, and only when Embeddium is
 * installed, so nothing here loads without it. The values are the same ones the config screen and the pause menu use.
 */
public final class SodiumOptions {
    private SodiumOptions() {}

    /** Settings are saved as each option is applied, so the storage itself holds nothing. */
    private static final OptionStorage<Object> STORAGE = new OptionStorage<>() {
        private final Object data = new Object();
        @Override public Object getData() { return data; }
        @Override public void save() { Chunks3Config.save(); }
    };

    public static void addPage(List<OptionPage> pages) { pages.add(page()); }

    public static OptionPage page() {
        ImmutableList.Builder<OptionGroup> groups = ImmutableList.builder();
        var far = OptionGroup.createBuilder()
                .add(integer("chunks3.sodium.distance", "chunks3.configuration.farDetail.tooltip", Chunks3Config.FAR_DETAIL::get,
                        Chunks3Config::setDetail, 4, Far.MAX_DETAIL, 1, value -> Component.literal(distance(value)), OptionImpact.HIGH, false))
                .add(OptionImpl.createBuilder(Chunks3Config.Sharpness.class, STORAGE)
                        .setName(Component.translatable("chunks3.sodium.sharpness"))
                        .setTooltip(Component.translatable("chunks3.configuration.farSharpness.tooltip"))
                        .setControl(option -> new CyclingControl<>(option, Chunks3Config.Sharpness.class,
                                java.util.Arrays.stream(Chunks3Config.Sharpness.values()).map(Chunks3Config.Sharpness::getTranslatedName).toArray(Component[]::new)))
                        .setBinding((data, value) -> Chunks3Config.setSharpness(value), data -> Chunks3Config.FAR_SHARPNESS.get())
                        .setImpact(OptionImpact.HIGH).build())
                .add(OptionImpl.createBuilder(Chunks3Config.FarSmooth.class, STORAGE)
                        .setName(Component.translatable("chunks3.sodium.smooth"))
                        .setTooltip(Component.translatable("chunks3.configuration.farSmooth.tooltip"))
                        .setControl(option -> new CyclingControl<>(option, Chunks3Config.FarSmooth.class,
                                java.util.Arrays.stream(Chunks3Config.FarSmooth.values()).map(Chunks3Config.FarSmooth::getTranslatedName).toArray(Component[]::new)))
                        .setBinding((data, value) -> Chunks3Config.setSmooth(value), data -> Chunks3Config.FAR_SMOOTH.get())
                        .setImpact(OptionImpact.LOW).build())
                .add(integer("chunks3.sodium.targetFps", "chunks3.configuration.farTargetFps.tooltip", () -> Chunks3Config.FAR_TARGET_FPS.get() / 5 * 5,
                        Chunks3Config::setTargetFps, 0, 240, 5,
                        value -> value == 0 ? Component.translatable("options.off") : Component.translatable("options.framerate", value), OptionImpact.VARIES, false))
                .add(integer("chunks3.sodium.texturedLevels", "chunks3.configuration.farTexturedLevels.tooltip", Chunks3Config.FAR_TEXTURED_LEVELS::get,
                        Chunks3Config::setTexturedLevels, 0, Far.MAX_LEVEL, 1, value -> Component.literal(Integer.toString(value)), OptionImpact.MEDIUM, true))
                .add(integer("chunks3.sodium.zoomPatchRadius", "chunks3.configuration.zoomPatchRadius.tooltip", Chunks3Config.ZOOM_PATCH_RADIUS::get,
                        Chunks3Config::setZoomPatchRadius, Chunks3Config.ZOOM_PATCH_RADIUS.min(), Chunks3Config.ZOOM_PATCH_RADIUS.max(), 4,
                        value -> Component.literal(value + " blocks"), OptionImpact.MEDIUM, false));
        toggles(far, EngineToggles.Group.FAR_TERRAIN);
        groups.add(far.build());
        var nearby = OptionGroup.createBuilder();
        if (toggles(nearby, EngineToggles.Group.NEARBY_BLOCKS)) groups.add(nearby.build());
        var compatibility = OptionGroup.createBuilder();
        if (toggles(compatibility, EngineToggles.Group.COMPATIBILITY)) groups.add(compatibility.build());
        return new OptionPage(Component.translatable("chunks3.sodium.page"), groups.build());
    }

    /** A group's switches, each read when the game starts, so each carries the restart flag. */
    private static boolean toggles(OptionGroup.Builder group, EngineToggles.Group heading) {
        boolean added = false;
        for (EngineToggles.Toggle toggle : EngineToggles.of(heading)) {
            group.add(OptionImpl.createBuilder(Boolean.class, STORAGE)
                    .setName(Component.translatable(toggle.langKey()))
                    .setTooltip(Component.translatable(toggle.langKey() + ".tooltip"))
                    .setControl(TickBoxControl::new)
                    .setBinding((data, value) -> Chunks3Config.setToggle(toggle, value), data -> EngineToggles.get(toggle))
                    .setImpact(OptionImpact.VARIES)
                    .setFlags(OptionFlag.REQUIRES_GAME_RESTART)
                    .build());
            added = true;
        }
        return added;
    }

    private static OptionImpl<Object, Integer> integer(String name, String tooltip, Supplier<Integer> get, Consumer<Integer> set,
                                                       int min, int max, int step, ControlValueFormatter format, OptionImpact impact, boolean restart) {
        var builder = OptionImpl.createBuilder(Integer.class, STORAGE)
                .setName(Component.translatable(name)).setTooltip(Component.translatable(tooltip))
                .setControl(option -> new SliderControl(option, min, max, step, format))
                .setBinding((data, value) -> set.accept(value), data -> get.get())
                .setImpact(impact);
        if (restart) builder.setFlags(OptionFlag.REQUIRES_GAME_RESTART);
        return builder.build();
    }

    /** The far distance as the config screen shows it: kilometres, with miles beside them. */
    static String distance(int detail) {
        int km = Chunks3Config.distanceKm(detail);
        return String.format(Locale.ROOT, "%d km (%d mi)", km, Math.round(km * 0.621371));
    }
}
