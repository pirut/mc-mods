package io.bugcourier.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SubmitBodyTest {
    private static Report report() {
        Report r = new Report("survey", "Survey", "0.1.0");
        r.setTitle("Sign \"floats\"");
        r.setDescription("Line one\nLine two\ttab \\ back\u0001");
        r.environment().put("Minecraft", "1.21.1");
        r.attachments().add(new Attachment("latest.log", "Game log", "x".repeat(250_000) + "END", true));
        r.attachments().add(new Attachment("crash-report.txt", "Crash", "secret", false));
        return r;
    }

    @Test
    void writesFormatOne() {
        String json = SubmitBody.json(report(), List.of("player-report"), "0.2.0");
        assertTrue(json.startsWith("{\"format\":1,\"type\":\"malfunction\",\"summary\":\"[0.1.0] Sign \\\"floats\\\"\""));
        assertTrue(json.contains("\"details\":\"Line one\\nLine two\\ttab \\\\ back\\u0001\""));
        assertTrue(json.contains("\"source\":\"bugcourier\""));
        assertTrue(json.contains("\"mod\":{\"id\":\"survey\",\"name\":\"Survey\",\"version\":\"0.1.0\"}"));
        assertTrue(json.contains("\"environment\":{\"Minecraft\":\"1.21.1\"}"));
        assertTrue(json.contains("\"labels\":[\"player-report\"]"));
        assertFalse(json.contains("\"player\""));
        assertFalse(json.contains("secret"), "unticked files stay out");
        // Logs keep their end.
        assertTrue(json.contains("END\"}]"));
        assertTrue(json.length() < 210_000);
    }

    @Test
    void labelSetsTypeAndPlayerIsOptIn() {
        Report r = report();
        r.setPlayer("Steve");
        String json = SubmitBody.json(r, List.of("Observation"), "0.2.0");
        assertTrue(json.contains("\"type\":\"observation\""));
        assertTrue(json.contains("\"player\":\"Steve\""));
    }

    @Test
    void readsAnswers() {
        assertEquals("FR-000123", SubmitBody.ref("{\"ok\":true,\"ref\":\"FR-000123\"}").orElseThrow());
        assertEquals("Report is \"too\" large.", SubmitBody.error("{\"ok\":false,\"error\":\"Report is \\\"too\\\" large.\"}").orElseThrow());
        assertTrue(SubmitBody.ref("not json").isEmpty());
    }
}
