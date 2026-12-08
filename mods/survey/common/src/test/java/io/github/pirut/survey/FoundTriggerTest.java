package io.github.pirut.survey;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundTriggerTest {
    @Test
    void conditionsMatch() {
        var any = new FoundTrigger.Instance(Optional.empty(), Optional.empty(), Optional.empty());
        var one = new FoundTrigger.Instance(Optional.empty(), Optional.of("001"), Optional.empty());
        var five = new FoundTrigger.Instance(Optional.empty(), Optional.empty(), Optional.of(5));
        assertTrue(any.matches("007", 1));
        assertTrue(one.matches("001", 1));
        assertFalse(one.matches("002", 2));
        assertFalse(five.matches("004", 4));
        assertTrue(five.matches("005", 5));
    }
}
