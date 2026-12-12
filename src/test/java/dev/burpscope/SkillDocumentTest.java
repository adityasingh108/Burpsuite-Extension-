package dev.burpscope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkillDocumentTest {
    @TempDir Path directory;

    @Test
    void readsSelectedFilesAndOnlyTheMainDocumentOfEachFolder() throws IOException {
        Path folder = Files.createDirectory(directory.resolve("reference"));
        Path main = Files.writeString(folder.resolve("SKILL.md"), "\uFEFF# Notes\nRésumé");
        Files.writeString(folder.resolve("extra.md"), "Other document");
        Path json = Files.writeString(directory.resolve("details.JSON"), "{\"value\":12}");
        var docs = SkillDocument.importFiles(List.of(), List.of(folder, json));
        assertEquals(2, docs.size());
        assertEquals(new SkillDocument(main, "# Notes\nRésumé"), docs.get(0));
        assertEquals(new SkillDocument(json, "{\"value\":12}"), docs.get(1));
    }

    @Test
    void refreshesTheSameFileAndDistinguishesIdenticalFileNamesInDifferentFolders() throws IOException {
        Path first = Files.createDirectory(directory.resolve("one")).resolve("SKILL.md");
        Path second = Files.createDirectory(directory.resolve("two")).resolve("SKILL.md");
        Files.writeString(first, "First");
        Files.writeString(second, "Second");
        var initial = SkillDocument.importFiles(List.of(), List.of(first, second));
        Files.writeString(first, "Updated");
        var updated = SkillDocument.importFiles(initial, List.of(first.getParent(), first));
        assertEquals(List.of(initial.get(1), new SkillDocument(first, "Updated")), updated);
        assertEquals("First", initial.get(0).text());
    }

    @Test
    void aFailedBatchPreservesThePreviousSnapshot() throws IOException {
        Path existing = Files.writeString(directory.resolve("notes.markdown"), "Original");
        var current = SkillDocument.importFiles(List.of(), List.of(existing));
        Files.writeString(existing, "Edited");
        Path invalid = directory.resolve("broken.json");
        for (String content : List.of("{", "{} {}", "{'bad': true}", "[1,]")) {
            Files.writeString(invalid, content);
            assertThrows(IOException.class, () -> SkillDocument.importFiles(current, List.of(existing, invalid)));
            assertEquals("Original", current.get(0).text());
        }
    }

    @Test
    void rejectsInvalidTextAndFilesOutsideTheImportLimits() throws IOException {
        Path invalidBytes = Files.write(directory.resolve("invalid.md"), new byte[]{(byte) 0xFF});
        Path binary = Files.writeString(directory.resolve("binary.md"), "a\0b");
        Path oversized = Files.write(directory.resolve("large.md"), new byte[256 * 1024 + 1]);
        Path unsupported = Files.writeString(directory.resolve("data.csv"), "a,b");
        for (Path file : List.of(invalidBytes, binary, oversized, unsupported, directory)) {
            assertThrows(IOException.class, () -> SkillDocument.importFiles(List.of(), List.of(file)));
        }
    }
}
