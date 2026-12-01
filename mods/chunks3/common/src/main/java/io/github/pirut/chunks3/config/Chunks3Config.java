package io.github.pirut.chunks3.config;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.config.ConfigImporter.Side;
import io.github.pirut.chunks3.far.Far;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    // Before any field below, and so before Far reads its properties: the old -Dearthplatform.* engine flags set their twins.
    static { LegacyFlags.aliasOnce(); }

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
        FAST(1.0), BALANCED(1.3), SHARP(1.6), SHARPEST(2.0), EXTREME(3.0), ULTRA(4.0);

        public final double scale;

        Sharpness(double scale) { this.scale = scale; }

        public Component getTranslatedName() { return Component.translatable(key("farSharpness." + name().toLowerCase(Locale.ROOT))); }
    }

    /**
     * Smooth far ground (see {@code FarMesher#smoothFor}): from 32-block voxels out the ground is drawn as a smooth
     * surface rather than stairs of voxels; the four finer levels, which show what players built, keep their blocks.
     * In Cubic worlds alone by default, on in every cubic dimension, or off. Read as a world's far terrain starts.
     */
    public enum FarSmooth {
        CUBIC_WORLDS(null), ON("true"), OFF("false");

        /** The value of {@code -Dchunks3.far.smooth} it stands for; none for the default. */
        final String property;

        FarSmooth(String property) { this.property = property; }

        public Component getTranslatedName() { return Component.translatable(key("farSmooth." + name().toLowerCase(Locale.ROOT))); }
    }

    /** The far terrain's reach (see {@link Far#detail()}): 4 is about 37 km, 11 (the default) about 94 km, 48 about 397 km. */
    public static final IntValue FAR_DETAIL = new IntValue("farDetail", Far.DEFAULT_DETAIL, 4, Far.MAX_DETAIL);
    public static final EnumValue<Sharpness> FAR_SHARPNESS = new EnumValue<>("farSharpness", Sharpness.FAST, Sharpness.class);
    public static final EnumValue<FarSmooth> FAR_SMOOTH = new EnumValue<>("farSmooth", FarSmooth.CUBIC_WORLDS, FarSmooth.class);
    /** A frame rate to hold, or 0 for off: sharpness steps down while the game runs slower (see {@code FarGovernor}). */
    public static final IntValue FAR_TARGET_FPS = new IntValue("farTargetFps", 0, 0, 240);
    /** How many far levels are drawn with block textures; coarser ones use flat colours. Read at start. */
    public static final IntValue FAR_TEXTURED_LEVELS = new IntValue("farTexturedLevels", Far.MAX_LEVEL, 0, Far.MAX_LEVEL);
    /** Radius in blocks of the real-cube zoom patch around the crosshair (16 to 64, clamped by server ceiling). Applies at once. */
    public static final IntValue ZOOM_PATCH_RADIUS = new IntValue("zoomPatchRadius", 48, 16, 64);

    public static final int DEFAULT_ZOOM_MAX_RADIUS = 64;
    public static final int DEFAULT_ZOOM_MAX_HEIGHT = 12;
    public static final int DEFAULT_ZOOM_BYTES_PER_PLAYER = 48 * 1024;
    public static final int DEFAULT_ZOOM_BYTES_PER_WORLD = 192 * 1024;
    /** Server admin toggle for real-cube zoom patches ({@code config/chunks3-server.properties}). */
    public static final BooleanValue SERVER_ZOOM_ENABLED = new BooleanValue("zoomCubesEnabled", true);
    /** Server ceiling on zoom patch radius in blocks ({@code config/chunks3-server.properties}). */
    public static final IntValue SERVER_ZOOM_MAX_RADIUS = new IntValue("zoomMaxPatchRadius", DEFAULT_ZOOM_MAX_RADIUS, 16, 64);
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

    static final String CLIENT_FILE = "chunks3-client.properties", SERVER_FILE = "chunks3-server.properties";
    private static Path file;
    /** The config folders already started (see {@link #startup}), by side. */
    private static Path startedClient, startedServer;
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
     * What each loader's first entry point calls, before anything else of the engine runs: the old
     * {@code -Dearthplatform.*} engine flags are aliased (a listed flag that changes the world and has no twin stops
     * startup), a {@link ConfigImporter}'s older settings are offered to the files once, and then the settings are
     * read: the client's ({@link #load}) when {@code client}, then the server's ({@link #loadServer}). Calling it
     * again for the same folder does nothing, so a loader's server and client entry points may both call it: Fabric
     * runs its main entry point first even on a client.
     *
     * @throws IllegalStateException when a flag that changes the world cannot be aliased
     */
    public static synchronized void startup(Path configDir, boolean client) {
        LegacyFlags.startup();
        Path folder = configDir.toAbsolutePath().normalize();
        if (client && !folder.equals(startedClient)) {
            ConfigImport.run(configDir, Side.CLIENT);
            load(configDir);
            startedClient = folder;
        }
        if (!folder.equals(startedServer)) {
            ConfigImport.run(configDir, Side.SERVER);
            loadServer(configDir);
            startedServer = folder;
        }
    }

    /** For tests: lets {@link #startup} run again. */
    static synchronized void forgetStartup() {
        startedClient = null;
        startedServer = null;
    }

    /**
     * Reads the settings file and hands its values to the engine, before any class that reads them
     * initializes: each loader's entry point calls this first thing. A missing file leaves the defaults
     * and writes them out, so the file is there to edit.
     */
    public static synchronized void load(Path configDir) {
        file = configDir.resolve(CLIENT_FILE);
        Properties saved = new Properties();
        boolean found = Files.isRegularFile(file);
        if (found) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                saved.load(in);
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
        apply();
        if (!found) save();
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
        try {
            Map<String, String> now = new LinkedHashMap<>();
            now.put(CHUNK_LOADER_CUBES.key, Integer.toString(CHUNK_LOADER_CUBES.get()));
            now.put(SERVER_ZOOM_ENABLED.key, Boolean.toString(SERVER_ZOOM_ENABLED.get()));
            now.put(SERVER_ZOOM_MAX_RADIUS.key, Integer.toString(SERVER_ZOOM_MAX_RADIUS.get()));
            now.put(SERVER_ZOOM_MAX_HEIGHT.key, Integer.toString(SERVER_ZOOM_MAX_HEIGHT.get()));
            now.put(SERVER_ZOOM_BYTES_PER_PLAYER.key, Integer.toString(SERVER_ZOOM_BYTES_PER_PLAYER.get()));
            now.put(SERVER_ZOOM_BYTES_PER_WORLD.key, Integer.toString(SERVER_ZOOM_BYTES_PER_WORLD.get()));
            AtomicFiles.write(at, serverLines(now));
        } catch (IOException failure) {
            Cubic.LOGGER.warn("Could not save {}", at, failure);
        }
    }

    /** The server settings file as Chunks3 writes it, with each key's value from {@code values}. */
    static List<String> serverLines(Map<String, String> values) {
        return List.of(
                "# Chunks3 server settings. A -Dchunks3.* property given on the command line wins over this file.",
                "",
                "# Most cubes (16x16x16 blocks) chunk loaders may keep loaded while no player is near: /forceload, Nether portal",
                "# tickets and mods' chunk loaders. A forced chunk keeps 117 cubes (its ring, 96 blocks up and down); loaders past",
                "# the limit keep only their vanilla chunk, and operators are told. 0 keeps none. Default " + DEFAULT_CHUNK_LOADER_CUBES + ".",
                CHUNK_LOADER_CUBES.key + "=" + values.get(CHUNK_LOADER_CUBES.key),
                "",
                "# Real-cube zoom patches: allow clients to receive real block snapshots around their zoomed crosshair.",
                "# Anti-xray filtering is always applied; no block-entity NBT is ever sent. Default true.",
                SERVER_ZOOM_ENABLED.key + "=" + values.get(SERVER_ZOOM_ENABLED.key),
                "# Maximum zoom patch radius in blocks a client may request (16 to 64). Default " + DEFAULT_ZOOM_MAX_RADIUS + ".",
                SERVER_ZOOM_MAX_RADIUS.key + "=" + values.get(SERVER_ZOOM_MAX_RADIUS.key),
                "# Maximum height in cubes (16 blocks each) per zoom tile (2 to 16); taller tiles stay LOD. Default " + DEFAULT_ZOOM_MAX_HEIGHT + ".",
                SERVER_ZOOM_MAX_HEIGHT.key + "=" + values.get(SERVER_ZOOM_MAX_HEIGHT.key),
                "# Bandwidth cap per player per tick in bytes for zoom tiles (default " + DEFAULT_ZOOM_BYTES_PER_PLAYER + " = 48 KiB).",
                SERVER_ZOOM_BYTES_PER_PLAYER.key + "=" + values.get(SERVER_ZOOM_BYTES_PER_PLAYER.key),
                "# World-wide bandwidth cap per tick in bytes for zoom tiles across all players (default " + DEFAULT_ZOOM_BYTES_PER_WORLD + " = 192 KiB).",
                SERVER_ZOOM_BYTES_PER_WORLD.key + "=" + values.get(SERVER_ZOOM_BYTES_PER_WORLD.key));
    }

    /** Every setting of a side at Chunks3's own default, by its name in the file, as the file spells the value. */
    static Map<String, String> defaults(Side side) {
        Map<String, String> out = new LinkedHashMap<>();
        if (side == Side.CLIENT) {
            out.put(FAR_DETAIL.key, Integer.toString(FAR_DETAIL.defaultValue));
            out.put(FAR_SHARPNESS.key, FAR_SHARPNESS.defaultValue.name().toLowerCase(Locale.ROOT));
            out.put(FAR_SMOOTH.key, FAR_SMOOTH.defaultValue.name().toLowerCase(Locale.ROOT));
            out.put(FAR_TARGET_FPS.key, Integer.toString(FAR_TARGET_FPS.defaultValue));
            out.put(FAR_TEXTURED_LEVELS.key, Integer.toString(FAR_TEXTURED_LEVELS.defaultValue));
            out.put(ZOOM_PATCH_RADIUS.key, Integer.toString(ZOOM_PATCH_RADIUS.defaultValue));
            for (EngineToggles.Toggle toggle : EngineToggles.ALL) out.put(toggle.key(), Boolean.toString(toggle.defaultValue()));
        } else {
            out.put(CHUNK_LOADER_CUBES.key, Integer.toString(CHUNK_LOADER_CUBES.defaultValue));
            out.put(SERVER_ZOOM_ENABLED.key, Boolean.toString(SERVER_ZOOM_ENABLED.defaultValue));
            out.put(SERVER_ZOOM_MAX_RADIUS.key, Integer.toString(SERVER_ZOOM_MAX_RADIUS.defaultValue));
            out.put(SERVER_ZOOM_MAX_HEIGHT.key, Integer.toString(SERVER_ZOOM_MAX_HEIGHT.defaultValue));
            out.put(SERVER_ZOOM_BYTES_PER_PLAYER.key, Integer.toString(SERVER_ZOOM_BYTES_PER_PLAYER.defaultValue));
            out.put(SERVER_ZOOM_BYTES_PER_WORLD.key, Integer.toString(SERVER_ZOOM_BYTES_PER_WORLD.defaultValue));
        }
        return out;
    }

    /**
     * A value for a setting as the file would spell it, or null when it is not a value of that setting or the
     * name is not one of the side's. A number past its range is kept in range, as {@code set} does; text that
     * is not a number, a boolean or one of the enum's names is refused.
     */
    static String normalize(Side side, String key, String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (side == Side.CLIENT) {
            if (key.equals(FAR_DETAIL.key)) return clamped(FAR_DETAIL, value);
            if (key.equals(FAR_TARGET_FPS.key)) return clamped(FAR_TARGET_FPS, value);
            if (key.equals(FAR_TEXTURED_LEVELS.key)) return clamped(FAR_TEXTURED_LEVELS, value);
            if (key.equals(ZOOM_PATCH_RADIUS.key)) return clamped(ZOOM_PATCH_RADIUS, value);
            if (key.equals(FAR_SHARPNESS.key)) return named(Sharpness.class, value);
            if (key.equals(FAR_SMOOTH.key)) return named(FarSmooth.class, value);
            for (EngineToggles.Toggle toggle : EngineToggles.ALL) if (key.equals(toggle.key())) return bool(value);
            return null;
        }
        if (key.equals(CHUNK_LOADER_CUBES.key)) return clamped(CHUNK_LOADER_CUBES, value);
        if (key.equals(SERVER_ZOOM_ENABLED.key)) return bool(value);
        if (key.equals(SERVER_ZOOM_MAX_RADIUS.key)) return clamped(SERVER_ZOOM_MAX_RADIUS, value);
        if (key.equals(SERVER_ZOOM_MAX_HEIGHT.key)) return clamped(SERVER_ZOOM_MAX_HEIGHT, value);
        if (key.equals(SERVER_ZOOM_BYTES_PER_PLAYER.key)) return clamped(SERVER_ZOOM_BYTES_PER_PLAYER, value);
        if (key.equals(SERVER_ZOOM_BYTES_PER_WORLD.key)) return clamped(SERVER_ZOOM_BYTES_PER_WORLD, value);
        return null;
    }

    private static String clamped(IntValue setting, String value) {
        try { return Integer.toString(Math.clamp(Integer.parseInt(value), setting.min, setting.max)); }
        catch (NumberFormatException wrong) { return null; }
    }

    private static String bool(String value) {
        if ("true".equalsIgnoreCase(value)) return "true";
        return "false".equalsIgnoreCase(value) ? "false" : null;
    }

    private static <E extends Enum<E>> String named(Class<E> type, String value) {
        try { return Enum.valueOf(type, value.toUpperCase(Locale.ROOT)).name().toLowerCase(Locale.ROOT); }
        catch (IllegalArgumentException wrong) { return null; }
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
        Map<String, String> now = new LinkedHashMap<>();
        now.put(FAR_DETAIL.key, Integer.toString(FAR_DETAIL.get()));
        now.put(FAR_SHARPNESS.key, FAR_SHARPNESS.get().name().toLowerCase(Locale.ROOT));
        now.put(FAR_SMOOTH.key, FAR_SMOOTH.get().name().toLowerCase(Locale.ROOT));
        now.put(FAR_TARGET_FPS.key, Integer.toString(FAR_TARGET_FPS.get()));
        now.put(FAR_TEXTURED_LEVELS.key, Integer.toString(FAR_TEXTURED_LEVELS.get()));
        now.put(ZOOM_PATCH_RADIUS.key, Integer.toString(ZOOM_PATCH_RADIUS.get()));
        for (EngineToggles.Toggle toggle : EngineToggles.ALL) now.put(toggle.key(), Boolean.toString(EngineToggles.get(toggle)));
        try {
            AtomicFiles.write(file, clientLines(now));
        } catch (IOException failure) {
            Cubic.LOGGER.warn("Could not save {}", file, failure);
        }
    }

    /** The client settings file as Chunks3 writes it, with each key's value from {@code values}. */
    static List<String> clientLines(Map<String, String> values) {
        List<String> lines = new ArrayList<>();
        lines.add("# Chunks3 client settings. Changed from Mods > Chunks3 > Config, Mod Menu, Sodium's Video Settings or the pause menu.");
        lines.add("# A -Dchunks3.* property given on the command line wins over this file.");
        lines.add("");
        lines.add("# How far the far terrain reaches, 4 to " + Far.MAX_DETAIL + ": 4 is about " + distanceKm(4) + " km, " + Far.DEFAULT_DETAIL
                + " (the default) about " + distanceKm(Far.DEFAULT_DETAIL) + " km, " + Far.NORMAL_DETAIL + " about " + distanceKm(Far.NORMAL_DETAIL)
                + " km, past that the extreme range. Applies at once.");
        lines.add(FAR_DETAIL.key + "=" + values.get(FAR_DETAIL.key));
        lines.add("# How close coarser far levels take over: fast, balanced, sharp, sharpest, extreme or ultra. Default fast. Applies at once.");
        lines.add(FAR_SHARPNESS.key + "=" + values.get(FAR_SHARPNESS.key));
        lines.add("# Smooth far ground from 32-block voxels out: cubic_worlds (the default: Cubic worlds alone), on or off. Applies as a world opens.");
        lines.add(FAR_SMOOTH.key + "=" + values.get(FAR_SMOOTH.key));
        lines.add("# A frame rate to hold (0 for off): far sharpness steps down while the game runs slower than this.");
        lines.add(FAR_TARGET_FPS.key + "=" + values.get(FAR_TARGET_FPS.key));
        lines.add("# How many far levels are drawn with block textures (0 to " + Far.MAX_LEVEL + "); coarser ones use flat colours. Applies at the next start.");
        lines.add(FAR_TEXTURED_LEVELS.key + "=" + values.get(FAR_TEXTURED_LEVELS.key));
        lines.add("# Radius in blocks of the real-cube zoom patch around the crosshair (16 to 64; clamped by server ceiling). Applies at once.");
        lines.add(ZOOM_PATCH_RADIUS.key + "=" + values.get(ZOOM_PATCH_RADIUS.key));
        for (EngineToggles.Group group : EngineToggles.Group.values()) {
            lines.add("");
            lines.add("# " + group.label + " (true or false; these apply at the next start)");
            for (EngineToggles.Toggle toggle : EngineToggles.of(group)) lines.add(toggle.key() + "=" + values.get(toggle.key()));
        }
        return lines;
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
