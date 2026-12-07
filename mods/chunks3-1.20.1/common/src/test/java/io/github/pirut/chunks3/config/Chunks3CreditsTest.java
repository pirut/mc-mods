package io.github.pirut.chunks3.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The bundled Credits list reads, thanks Voxy and Distant Horizons, and lists no bots or the author as community. */
class Chunks3CreditsTest {
    private static Chunks3Credits bundled() throws Exception {
        try (InputStream in = Chunks3CreditsTest.class.getResourceAsStream("/assets/chunks3/" + Chunks3Credits.PATH)) {
            assertNotNull(in, "credits.json is bundled");
            return Chunks3Credits.read(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test void theBundledCreditsThankTheProjectsTheEngineLearnedFrom() throws Exception {
        Chunks3Credits credits = bundled();
        assertTrue(credits.software().stream().anyMatch(s -> s.name().contains("Voxy")));
        assertTrue(credits.software().stream().noneMatch(s -> s.thanks().isBlank() || s.thanks().contains("](")), "thank-you lines are plain text");
    }

    @Test void botsAndTheAuthorAreNotListedAsCommunity() throws Exception {
        Chunks3Credits credits = bundled();
        for (String name : credits.issueReporters()) assertFalse(name.endsWith("[bot]") || name.equalsIgnoreCase("pirut"), name);
        for (String name : credits.contributors()) assertFalse(name.endsWith("[bot]") || name.equalsIgnoreCase("pirut"), name);
    }

    @Test void missingOrOddFieldsReadAsEmpty() {
        Chunks3Credits credits = Chunks3Credits.read(new StringReader("{\"software\":[{\"name\":\"X\"},{\"thanks\":\"no name\"}],\"issueReporters\":[\"a\",\"\"]}"));
        assertEquals(1, credits.software().size());
        assertEquals("", credits.software().get(0).thanks());
        assertEquals(1, credits.issueReporters().size());
        assertTrue(credits.data().isEmpty());
    }
}
