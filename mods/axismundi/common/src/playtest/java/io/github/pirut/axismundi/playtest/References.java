package io.github.pirut.axismundi.playtest;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * The views shot in both the Axis Mundi world and a Default world of the same seed, and what is measured from the two
 * shots of each: a side-by-side composite (Axis left, vanilla right) and, for the views looking up, the sky coverage.
 */
final class References {
    private References() {}

    /** Which vanilla dimension a view's layer is, and how far its Axis heights sit from vanilla's. */
    enum Layer {
        OVERWORLD("minecraft:overworld", 0), NETHER("minecraft:the_nether", 400), END("minecraft:the_end", -640);

        final String dimension;
        /** Added to an Axis height to get the vanilla one. */
        final int vanillaShift;

        Layer(String dimension, int vanillaShift) {
            this.dimension = dimension;
            this.vanillaShift = vanillaShift;
        }
    }

    /**
     * One view: where the camera stands (its feet) in the Axis world, where it looks, the time of day and the render
     * distance in chunks. {@code coverage}: a view looking up, whose sky coverage is compared.
     */
    record View(String name, Layer layer, double x, double y, double z, float yaw, float pitch, String time, int renderDistance,
            boolean coverage) {
        double vanillaY() { return y + layer.vanillaShift; }
    }

    /** Render distance for the Nether and End views: what players see (vanilla's default is 12, the minimum asked 10). */
    static final int LAYER_RENDER_DISTANCE = 10;

    /**
     * Pitch of the coverage views: with the 70° field of view the frame's lower edge is 25° above the horizon, so the
     * frame holds only sky and whatever floats in it. At -40 its lower edge sat 5° up, where Chunks3's far terrain
     * shows hills that vanilla's short fog hides, which is the far view working, not the sky.
     */
    static final float UP = -60.0F;

    /**
     * The views. {@code ground}: the spawn column's feet height; {@code water}: a column of open water near spawn,
     * where the camera can stand at Y 64 with nothing overhead; {@code climb}: the column the climb is shot at.
     */
    static List<View> views(double spawnX, double ground, double spawnZ, double waterX, double waterZ, double climbX, double climbZ) {
        List<View> v = new ArrayList<>();
        int rd = 5;
        // The Overworld at the play-test's own render distance: on the ground at spawn, then 100 and 200 up the column.
        v.add(new View("ow-ground-noon-N", Layer.OVERWORLD, spawnX, ground, spawnZ, 180, -15, "noon", rd, false));
        v.add(new View("ow-ground-noon-S", Layer.OVERWORLD, spawnX, ground, spawnZ, 0, -15, "noon", rd, false));
        v.add(new View("ow-ground-midnight-N", Layer.OVERWORLD, spawnX, ground, spawnZ, 180, -25, "midnight", rd, false));
        for (int y : new int[]{100, 200}) {
            v.add(new View("ow-y" + y + "-noon-N", Layer.OVERWORLD, spawnX, y, spawnZ, 180, -10, "noon", rd, false));
            v.add(new View("ow-y" + y + "-noon-E", Layer.OVERWORLD, spawnX, y, spawnZ, 270, -10, "noon", rd, false));
            v.add(new View("ow-y" + y + "-midnight-N", Layer.OVERWORLD, spawnX, y, spawnZ, 180, -20, "midnight", rd, false));
        }
        // Looking up over open water, for the sky coverage.
        for (int y : new int[]{64, 100, 200}) {
            v.add(new View("cov-y" + y + "-N", Layer.OVERWORLD, waterX, y, waterZ, 180, UP, "noon", rd, true));
            v.add(new View("cov-y" + y + "-S", Layer.OVERWORLD, waterX, y, waterZ, 0, UP, "noon", rd, true));
        }
        int far = LAYER_RENDER_DISTANCE;
        // The End: at its floor and 60 up, where the climb's shots are, and over the main island.
        for (int y : new int[]{640, 700}) {
            v.add(new View("end-y" + y + "-N", Layer.END, climbX, y, climbZ, 180, -10, "noon", far, false));
            v.add(new View("end-y" + y + "-W", Layer.END, climbX, y, climbZ, 90, -3, "noon", far, false));
            v.add(new View("end-y" + y + "-down", Layer.END, climbX, y, climbZ, 180, 45, "noon", far, false));
        }
        v.add(new View("end-island-N", Layer.END, 0.5, 710, 0.5, 180, 40, "noon", far, false));
        v.add(new View("end-island-E", Layer.END, 0.5, 710, 0.5, 270, 40, "noon", far, false));
        // The Nether where the descent is shot.
        for (int y : new int[]{-300, -350}) {
            v.add(new View("nether-y" + y + "-N", Layer.NETHER, spawnX, y, spawnZ, 180, 0, "noon", far, false));
            v.add(new View("nether-y" + y + "-S", Layer.NETHER, spawnX, y, spawnZ, 0, 0, "noon", far, false));
            v.add(new View("nether-y" + y + "-down", Layer.NETHER, spawnX, y, spawnZ, 180, 60, "noon", far, false));
        }
        v.add(new View("flight-horizon", Layer.OVERWORLD, spawnX + 500, ground + 40, spawnZ - 200, -90, 15, "noon", rd, false));
        v.add(new View("rain-y310", Layer.OVERWORLD, spawnX, 310, spawnZ, 180, -45, "noon", rd, false));
        v.add(new View("end-night-vision", Layer.END, climbX, 642, climbZ, 180, 20, "midnight", far, false));
        return v;
    }

