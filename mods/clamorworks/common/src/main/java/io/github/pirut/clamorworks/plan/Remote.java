package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Building from the Works Map: somebody orders something for a place they don't stand at, which may not even be loaded.
 *
 * <p>THIS IS THE INTERFACE BETWEEN TWO OWNERS (SPEC4, section 3). Change it only together, and keep it small.
 * <ul>
 * <li><b>logic</b> has the map: screen, library, messages, and {@code logic.MapPlans}, which is the only caller of {@link #hands}. It has
 * checked before every call: the player is there and may build at all, doesn't ask too often, the level exists, the plan is in the
 * {@link PlanStore}, a box is at most {@link #WIDEST} blocks wide and deep, and every chunk of it has been explored (is on the map).
 * <li><b>drone</b> has the doing: one {@link Hands}, set while the mod starts up ({@code Remote.hands = new RemoteWork()} in
 * {@link PlanContent#init}). It works out the height, loads the land for as long as it takes, asks whose land it is ({@link Land}), makes ghosts
 * and marks, and keeps a tower's square loaded until its remote work is done, up to a limit in the settings.
 * </ul>
 * Until then {@link #hands} says that it can't be done yet, and nothing breaks. Everything here is called on the server thread, and the
 * answers ({@code then}) have to come on it too, at once or some ticks later, each exactly once.
 */
public final class Remote {
    /** Blocks along one side of a box. */
    public static final int WIDEST = 128;
    /** For {@link Order#y}: work it out. */
    public static final int AUTO = Integer.MIN_VALUE;

    /** What is ordered: a plan to be built; or what stands in a box taken down, changed for the next tier, the best, the one below; or ghosts and marks in a box forgotten. */
    public enum Kind { PASTE, TAKE_DOWN, UP, TOP, LOWER, ERASE }

    /**
     * @param plan  PASTE: its number in the {@link PlanStore}, else 0
     * @param name  PASTE: what the player calls it, for {@link Work}; may be empty
     * @param x0    PASTE: where the middle of its bottom goes, as the anchor of {@link Ghosts#paste}; else the lower corner of the box, and {@code x1, z1}
     *              the higher one
     * @param y     the height of its bottom layer as the player saw it in the {@link Forecast}; or {@link #AUTO}: PASTE lies on the ground (where most of
     *              its bottom has ground, so a hole or a tree doesn't count), a box reaches from the ground to the highest thing in it
     * @param lift  blocks to move that up or down; only with AUTO
     * @param under this is land under a roof: the Nether, or the nether part of a world that has it below the open land. The ground is the floor of the
     *              cave that the map shows there, see {@code logic.MapGround#floor}
     * @param turn  PASTE only
     * @param clear PASTE: take down what is in the way
     */
    public record Order(ServerLevel level, Kind kind, long plan, String name, int x0, int z0, int x1, int z1, int y, int lift, boolean under, Turn turn, boolean clear) {}

    /**
     * What would come of an order. A guess where land isn't loaded, but never a promise of too much.
     *
     * @param no       why it can't be done at all; null if it can
     * @param y        the height of the bottom layer it was worked out for, lift and all
     * @param blocks   how many there are to build, take down or change; -1 if that isn't known without loading land
     * @param reached  how many of them a tower reaches; for an unknown number, percent of the box
     * @param there    PASTE: how many are there already; -1 if not known
     * @param blocked  PASTE: how many have no room; -1 if not known
     * @param missing  what the towers' chests don't have enough of, the most first: each with the number that is missing. At most 8
     * @param more     how many other kinds are missing
     * @param builders builder drones of the towers that reach it
     * @param power    power for all of it, about
     */
    public record Forecast(@Nullable Component no, int y, int blocks, int reached, int there, int blocked, List<ItemStack> missing, int more, int builders, double power) {
        public static Forecast no(Component why) {
            return new Forecast(why, AUTO, -1, 0, -1, -1, List.of(), 0, 0, 0);
        }
    }

    /**
     * Something that was ordered, from the map or by hand, for the map's layer. Done ones stay on the list for a minute or so.
     *
     * @param id    the same as long as it is listed
     * @param by    who ordered it
     * @param total blocks at the start
     * @param left  blocks to go; 0 = done
     * @param going a drone is at it, or was a moment ago
     */
    public record Work(long id, Kind kind, String name, @Nullable UUID by, int x0, int z0, int x1, int z1, int total, int left, boolean going) {}

    /** Takes in planned blocks, seen from above. */
    public interface Cells {
        /** @param kind PASTE for a block to be built, TAKE_DOWN, or UP for one to be changed (also TOP and LOWER) */
        void cell(int x, int z, Kind kind);
    }

    /** The doing. */
    public interface Hands {
        /** What would come of this? Asked while the player moves the plan about, some times a second at most: cheap, and without loading land if that can be helped. */
        void look(ServerPlayer by, Order order, Consumer<Forecast> then);

        /** Do it. Answers with one line for the player: "Planned 120 blocks, 3 have no room". */
        void order(ServerPlayer by, Order order, Consumer<Component> then);

        /** Takes back what this player ordered last, from the map or by hand. Answers with one line. */
        void undo(ServerPlayer by, Consumer<Component> then);

        /** What is going on in a level, loaded or not. Asked about once a second while somebody has the map open. */
        List<Work> works(ServerLevel level);

        /** Every planned or marked block in a rectangle (both corners included); the same place may come more than once. Asked every two seconds at most. */
        void planned(ServerLevel level, int x0, int z0, int x1, int z1, Cells out);
    }

    public static Hands hands = new Hands() {
        private static Component notYet() {
            return Txt.of("remote.not_yet", "Nobody builds from the map yet");
        }

        @Override
        public void look(ServerPlayer by, Order order, Consumer<Forecast> then) {
            then.accept(Forecast.no(notYet()));
        }

        @Override
        public void order(ServerPlayer by, Order order, Consumer<Component> then) {
            then.accept(notYet());
        }

        @Override
        public void undo(ServerPlayer by, Consumer<Component> then) {
            then.accept(notYet());
        }

        @Override
        public List<Work> works(ServerLevel level) {
            return List.of();
        }

        @Override
        public void planned(ServerLevel level, int x0, int z0, int x1, int z1, Cells out) {}
    };

    private Remote() {}
}
