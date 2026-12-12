package dev.burpscope;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ManualTargetsTest {
    @Test
    void normalizesManualEntriesAndRoundTripsCounts() {
        List<ManualTargets.Entry> parsed = ManualTargets.parse("""
                API.Example.test   28
                http://api.example.test:80/ 3

                example.test:8443
                [::1]:8080 5
                """);
        assertEquals(List.of(
                new ManualTargets.Entry("https://api.example.test", 28),
                new ManualTargets.Entry("http://api.example.test", 3),
                new ManualTargets.Entry("https://example.test:8443", 0),
                new ManualTargets.Entry("https://[::1]:8080", 5)
        ), parsed);
        assertEquals(parsed, ManualTargets.parse(ManualTargets.format(parsed)));
        assertTrue(ManualTargets.parse("  \n\n").isEmpty());
    }

    @Test
    void identifiesBothLinesForEquivalentOrigins() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> ManualTargets.parse("EXAMPLE.test\n\nhttps://example.test:443/ 2"));
        assertTrue(error.getMessage().contains("Line 3"));
        assertTrue(error.getMessage().contains("line 1"));
    }

    @Test
    void rejectsMalformedEntriesAndReportsPhysicalLineNumbers() {
        for (String bad : List.of("ftp://example.test", "https://a@b.test", "example.test/path",
                "example.test?param", "example.test#fragment", "example.test:0", "example.test:65536",
                "example.test -1", "example.test 2147483648", "example.test 1 2")) {
            var error = assertThrows(IllegalArgumentException.class,
                    () -> ManualTargets.parse("ok.test\n" + bad), bad);
            assertTrue(error.getMessage().startsWith("Line 2"), bad);
        }
    }

    @Test
    void enforcesLimitsBeforeReplacingTheList() {
        var input = new StringBuilder();
        for (int i = 0; i < 1_000; i++) {
            input.append(i).append(".example.test\n");
        }
        assertEquals(1_000, ManualTargets.parse(input.toString()).size());
        assertThrows(IllegalArgumentException.class, () -> ManualTargets.parse(input + "extra.test"));
        assertThrows(IllegalArgumentException.class, () -> ManualTargets.parse(" ".repeat(300_001)));
    }
}