    static String axisShot(View view) { return "ref/" + view.name() + "-axis"; }

    static String vanillaShot(View view) { return "ref/" + view.name() + "-vanilla"; }

    static String composite(View view) { return "compare/" + view.name(); }

    /**
     * The largest difference allowed between the Axis and vanilla sky coverage of a view, as a share of the frame.
     * Both worlds draw the same terrain from the same seed, and clouds (which drift with the game's ticks, so differ
     * between the runs) count as sky, as do the sky's own gradient and haze. What is left to differ is the odd
     * anti-aliased cloud edge or leaf, well under 1%; the islet ceiling this guards against covered over a fifth of
     * the upper frame. 3% sits clear of both.
     */
    static final double COVERAGE_TOLERANCE = 0.03;

    /**
     * Share of the frame that is not sky, in a shot whose whole frame lies above the horizon. Sky is the blue of the
     * sky and its haze (blue well above red and green) or the white and grey of clouds (bright, little colour).
     * Terrain, leaves and end stone are neither.
     */
    static double skyCoverage(BufferedImage image) {
        long all = 0, solid = 0;
        for (int y = 0; y < image.getHeight(); y += 2) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                all++;
                if (!sky(image.getRGB(x, y))) solid++;
            }
        }
        return all == 0 ? 0 : solid / (double) all;
    }

    static boolean sky(int argb) {
        double r = (argb >> 16 & 0xFF) / 255.0, g = (argb >> 8 & 0xFF) / 255.0, b = (argb & 0xFF) / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        boolean blue = b - Math.max(r, g) >= 0.04;
        boolean cloud = min >= 0.55 && max - min <= 0.16;
        return blue || cloud;
    }

    /** Mean absolute difference of two same-sized images over r, g and b, 0..1; -1 when their sizes differ. */
    static double meanDifference(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return -1;
        double sum = 0;
        long n = 0;
        for (int y = 0; y < a.getHeight(); y += 2) {
            for (int x = 0; x < a.getWidth(); x += 2) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                sum += Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF)) + Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF)) + Math.abs((p & 0xFF) - (q & 0xFF));
                n += 3;
            }
        }
        return n == 0 ? 0 : sum / n / 255.0;
    }

    /** Frame luma standard deviation (0..1), for detecting a blank terrain pass under a shader pack. */
    static double contrast(BufferedImage image) {
        double sum = 0, squares = 0;
        int n = 0;
        for (int y = 0; y < image.getHeight(); y += 4) for (int x = 0; x < image.getWidth(); x += 4) {
            int rgb = image.getRGB(x, y);
            double luma = (0.2126 * ((rgb >> 16) & 255) + 0.7152 * ((rgb >> 8) & 255) + 0.0722 * (rgb & 255)) / 255;
            sum += luma;
            squares += luma * luma;
            n++;
        }
        return Math.sqrt(Math.max(0, squares/n - (sum/n)*(sum/n)));
    }

    /** Writes {@code out}: the Axis shot on the left and the vanilla one on the right, with a dark bar between. */
    static void sideBySide(BufferedImage axis, BufferedImage vanilla, Path out) throws IOException {
        int gap = 8, h = Math.max(axis.getHeight(), vanilla.getHeight());
        BufferedImage both = new BufferedImage(axis.getWidth() + gap + vanilla.getWidth(), h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < both.getWidth(); x++) both.setRGB(x, y, 0x202020);
        draw(both, axis, 0);
        draw(both, vanilla, axis.getWidth() + gap);
        Files.createDirectories(out.getParent());
        ImageIO.write(both, "png", out.toFile());
    }

    private static void draw(BufferedImage into, BufferedImage image, int left) {
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) into.setRGB(left + x, y, image.getRGB(x, y));
    }

    static BufferedImage read(Path file) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) throw new IOException("not an image: " + file);
        return image;
    }
}
