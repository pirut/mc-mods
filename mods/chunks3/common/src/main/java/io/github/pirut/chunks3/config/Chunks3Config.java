package io.github.pirut.chunks3.config;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.Far;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.network.chat.Component;

/**
 * Chunks3's player settings, in {@code config/chunks3-client.properties}: the far terrain's distance,
 * sharpness, frame rate to hold and textured levels, and the engine's player-facing on/off switches
 * (see {@link EngineToggles}). The screens (the config screen, Sodium's page, the pause menu) all
 * read and write these values. Distance and sharpness apply at once while playing; a switch read
 * when the game starts applies at the next start.
 *
 * <p>This is Earth Platform's {@code EarthConfig} for the engine's part, without Earth's own settings
 * and without a config library: the engine's code ported from Earth calls the same names here.
 * A {@code -Dchunks3.*} property given on the command line always wins over the file.
 */
public final class Chunks3Config {
    private Chunks3Config() {}

    /** An integer setting, kept in range. */
    public static final class IntValue {
        final String key;
        final int defaultValue, min, max;
        private volatile int value;

        IntValue(String key, int defaultValue, int min, int max) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.min = min;
            this.max = max;
            this.value = defaultValue;
        }

        public int get() { return value; }
        public void set(int value) { this.value = Math.clamp(value, min, max); }
        public int defaultValue() { return defaultValue; }
        public int min() { return min; }
        public int max() { return max; }
    }

    /** A boolean setting. */
    public static final class BooleanValue {
        final String key;
        final boolean defaultValue;
        private volatile boolean value;

        BooleanValue(String key, boolean defaultValue) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.value = defaultValue;
        }

        public boolean get() { return value; }
        public void set(boolean value) { this.value = value; }
        public boolean defaultValue() { return defaultValue; }
    }

    /** A choice among an enum's values. */
    public static final class EnumValue<E extends Enum<E>> {
        final String key;
        final E defaultValue;
        private final Class<E> type;
        private volatile E value;

        EnumValue(String key, E defaultValue, Class<E> type) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.type = type;
            this.value = defaultValue;
        }

        public E get() { return value; }
        public void set(E value) { this.value = value; }
        public E defaultValue() { return defaultValue; }
    }

    /**
     * Far terrain sharpness choices, as scales of the detail (see {@link Far#sharpness}): how close
     * coarser levels take over. Extreme and Ultra, past {@link Far#EXTREME_SCALE}, are for very
     * powerful computers.
     */
    public enum Sharpness {
        FAST(1.0), BALANCED(1.3), SHARP(1.6), SHARPEST(2.0), SHARPEST_PLUS(Far.EXTREME_SCALE), EXTREME(3.0), ULTRA(4.0);

        public final double scale;

        Sharpness(double scale) { this.scale = scale; }

        public Component getTranslatedName() { return Component.translatable(key("farSharpness." + name().toLowerCase(Locale.ROOT))); }
    }

    /**
     * Smooth far ground (see {@code FarMesher#smoothFor}): from 32-block voxels out the ground is drawn as a smooth
     * surface rather than stairs of voxels; the four finer levels, which show what players built, keep their blocks.
     * Off by default: far terrain is blocks all the way out, as Minecraft looks. Read as a world's far terrain starts.
     * A file saved while Cubic worlds were smooth by default ({@code cubic_worlds}) reads as off.
     */
    public enum FarSmooth {
        OFF(null), ON("true");

        /** The value of {@code -Dchunks3.far.smooth} it stands for; none for the default. */
        final String property;

        FarSmooth(String property) { this.property = property; }

        public Component getTranslatedName() { return Component.translatable(key("farSmooth." + name().toLowerCase(Locale.ROOT))); }
    }

    /** The far terrain's reach (see {@link Far#detail()}): 4 is about 37 km, 11 (the default) about 94 km, 48 about 397 km. */
    public static final IntValue FAR_DETAIL = new IntValue("farDetail", Far.DEFAULT_DETAIL, 4, Far.MAX_DETAIL);
    public static final EnumValue<Sharpness> FAR_SHARPNESS = new EnumValue<>("farSharpness", Sharpness.BALANCED, Sharpness.class);
    public static final EnumValue<FarSmooth> FAR_SMOOTH = new EnumValue<>("farSmooth", FarSmooth.OFF, FarSmooth.class);
    /** A frame rate to hold, or 0 for off: sharpness steps down while the game runs slower (see {@code FarGovernor}). */
    public static final IntValue FAR_TARGET_FPS = new IntValue("farTargetFps", 0, 0, 240);
    /** How many far levels are drawn with block textures; coarser ones use flat colours. Read at start. */
    public static final IntValue FAR_TEXTURED_LEVELS = new IntValue("farTexturedLevels", Far.MAX_LEVEL, 0, Far.MAX_LEVEL);
    /** Radius in blocks of the real-cube zoom patch around the crosshair (16 to 128, clamped by server ceiling). Applies at once. */
    public static final IntValue ZOOM_PATCH_RADIUS = new IntValue("zoomPatchRadius", 96, 16, 128);

    public static final int DEFAULT_ZOOM_MAX_RADIUS = 128;
    public static final int DEFAULT_ZOOM_MAX_HEIGHT = 12;
    public static final int DEFAULT_ZOOM_BYTES_PER_PLAYER = 96 * 1024;
    public static final int DEFAULT_ZOOM_BYTES_PER_WORLD = 384 * 1024;
    /** Server admin toggle for real-cube zoom patches ({@code config/chunks3-server.properties}). */
    public static final BooleanValue SERVER_ZOOM_ENABLED = new BooleanValue("zoomCubesEnabled", true);
    /** Server ceiling on zoom patch radius in blocks ({@code config/chunks3-server.properties}). */
    public static final IntValue SERVER_ZOOM_MAX_RADIUS = new IntValue("zoomMaxPatchRadius", DEFAULT_ZOOM_MAX_RADIUS, 16, 128);
    /** Server ceiling on zoom tile height in cubes ({@code config/chunks3-server.properties}). */
    public static final IntValue SERVER_ZOOM_MAX_HEIGHT = new IntValue("zoomMaxTileHeight", DEFAULT_ZOOM_MAX_HEIGHT, 2, 16);
    /** Server zoom wire budget per player per tick in bytes ({@code config/chunks3-server.properties}). */
    public static final IntValue SERVER_ZOOM_BYTES_PER_PLAYER = new IntValue("zoomBytesPerTickPlayer", DEFAULT_ZOOM_BYTES_PER_PLAYER, 4 * 1024, 512 * 1024);
    /** Server zoom wire budget across the whole world per tick in bytes ({@code config/chunks3-server.properties}). */
    public static final IntValue SERVER_ZOOM_BYTES_PER_WORLD = new IntValue("zoomBytesPerTickWorld", DEFAULT_ZOOM_BYTES_PER_WORLD, 16 * 1024, 2 * 1024 * 1024);

    /** {@link #CHUNK_LOADER_CUBES}' default: about 70 forced chunks apart from each other, or a 20 by 20 forced area. */
    public static final int DEFAULT_CHUNK_LOADER_CUBES = 8192;
    /**
     * Most cubes chunk loaders may keep loaded while no player is near ({@code /forceload}, portal tickets, mods' chunk
     * loaders; see {@code ChunkTickets}). A server setting, in {@code config/chunks3-server.properties}.
     */
    public static final IntValue CHUNK_LOADER_CUBES = new IntValue("chunkLoaderCubeLimit", DEFAULT_CHUNK_LOADER_CUBES, 0, 262_144);

    private static final String FILE = "chunks3-client.properties", SERVER_FILE = "chunks3-server.properties";
    /**
     * Written to the settings file. A file without it is from when a distance past the default also widened every
     * level, and has its sharpness moved to match once (see {@link #keptSharpness}).
     */
    private static final String VERSION = "settingsVersion", CURRENT = "2";
    private static Path file;
    /** The command-line values, taken before this class sets any property. */
    private static final Properties COMMAND_LINE = new Properties();

    static {
        for (String key : List.of("chunks3.far.detail", "chunks3.far.textured", "chunks3.far.smooth", "chunks3.zoom.cubes.radius")) {
            String value = System.getProperty(key);
            if (value != null) COMMAND_LINE.setProperty(key, value);
        }
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) {
            String value = System.getProperty(toggle.systemProperty());
            if (value != null) COMMAND_LINE.setProperty(toggle.systemProperty(), value);
        }
    }

    /**
     * Reads the settings file and hands its values to the engine, before any class that reads them
     * initializes: each loader's entry point calls this first thing. A missing file leaves the defaults
     * and writes them out, so the file is there to edit.
     */
    public static synchronized void load(Path configDir) {
        file = configDir.resolve(FILE);
        Properties saved = new Properties();
        boolean found = Files.isRegularFile(file), read = false;
        if (found) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                saved.load(in);
                read = true;
            } catch (IOException | IllegalArgumentException failure) {
                Cubic.LOGGER.warn("Could not read {}; the defaults stand", file, failure);
            }
        }
        // The sharpness defaults to Fast, as the engine draws with no setting; the file's choice applies from the start.
        FAR_DETAIL.set(readInt(saved, FAR_DETAIL, COMMAND_LINE.getProperty("chunks3.far.detail")));
        FAR_TEXTURED_LEVELS.set(readInt(saved, FAR_TEXTURED_LEVELS, COMMAND_LINE.getProperty("chunks3.far.textured")));
        FAR_TARGET_FPS.set(readInt(saved, FAR_TARGET_FPS, null));
        ZOOM_PATCH_RADIUS.set(readInt(saved, ZOOM_PATCH_RADIUS, COMMAND_LINE.getProperty("chunks3.zoom.cubes.radius")));
        FAR_SHARPNESS.set(readEnum(saved, FAR_SHARPNESS));
        FAR_SMOOTH.set(readEnum(saved, FAR_SMOOTH));
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) {
            String value = saved.getProperty(toggle.key());
            EngineToggles.set(toggle, value == null ? toggle.defaultValue() : Boolean.parseBoolean(value.trim()));
        }
        boolean old = read && !saved.containsKey(VERSION);
        if (old) FAR_SHARPNESS.set(keptSharpness(FAR_SHARPNESS.get(), FAR_DETAIL.get()));
        apply();
        if (!found) save();
        else if (old) {
            // The file keeps its own distance where the command line's stands in for this start only.
            int detail = FAR_DETAIL.get();
            FAR_DETAIL.set(readInt(saved, FAR_DETAIL, null));
            save();
            FAR_DETAIL.set(detail);
        }
    }

    /**
     * The sharpness that keeps a setting from before version 2 as sharp as it was: then the normal choices scaled the
     * whole distance, up to {@link Far#NORMAL_DETAIL} columns, now no more of it than {@link Far#DEFAULT_DETAIL}. The
     * first choice with the middle it had, or the next one wider; {@code sharpness} itself where nothing changed.
     */
    static Sharpness keptSharpness(Sharpness sharpness, int detail) {
        int reached = Math.clamp(detail, 4, Far.MAX_DETAIL);
        if (reached <= Far.DEFAULT_DETAIL || sharpness.scale > Far.EXTREME_SCALE) return sharpness;
        long had = Math.clamp(Math.round(Math.min(reached, Far.NORMAL_DETAIL) * sharpness.scale), 4, Far.NORMAL_DETAIL);
        for (Sharpness choice : Sharpness.values())
            if (Far.hole(choice.scale, reached) >= had) return choice;
        return sharpness;
    }

    /**
     * Reads the server settings ({@code chunks3-server.properties}), on clients and dedicated servers alike: each
     * loader's entry point calls this. A missing file leaves the defaults and is written out, so it is there to edit.
     * {@code -Dchunks3.chunkLoaderCubeLimit} wins over it.
     */
    public static synchronized void loadServer(Path configDir) {
        Path at = configDir.resolve(SERVER_FILE);
        Properties saved = new Properties();
        boolean found = Files.isRegularFile(at);
        if (found) {
            try (Reader in = Files.newBufferedReader(at, StandardCharsets.UTF_8)) {
                saved.load(in);
            } catch (IOException | IllegalArgumentException failure) {
                Cubic.LOGGER.warn("Could not read {}; the defaults stand", at, failure);
            }
        }
        CHUNK_LOADER_CUBES.set(readInt(saved, CHUNK_LOADER_CUBES, System.getProperty("chunks3.chunkLoaderCubeLimit")));
        SERVER_ZOOM_ENABLED.set(readBoolean(saved, SERVER_ZOOM_ENABLED, System.getProperty("chunks3.server.zoom.enabled")));
        SERVER_ZOOM_MAX_RADIUS.set(readInt(saved, SERVER_ZOOM_MAX_RADIUS, System.getProperty("chunks3.server.zoom.maxRadius")));
        SERVER_ZOOM_MAX_HEIGHT.set(readInt(saved, SERVER_ZOOM_MAX_HEIGHT, System.getProperty("chunks3.server.zoom.maxHeight")));
        SERVER_ZOOM_BYTES_PER_PLAYER.set(readInt(saved, SERVER_ZOOM_BYTES_PER_PLAYER, System.getProperty("chunks3.server.zoom.bytesPerPlayer")));
        SERVER_ZOOM_BYTES_PER_WORLD.set(readInt(saved, SERVER_ZOOM_BYTES_PER_WORLD, System.getProperty("chunks3.server.zoom.bytesPerWorld")));
        if (found) return;
        List<String> lines = List.of(
                "# Chunks3 server settings. A -Dchunks3.* property given on the command line wins over this file.",
                "",
                "# Most cubes (16x16x16 blocks) chunk loaders may keep loaded while no player is near: /forceload, Nether portal",
                "# tickets and mods' chunk loaders. A forced chunk keeps 117 cubes (its ring, 96 blocks up and down); loaders past",
                "# the limit keep only their vanilla chunk, and operators are told. 0 keeps none. Default " + DEFAULT_CHUNK_LOADER_CUBES + ".",
                CHUNK_LOADER_CUBES.key + "=" + CHUNK_LOADER_CUBES.get(),
                "",
                "# Real-cube zoom patches: allow clients to receive real block snapshots around their zoomed crosshair.",
                "# Anti-xray filtering is always applied; no block-entity NBT is ever sent. Default true.",
                SERVER_ZOOM_ENABLED.key + "=" + SERVER_ZOOM_ENABLED.get(),
                "# Maximum zoom patch radius in blocks a client may request (16 to 128). Default " + DEFAULT_ZOOM_MAX_RADIUS + ".",
                SERVER_ZOOM_MAX_RADIUS.key + "=" + SERVER_ZOOM_MAX_RADIUS.get(),
                "# Maximum height in cubes (16 blocks each) per zoom tile (2 to 16); taller cliffs clamp around crosshair. Default " + DEFAULT_ZOOM_MAX_HEIGHT + ".",
                SERVER_ZOOM_MAX_HEIGHT.key + "=" + SERVER_ZOOM_MAX_HEIGHT.get(),
                "# Bandwidth cap per player per tick in bytes for zoom tiles (default " + DEFAULT_ZOOM_BYTES_PER_PLAYER + " = 96 KiB).",
                SERVER_ZOOM_BYTES_PER_PLAYER.key + "=" + SERVER_ZOOM_BYTES_PER_PLAYER.get(),
                "# World-wide bandwidth cap per tick in bytes for zoom tiles across all players (default " + DEFAULT_ZOOM_BYTES_PER_WORLD + " = 384 KiB).",
                SERVER_ZOOM_BYTES_PER_WORLD.key + "=" + SERVER_ZOOM_BYTES_PER_WORLD.get());
        try {
            Files.createDirectories(at.getParent());
            try (Writer out = Files.newBufferedWriter(at, StandardCharsets.UTF_8)) {
                for (String line : lines) out.write(line + "\n");
            }
        } catch (IOException failure) {
            Cubic.LOGGER.warn("Could not save {}", at, failure);
        }
    }

    private static int readInt(Properties saved, IntValue setting, String commandLine) {
        String value = commandLine != null ? commandLine : saved.getProperty(setting.key);
        if (value == null) return setting.defaultValue;
        try { return Integer.parseInt(value.trim()); }
        catch (NumberFormatException wrong) {
            Cubic.LOGGER.warn("Chunks3 setting {} = '{}' is not a number; using {}", setting.key, value, setting.defaultValue);
            return setting.defaultValue;
        }
    }

    private static boolean readBoolean(Properties saved, BooleanValue setting, String commandLine) {
        String value = commandLine != null ? commandLine : saved.getProperty(setting.key);
        if (value == null) return setting.defaultValue;
        String trimmed = value.trim();
        if ("true".equalsIgnoreCase(trimmed)) return true;
        if ("false".equalsIgnoreCase(trimmed)) return false;
        Cubic.LOGGER.warn("Chunks3 setting {} = '{}' is not true/false; using {}", setting.key, value, setting.defaultValue);
        return setting.defaultValue;
    }

    private static <E extends Enum<E>> E readEnum(Properties saved, EnumValue<E> setting) {
        String value = saved.getProperty(setting.key);
        if (value == null) return setting.defaultValue;
        try { return Enum.valueOf(setting.type, value.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException wrong) { return setting.defaultValue; }
    }

    /** Hands the values to the engine through its properties and live setters, unless the command line set them. */
    private static void apply() {
        property("chunks3.far.detail", Integer.toString(FAR_DETAIL.get()));
        if (!COMMAND_LINE.containsKey("chunks3.far.detail")) Far.detail(FAR_DETAIL.get());
        property("chunks3.far.textured", Integer.toString(FAR_TEXTURED_LEVELS.get()));
        property("chunks3.zoom.cubes.radius", Integer.toString(ZOOM_PATCH_RADIUS.get()));
        smoothProperty();
        steps = Math.min(steps, mostSharpnessSteps());
        applySharpness();
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) {
            String property = toggle.systemProperty();
            if (COMMAND_LINE.containsKey(property)) continue;
            boolean value = EngineToggles.get(toggle);
            // A toggle at its default leaves its property unset, so nothing differs for anyone who touches no setting.
            if (value == toggle.defaultValue()) System.clearProperty(property);
            else System.setProperty(property, Boolean.toString(value));
        }
    }

    private static void smoothProperty() {
        if (COMMAND_LINE.containsKey("chunks3.far.smooth")) return;
        String value = FAR_SMOOTH.get().property;
        if (value == null) System.clearProperty("chunks3.far.smooth");
        else System.setProperty("chunks3.far.smooth", value);
    }

    private static void property(String key, String value) {
        if (!COMMAND_LINE.containsKey(key)) System.setProperty(key, value);
    }

    /** Writes the settings file. Safe to call from any screen; a failure is logged, never thrown. */
    public static synchronized void save() {
        if (file == null) return;
        List<String> lines = new ArrayList<>();
        lines.add("# Chunks3 client settings. Changed from Mods > Chunks3 > Config, Mod Menu, Sodium's Video Settings or the pause menu.");
        lines.add("# A -Dchunks3.* property given on the command line wins over this file.");
        lines.add("");
        lines.add("# How far the far terrain reaches, 4 to " + Far.MAX_DETAIL + ": 4 is about " + distanceKm(4) + " km, " + Far.DEFAULT_DETAIL
                + " (the default) about " + distanceKm(Far.DEFAULT_DETAIL) + " km, " + Far.NORMAL_DETAIL + " about " + distanceKm(Far.NORMAL_DETAIL)
                + " km, past that the extreme range. Applies at once.");
        lines.add(FAR_DETAIL.key + "=" + FAR_DETAIL.get());
        lines.add("# How close coarser far levels take over: fast, balanced, sharp, sharpest, sharpest_plus, extreme or ultra. Default balanced. Applies at once.");
        lines.add(FAR_SHARPNESS.key + "=" + FAR_SHARPNESS.get().name().toLowerCase(Locale.ROOT));
        lines.add("# Which version of these settings this is; leave it as it is.");
        lines.add(VERSION + "=" + CURRENT);
        lines.add("# Smooth far ground from 32-block voxels out, instead of blocks: off (the default) or on. Applies as a world opens.");
        lines.add(FAR_SMOOTH.key + "=" + FAR_SMOOTH.get().name().toLowerCase(Locale.ROOT));
        lines.add("# A frame rate to hold (0 for off): far sharpness steps down while the game runs slower than this.");
        lines.add(FAR_TARGET_FPS.key + "=" + FAR_TARGET_FPS.get());
        lines.add("# How many far levels are drawn with block textures (0 to " + Far.MAX_LEVEL + "); coarser ones use flat colours. Applies at the next start.");
        lines.add(FAR_TEXTURED_LEVELS.key + "=" + FAR_TEXTURED_LEVELS.get());
        lines.add("# Radius in blocks of the real-cube zoom patch around the crosshair (16 to 128; clamped by server ceiling). Applies at once.");
        lines.add(ZOOM_PATCH_RADIUS.key + "=" + ZOOM_PATCH_RADIUS.get());
        for (EngineToggles.Group group : EngineToggles.Group.values()) {
            lines.add("");
            lines.add("# " + group.label + " (true or false; these apply at the next start)");
            for (EngineToggles.Toggle toggle : EngineToggles.of(group))
                lines.add(toggle.key() + "=" + EngineToggles.get(toggle));
        }
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                for (String line : lines) out.write(line + "\n");
            }
        } catch (IOException failure) {
            Cubic.LOGGER.warn("Could not save {}", file, failure);
        }
    }

    /** How far the far terrain reaches with a detail setting, in kilometres of blocks. */
    public static int distanceKm(int detail) {
        return (int) Math.round((2 * detail + 1) * (double) Far.width(Far.MAX_LEVEL) / 1000.0);
    }

    /** Sets the far terrain's distance from a screen: saved and in effect at once (see {@link Far#detail(int)}). */
    public static void setDetail(int detail) {
        if (FAR_DETAIL.get() != detail) {
            FAR_DETAIL.set(detail);
            save();
        }
        Far.detail(FAR_DETAIL.get());
    }

    /** Sets the far terrain's sharpness from a screen: saved and in effect at once. */
    public static void setSharpness(Sharpness sharpness) {
        FAR_SHARPNESS.set(sharpness);
        save();
        steps = 0;
        applySharpness();
    }

    /** Sets smooth far ground from a screen, saved; applies as the next world's far terrain starts. */
    public static void setSmooth(FarSmooth smooth) {
        FAR_SMOOTH.set(smooth);
        save();
        smoothProperty();
    }

    /** Sets the frame rate to hold from a screen, saved. */
    public static void setTargetFps(int fps) {
        FAR_TARGET_FPS.set(fps);
        save();
    }

    /** Sets the textured levels from a screen, saved; applies at the next start. */
    public static void setTexturedLevels(int levels) {
        FAR_TEXTURED_LEVELS.set(levels);
        save();
    }

    /** Sets the zoom patch radius from a screen, saved; applies at once. */
    public static void setZoomPatchRadius(int radius) {
        ZOOM_PATCH_RADIUS.set(radius);
        property("chunks3.zoom.cubes.radius", Integer.toString(ZOOM_PATCH_RADIUS.get()));
        save();
    }

    /** Sets a switch from a screen, saved; applies at the next start, as the engine reads it once. */
    public static void setToggle(EngineToggles.Toggle toggle, boolean value) {
        EngineToggles.set(toggle, value);
        save();
    }

    /**
     * How many choices below the one chosen the far terrain's sharpness is held for now, to keep
     * the frame rate asked for (see {@link #FAR_TARGET_FPS}); 0 when nothing holds it down.
     */
    private static volatile int steps;

    public static int sharpnessSteps() { return steps; }

    /** The most {@link #sharpnessSteps} the choice made leaves: down to Fast. */
    public static int mostSharpnessSteps() { return FAR_SHARPNESS.get().ordinal(); }

    /** Holds the sharpness that many choices below the one chosen, in effect at once; never saved. */
    public static void sharpnessSteps(int below) {
        int now = Math.clamp(below, 0, mostSharpnessSteps());
        if (now == steps) return;
        steps = now;
        applySharpness();
    }

    private static void applySharpness() {
        Sharpness[] all = Sharpness.values();
        Far.sharpness(all[Math.max(0, FAR_SHARPNESS.get().ordinal() - steps)].scale);
    }

    /** The language key of a setting's name; its description is the same with {@code .tooltip}. */
    public static String key(String name) { return Cubic.MOD_ID + ".configuration." + name; }
}
