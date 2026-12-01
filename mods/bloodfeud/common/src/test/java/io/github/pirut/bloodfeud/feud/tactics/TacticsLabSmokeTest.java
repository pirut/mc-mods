package io.github.pirut.bloodfeud.feud.tactics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** C0.2's {@link TacticsLab} on tiny sizes: it runs, reports and writes its CSV. No timing is asserted. */
class TacticsLabSmokeTest {
    @Test
    void runsOnTinySizes(@TempDir Path dir) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        List<TacticsLab.Row> rows;
        try (PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8)) {
            rows = TacticsLab.run(new int[] {2, 5}, new int[] {10, 40}, 5, 8, out);
        }
        String text = buf.toString(StandardCharsets.UTF_8);
        System.out.print(text);
        assertEquals(8, rows.size(), "2 implementations x 2 x 2 sizes");
        for (TacticsLab.Row r : rows) {
            assertTrue(Double.isFinite(r.cpuMs()) && r.cpuMs() >= 0, "cpu " + r);
            assertTrue(r.leaderP95Us() >= r.leaderP50Us() && r.leaderMaxUs() >= r.leaderP95Us(), "percentiles " + r);
            assertTrue(r.allocKb() > 0, "allocation " + r);
        }
        assertTrue(text.contains("C0.2 gate: not evaluated"), "gate line for sizes without L=50, U=1000");
        Path csv = dir.resolve("lab.csv");
        TacticsLab.writeCsv(rows, csv);
        List<String> lines = Files.readAllLines(csv);
        assertEquals(9, lines.size(), "header + one line per row");
        assertTrue(lines.get(0).startsWith("impl,bands,units"));
    }
}
