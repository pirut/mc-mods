package io.github.pirut.survey;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The steps of a {@code site} point, run in order from the ground at its latitude and longitude: terrain shapes,
 * structures and books. Every step is safe to run twice (it sets the same blocks), so a build cut short by a restart
 * just starts its step again. See the README for the format.
 */
public final class Site {
    /** Most blocks one step may cover, so one entry can't stall a server. */
    static final long MAX_STEP_BLOCKS = 4_000_000;
    static final int MAX_STEPS = 512;
    static final int MAX_REACH = 512;

    public sealed interface Step permits Shape, Structure, Lectern, Shelf {
        /** The step's lowest and highest corners, relative to the site's base. */
        BlockPos min();

        BlockPos max();
    }

    public enum Form {BOX, CYLINDER, RING, SPHERE, DOME, CONE}

    public enum Mode {FILL, CARVE, REPLACE_SOLID}

    /**
     * A solid shape. {@code offset} is its centre at the bottom (box: its lowest corner). {@code inner} hollows a
     * cylinder, ring, sphere or dome. A cone narrows from {@code radius} at its base to a point {@code height} above
     * (or below, with a negative height). {@code fillBelow} fills each column down to the ground under the shape.
     */
    public record Shape(Form form, BlockPos offset, int radius, int inner, int height, BlockPos size, List<String> palette,
                        Mode mode, boolean fillBelow, double decay) implements Step {
        /** The blocks to lay, in palette order (each listed once per weight). */
        List<BlockState> blocks() {
            if (mode == Mode.CARVE) return List.of(Blocks.AIR.defaultBlockState());
            return palette.stream().map(Site::state).toList();
        }

        @Override
        public BlockPos min() {
            return switch (form) {
                case BOX -> offset;
                case SPHERE -> offset.offset(-radius, -radius, -radius);
                case CONE -> offset.offset(-radius, Math.min(0, height), -radius);
                default -> offset.offset(-radius, 0, -radius);
            };
        }

        @Override
        public BlockPos max() {
            return switch (form) {
                case BOX -> offset.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
                case SPHERE -> offset.offset(radius, radius, radius);
                case DOME -> offset.offset(radius, radius, radius);
                case CONE -> offset.offset(radius, Math.max(0, height), radius);
                default -> offset.offset(radius, height - 1, radius);
            };
        }

        /** Whether this block (relative to the base) is inside the shape. */
        boolean contains(int x, int y, int z) {
            int dx = x - offset.getX(), dy = y - offset.getY(), dz = z - offset.getZ();
            long flat = (long) dx * dx + (long) dz * dz;
            long r2 = (long) radius * radius + radius, i2 = inner <= 0 ? -1 : (long) inner * inner + inner;
            return switch (form) {
                case BOX -> true; // the bounds are the box
                case CYLINDER, RING -> flat <= r2 && flat > i2;
                case SPHERE, DOME -> {
                    if (form == Form.DOME && dy < 0) yield false;
                    long d = flat + (long) dy * dy;
                    yield d <= r2 && d > i2;
                }
                case CONE -> {
                    int h = Math.abs(height), up = height >= 0 ? dy : -dy;
                    if (up < 0 || up >= Math.max(1, h)) yield false;
                    double r = radius * (1.0 - (double) up / Math.max(1, h));
                    yield flat <= r * r + r;
                }
            };
        }
    }

    public record Structure(ResourceLocation id, BlockPos offset, Rotation rotation) implements Step {
        @Override
        public BlockPos min() {
            return offset;
        }

        @Override
        public BlockPos max() {
            return offset; // the template's size is only known once it loads
        }
    }

    public record Lectern(BlockPos at, Direction facing, BookRef book) implements Step {
        @Override
        public BlockPos min() {
            return at;
        }

        @Override
        public BlockPos max() {
            return at;
        }
    }

    public record Shelf(BlockPos at, Direction facing, List<BookRef> books) implements Step {
        @Override
        public BlockPos min() {
            return at;
        }

        @Override
        public BlockPos max() {
            return at;
        }
    }

    /** A book written in the entry, or the id of one in a datapack's {@code survey/book/} folder. */
    public record BookRef(@Nullable Book inline, @Nullable ResourceLocation id) {
        @Nullable Book resolve() {
            return inline != null ? inline : Discrepancies.book(id);
        }
    }

    private Site() {
    }

    // ------------------------------------------------------------------------------------------------- reading

