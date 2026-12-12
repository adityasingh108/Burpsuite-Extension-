package dev.burpscope;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

record SkillDocument(Path file, String text) {
    static final int MAX_FILES = 64;
    private static final int MAX_BYTES = 256 * 1024;

    static List<SkillDocument> importFiles(List<SkillDocument> current, List<Path> selected) throws IOException {
        Map<Path, SkillDocument> documents = new LinkedHashMap<>();
        for (SkillDocument existing : current) {
            documents.put(existing.file(), existing);
        }
        for (Path path : selected) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Import cancelled.");
            }
            Path file = Files.isDirectory(path) ? path.resolve("SKILL.md") : path;
            file = file.toAbsolutePath().normalize();
            if (documents.size() >= MAX_FILES && !documents.containsKey(file)) {
                throw new IOException("The library holds up to " + MAX_FILES + " files.");
            }
            // Keep newly imported and refreshed documents together at the end of the list.
            documents.remove(file);
            documents.put(file, read(file));
        }
        return List.copyOf(documents.values());
    }

    private static SkillDocument read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("Choose a readable file or a folder containing SKILL.md.");
        }
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".md") && !lower.endsWith(".markdown") && !lower.endsWith(".json")) {
            throw new IOException("Choose a Markdown or JSON file.");
        }

        byte[] bytes;
        try (var input = Files.newInputStream(file)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) {
            throw new IOException(name + " exceeds the 256 KiB file limit.");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw new IOException("Save " + name + " as UTF-8 text.", exception);
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.isBlank() || text.indexOf('\0') >= 0) {
            throw new IOException(name + " must contain readable text.");
        }
        if (lower.endsWith(".json")) {
            validateJson(text, name);
        }
        return new SkillDocument(file, text);
    }

    private static void validateJson(String text, String name) throws IOException {
        try (var reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            reader.skipValue();
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("Unexpected data after JSON.");
            }
        } catch (IOException | IllegalStateException exception) {
            throw new IOException("Check the JSON syntax in " + name + ".", exception);
        }
    }

    @Override
    public String toString() {
        Path parent = file.getParent();
        String name = file.getFileName().toString();
        if (parent == null || parent.getFileName() == null) {
            return name;
        }
        return parent.getFileName() + " / " + name;
    }
}
