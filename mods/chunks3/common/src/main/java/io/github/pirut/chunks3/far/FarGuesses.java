package io.github.pirut.chunks3.far;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.LongConsumer;

/**
 * The far columns players hold that were made with a guess (see {@code FarColumn#provisional}): which to ask about
 * their data, and which to make again next. What each player was sent is the far server's to know. Server thread only.
 */
final class FarGuesses {
    /** What the far server knows of who holds a column. */
    interface Players {
        boolean holds(long key);
        /** The square of the distance to the nearest of them. */
        double distance(long key);
    }

    private static final class Guess {
        final long key;
        /** Times made again since it last came out different. */
        int tries;
        int askAt, notBefore;
        /** In the queue to ask about, or in the one to make; neither once it has been given up on. */
        boolean toAsk, ready, gone;
        double rank;
        Guess(long key) { this.key = key; }
    }

    /**
     * Most columns asked about a tick, and how often one is asked about; how long one made again waits before another
     * try, doubled each time to the longest; and after how many tries that changed nothing it is given up on, so a
     * generator that stays provisional costs nothing for ever.
     */
    static final int ASKED = 100, ASK_TICKS = 100, FIRST_WAIT = 200, LONGEST_WAIT = 6000, TRIES = 10;
    /** Most columns followed, well past what the sharpest view holds (some 37,000); past it the farthest are dropped. */
    int most = 1 << 17;

    private final Long2ObjectOpenHashMap<Guess> guesses = new Long2ObjectOpenHashMap<>();
    private final ArrayDeque<Guess> asking = new ArrayDeque<>();
    /** Those whose data is there: the ones tried least first, then the nearest. */
    private PriorityQueue<Guess> ready = new PriorityQueue<>(Comparator.<Guess>comparingInt(g -> g.tries).thenComparingDouble(g -> g.rank));

    int size() { return guesses.size(); }
    boolean follows(long key) { return guesses.containsKey(key); }

    /** A player was sent this column with a guess. {@code dropped} is told of those no longer followed for want of room. */
    void follow(long key, Players players, LongConsumer dropped) {
        Guess guess = guesses.get(key);
        if (guess != null) {
            if (!guess.toAsk && !guess.ready) changed(key);
            return;
        }
        guesses.put(key, guess = new Guess(key));
        queue(guess);
        if (guesses.size() > most) trim(key, players, dropped);
    }

    /** It came out different from what was held: its tries start over. */
    void changed(long key) {
        Guess guess = guesses.get(key);
        if (guess == null) return;
        if (guess.ready) {
            ready.remove(guess);
            guess.tries = 0;
            ready.add(guess);
            return;
        }
        guess.tries = 0;
        if (!guess.toAsk) queue(guess);
    }

    private void queue(Guess guess) {
        guess.toAsk = true;
        asking.add(guess);
    }

    private void forget(Guess guess) {
        guess.gone = true;
        guesses.remove(guess.key);
    }

    /** Asks about the next few whose turn it is, and forgets those nobody holds. */
    void ask(int tick, Players players, java.util.function.LongPredicate dataReady) {
        for (int left = Math.min(asking.size(), ASKED); left > 0; left--) {
            Guess guess = asking.poll();
            if (guess.gone) continue;
            if (tick < guess.askAt || tick < guess.notBefore) asking.add(guess);
            else if (!players.holds(guess.key)) forget(guess);
            else {
                guess.askAt = tick + ASK_TICKS;
                if (!dataReady.test(guess.key)) asking.add(guess);
                else {
                    guess.toAsk = false;
                    guess.ready = true;
                    guess.rank = players.distance(guess.key);
                    ready.add(guess);
                }
            }
        }
    }

    /** The column to make again now, or {@link FarSchedule#NONE}. */
    long next(int tick, Players players) {
        for (Guess guess; (guess = ready.poll()) != null; ) {
            if (guess.gone) continue;
            guess.ready = false;
            if (!players.holds(guess.key)) {
                forget(guess);
                continue;
            }
            guess.tries++;
            guess.notBefore = tick + Math.min(LONGEST_WAIT, FIRST_WAIT << (guess.tries - 1));
            // Back in the queue before it is made, so nothing that happens to the job can strand it.
            if (guess.tries < TRIES) queue(guess);
            return guess.key;
        }
        return FarSchedule.NONE;
    }

    /** The players have moved: orders the ready ones by where they are now. */
    void rank(Players players) {
        if (ready.isEmpty()) return;
        List<Guess> all = new ArrayList<>(ready);
        ready.clear();
        for (Guess guess : all) {
            guess.rank = players.distance(guess.key);
            ready.add(guess);
        }
    }

    /** Makes room: those nobody holds go, and then the farthest from everyone, a sixteenth of the room at once. */
    private void trim(long newest, Players players, LongConsumer dropped) {
        List<Guess> all = new ArrayList<>(guesses.values());
        for (Guess guess : all) {
            // The newest is being sent now, and counts as held only once it is.
            if (guess.key != newest && !players.holds(guess.key)) forget(guess);
            else guess.rank = players.distance(guess.key);
        }
        int room = most - most / 16;
        if (guesses.size() > room) {
            all.removeIf(guess -> guess.gone);
            all.sort(Comparator.comparingDouble(guess -> -guess.rank));
            for (int i = 0; guesses.size() > room; i++) {
                forget(all.get(i));
                dropped.accept(all.get(i).key);
            }
        }
        ready.removeIf(guess -> guess.gone);
        asking.removeIf(guess -> guess.gone);
        rank(players);
    }
}