    static List<Step> parse(JsonObject payload) {
        if (!payload.has("steps") || !payload.get("steps").isJsonArray()) throw new IllegalArgumentException("a site needs payload.steps");
        JsonArray array = payload.getAsJsonArray("steps");
        if (array.isEmpty() || array.size() > MAX_STEPS) throw new IllegalArgumentException("a site needs 1 to " + MAX_STEPS + " steps");
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            try {
                steps.add(step(array.get(i).getAsJsonObject()));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("step " + (i + 1) + ": " + e.getMessage());
            }
        }
        return List.copyOf(steps);
    }

    private static Step step(JsonObject o) {
        if (o.has("shape")) return shape(o);
        if (o.has("structure")) {
            ResourceLocation id = ResourceLocation.tryParse(o.get("structure").getAsString());
            if (id == null) throw new IllegalArgumentException("structure is not a valid id");
            return new Structure(id, pos(o, "offset", BlockPos.ZERO), rotation(o));
        }
        if (o.has("lectern")) return new Lectern(pos(o, "lectern", null), facing(o), bookRef(o.get("book")));
        if (o.has("shelf")) {
            List<BookRef> books = new ArrayList<>();
            if (o.has("books")) for (JsonElement b : o.getAsJsonArray("books")) books.add(bookRef(b));
            if (books.size() > 6) throw new IllegalArgumentException("a shelf holds at most 6 books");
            return new Shelf(pos(o, "shelf", null), facing(o), List.copyOf(books));
        }
        throw new IllegalArgumentException("a step needs \"shape\", \"structure\", \"lectern\" or \"shelf\"");
    }

    private static Shape shape(JsonObject o) {
        Form form = switch (o.get("shape").getAsString()) {
            case "box" -> Form.BOX;
            case "cylinder" -> Form.CYLINDER;
            case "ring" -> Form.RING;
            case "sphere" -> Form.SPHERE;
            case "dome" -> Form.DOME;
            case "cone" -> Form.CONE;
            default -> throw new IllegalArgumentException("unknown shape \"" + o.get("shape").getAsString() + "\"");
        };
        Mode mode = switch (o.has("mode") ? o.get("mode").getAsString() : "fill") {
            case "fill" -> Mode.FILL;
            case "carve" -> Mode.CARVE;
            case "replace_solid" -> Mode.REPLACE_SOLID;
            default -> throw new IllegalArgumentException("mode must be fill, carve or replace_solid");
        };
        int radius = o.has("radius") ? o.get("radius").getAsInt() : 0;
        int inner = o.has("inner") ? o.get("inner").getAsInt() : (form == Form.RING ? -1 : 0);
        int height = o.has("height") ? o.get("height").getAsInt() : 1;
        BlockPos size = pos(o, "size", new BlockPos(1, 1, 1));
        if (form == Form.RING && inner < 0) throw new IllegalArgumentException("a ring needs \"inner\"");
        if (form != Form.BOX && (radius < 1 || radius > MAX_REACH)) throw new IllegalArgumentException("radius must be 1 to " + MAX_REACH);
        if (inner >= radius && form != Form.BOX) throw new IllegalArgumentException("inner must be less than radius");
        if (form == Form.BOX && (size.getX() < 1 || size.getY() < 1 || size.getZ() < 1
                || size.getX() > 2 * MAX_REACH || size.getY() > 2 * MAX_REACH || size.getZ() > 2 * MAX_REACH))
            throw new IllegalArgumentException("size must be 1 to " + 2 * MAX_REACH + " on each side");
        if (form != Form.CONE && form != Form.BOX && form != Form.SPHERE && form != Form.DOME && (height < 1 || height > 2 * MAX_REACH))
            throw new IllegalArgumentException("height must be 1 to " + 2 * MAX_REACH);
        if (form == Form.CONE && (height == 0 || Math.abs(height) > 2 * MAX_REACH)) throw new IllegalArgumentException("a cone's height must not be 0");
        List<String> palette = palette(o, mode);
        double decay = o.has("decay") ? o.get("decay").getAsDouble() : 0;
        if (!(decay >= 0 && decay < 1)) throw new IllegalArgumentException("decay must be from 0 up to (not including) 1");
        Shape s = new Shape(form, pos(o, "offset", BlockPos.ZERO), radius, inner, height, size, palette, mode,
                o.has("fill_below") && o.get("fill_below").getAsBoolean(), decay);
        BlockPos min = s.min(), max = s.max();
        long volume = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
        if (volume > MAX_STEP_BLOCKS) throw new IllegalArgumentException("the shape covers over " + MAX_STEP_BLOCKS + " blocks; split it");
        return s;
    }

    /**
     * {@code "block"}: one block state, or a list mixing them: {@code ["minecraft:sandstone", {"block":
     * "minecraft:smooth_sandstone", "weight": 3}]}. Checked now, so a bad block fails the entry at load.
     */
    private static List<String> palette(JsonObject o, Mode mode) {
        if (mode == Mode.CARVE) return List.of("minecraft:air");
        if (!o.has("block")) throw new IllegalArgumentException("missing \"block\"");
        List<String> out = new ArrayList<>();
        JsonElement b = o.get("block");
        if (b.isJsonPrimitive()) out.add(b.getAsString());
        else for (JsonElement e : b.getAsJsonArray()) {
            if (e.isJsonPrimitive()) out.add(e.getAsString());
            else {
                JsonObject w = e.getAsJsonObject();
                int weight = w.has("weight") ? w.get("weight").getAsInt() : 1;
                if (weight < 1 || weight > 100) throw new IllegalArgumentException("a block weight must be 1 to 100");
                for (int i = 0; i < weight; i++) out.add(w.get("block").getAsString());
            }
        }
        if (out.isEmpty() || out.size() > 1000) throw new IllegalArgumentException("\"block\" needs 1 to 1000 entries");
        out.stream().distinct().forEach(Site::state);
        return List.copyOf(out);
    }

    /** A steady pseudo-random number in [0, 1) for a block, so a rebuilt step lays the same blocks. */
    static double noise(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ salt * 0x27D4EB2F165667C5L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 11) * 0x1.0p-53;
    }

    static BlockState state(String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("bad block \"" + text + "\": " + e.getMessage());
        }
    }

    private static BlockPos pos(JsonObject o, String key, @Nullable BlockPos fallback) {
        if (!o.has(key)) {
            if (fallback == null) throw new IllegalArgumentException("missing \"" + key + "\"");
            return fallback;
        }
        JsonArray a = o.getAsJsonArray(key);
        if (a.size() != 3) throw new IllegalArgumentException("\"" + key + "\" must be [x, y, z]");
        BlockPos p = new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
        if (Math.abs(p.getX()) > MAX_REACH * 2 || Math.abs(p.getY()) > MAX_REACH * 2 || Math.abs(p.getZ()) > MAX_REACH * 2)
            throw new IllegalArgumentException("\"" + key + "\" is too far from the point");
        return p;
    }

    private static Direction facing(JsonObject o) {
        String f = o.has("facing") ? o.get("facing").getAsString() : "north";
        Direction d = Direction.byName(f);
        if (d == null || d.getAxis().isVertical()) throw new IllegalArgumentException("facing must be north, south, east or west");
        return d;
    }

    private static Rotation rotation(JsonObject o) {
        String r = o.has("rotation") ? o.get("rotation").getAsString() : "none";
        for (Rotation rotation : Rotation.values()) if (rotation.getSerializedName().equals(r)) return rotation;
        throw new IllegalArgumentException("rotation must be none, clockwise_90, 180 or counterclockwise_90");
    }

    private static BookRef bookRef(JsonElement e) {
        if (e == null) throw new IllegalArgumentException("missing \"book\"");
        if (e.isJsonPrimitive()) {
            ResourceLocation id = ResourceLocation.tryParse(e.getAsString());
            if (id == null) throw new IllegalArgumentException("book id is not valid");
            return new BookRef(null, id);
        }
        return new BookRef(Book.parse(e), null);
    }

    // ------------------------------------------------------------------------------------------------- building

    /** Where a step reaches, in world blocks, for the loaded check; null for a structure that has not loaded. */
    static BlockPos[] bounds(ServerLevel level, Step step, BlockPos base) {
        if (step instanceof Structure s) {
            Optional<StructureTemplate> t = level.getStructureManager().get(s.id());
            if (t.isEmpty()) return null;
            BlockPos size = new BlockPos(t.get().getSize(s.rotation()));
            BlockPos lo = base.offset(s.offset());
            return new BlockPos[]{lo, lo.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1)};
        }
        return new BlockPos[]{base.offset(step.min()), base.offset(step.max())};
    }

    /** Whether every cube a step touches is loaded (checked every 16 blocks, and at the corners). */
    static boolean loaded(ServerLevel level, BlockPos lo, BlockPos hi) {
        for (int x = lo.getX(); ; x = Math.min(x + 16, hi.getX())) {
            for (int z = lo.getZ(); ; z = Math.min(z + 16, hi.getZ())) {
                for (int y = lo.getY(); ; y = Math.min(y + 16, hi.getY())) {
                    if (!level.isLoaded(new BlockPos(x, y, z))) return false;
                    if (y == hi.getY()) break;
                }
                if (z == hi.getZ()) break;
            }
            if (x == hi.getX()) break;
        }
        return true;
    }

    /** One step in progress: a shape is laid a slice at a time; anything else in one go. */
    static final class Job {
        final Step step;
        final BlockPos base;
        private final BlockPos lo, hi;
        private long cursor;
        /** Blocks laid by the last {@link #run}. */
        int spent;
        /** Which cubes fill_below may reach into (by section key); null means any loaded one. */
        @Nullable java.util.function.LongPredicate open;

        Job(Step step, BlockPos base, BlockPos lo, BlockPos hi) {
            this.step = step;
            this.base = base;
            this.lo = lo;
            this.hi = hi;
        }

        /** Does up to {@code budget} blocks of work. Returns true when the step is done, null if it cannot be done. */
        @Nullable Boolean run(ServerLevel level, int budget) {
            spent = 1;
            return switch (step) {
                case Shape s -> shape(level, s, budget);
                case Structure s -> structure(level, s);
                case Lectern l -> lectern(level, l);
                case Shelf s -> shelf(level, s);
            };
        }

        private boolean shape(ServerLevel level, Shape s, int budget) {
            int sx = hi.getX() - lo.getX() + 1, sz = hi.getZ() - lo.getZ() + 1, sy = hi.getY() - lo.getY() + 1;
            long total = (long) sx * sz * sy;
            List<BlockState> blocks = s.blocks();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            int done = 0;
            while (cursor < total && done < budget) {
                long i = cursor++;
                int y = (int) (i % sy), rest = (int) (i / sy), z = rest % sz, x = rest / sz;
                int wx = lo.getX() + x, wy = lo.getY() + y, wz = lo.getZ() + z;
                if (!s.contains(wx - base.getX(), wy - base.getY(), wz - base.getZ())) continue;
                at.set(wx, wy, wz);
                done++;
                if (s.decay() > 0 && noise(wx, wy, wz, 1) < s.decay()) continue;
                if (s.mode() == Mode.REPLACE_SOLID && level.getBlockState(at).isAir()) continue;
                BlockState block = blocks.size() == 1 ? blocks.get(0) : blocks.get((int) (noise(wx, wy, wz, 2) * blocks.size()));
                level.setBlock(at, block, 2 | 16);
                if (s.fillBelow() && y == 0) {
                    int ground = level.getHeight(Heightmap.Types.OCEAN_FLOOR, wx, wz);
                    for (int fy = wy - 1; fy >= ground && wy - fy <= MAX_REACH; fy--) {
                        at.setY(fy);
                        if (!level.isLoaded(at)) break;
                        if (open != null && !open.test(net.minecraft.core.SectionPos.asLong(at))) break;
                        level.setBlock(at, block, 2 | 16);
                        done++;
                    }
                }
            }
            spent = Math.max(1, done);
            return cursor >= total;
        }

        @Nullable private Boolean structure(ServerLevel level, Structure s) {
            Optional<StructureTemplate> t = level.getStructureManager().get(s.id());
            if (t.isEmpty()) return null;
            StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(s.rotation());
            // A rotated template turns about its origin; shift it so it still fills the box from lo.
            BlockPos corner = StructureTemplate.transform(BlockPos.ZERO, net.minecraft.world.level.block.Mirror.NONE, s.rotation(), BlockPos.ZERO);
            BlockPos size = new BlockPos(t.get().getSize()).offset(-1, -1, -1);
            BlockPos far = StructureTemplate.transform(size, net.minecraft.world.level.block.Mirror.NONE, s.rotation(), BlockPos.ZERO);
            BlockPos origin = lo.offset(-Math.min(corner.getX(), far.getX()), 0, -Math.min(corner.getZ(), far.getZ()));
            return t.get().placeInWorld(level, origin, origin, settings, level.random, 2) ? Boolean.TRUE : null;
        }

        @Nullable private Boolean lectern(ServerLevel level, Lectern l) {
            Book book = l.book().resolve();
            if (book == null) return null;
            BlockPos at = base.offset(l.at());
            level.setBlock(at, Blocks.LECTERN.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, l.facing())
                    .setValue(LecternBlock.HAS_BOOK, true), 2);
            if (!(level.getBlockEntity(at) instanceof LecternBlockEntity lectern)) return null;
            lectern.setBook(book.item());
            lectern.setChanged();
            return true;
        }

        @Nullable private Boolean shelf(ServerLevel level, Shelf s) {
            BlockPos at = base.offset(s.at());
            level.setBlock(at, Blocks.CHISELED_BOOKSHELF.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, s.facing()), 2);
            if (!(level.getBlockEntity(at) instanceof ChiseledBookShelfBlockEntity shelf)) return null;
            for (int i = 0; i < s.books().size(); i++) {
                Book book = s.books().get(i).resolve();
                if (book != null) shelf.setItem(i, book.item());
            }
            BlockState state = level.getBlockState(at);
            for (int i = 0; i < 6; i++) state = state.setValue(ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(i), !shelf.getItem(i).isEmpty());
            level.setBlock(at, state, 2);
            shelf.setChanged();
            return true;
        }
    }

    static String describe(Step step) {
        return switch (step) {
            case Shape s -> s.form().name().toLowerCase(Locale.ROOT) + " " + s.mode().name().toLowerCase(Locale.ROOT);
            case Structure s -> "structure " + s.id();
            case Lectern l -> "lectern";
            case Shelf s -> "shelf";
        };
    }
}
