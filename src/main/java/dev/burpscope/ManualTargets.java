package dev.burpscope;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

final class ManualTargets {
    private static final int MAX_ENTRIES = 1_000;
    private static final int MAX_CHARACTERS = 300_000;

    record Entry(String origin, int requests) {}

    private ManualTargets() {}

    static List<Entry> parse(String text) {
        if (text.length() > MAX_CHARACTERS) {
            throw new IllegalArgumentException("The list exceeds 300,000 characters.");
        }
        List<Entry> entries = new ArrayList<>();
        Map<String, Integer> firstLine = new HashMap<>();
        int lineNumber = 0;
        var lines = text.lines().iterator();
        while (lines.hasNext()) {
            lineNumber++;
            String line = lines.next().strip();
            if (line.isEmpty()) {
                continue;
            }
            if (entries.size() == MAX_ENTRIES) {
                throw invalid(lineNumber, "The list exceeds 1,000 entries.");
            }
            String[] fields = line.split("\\s+", 2);
            String origin = normalizeOrigin(fields[0], lineNumber);
            int requests = fields.length == 2 ? parseCount(fields[1], lineNumber) : 0;
            Integer previous = firstLine.putIfAbsent(origin, lineNumber);
            if (previous != null) {
                throw invalid(lineNumber, "This origin already appears on line " + previous + ".");
            }
            entries.add(new Entry(origin, requests));
        }
        return List.copyOf(entries);
    }

    private static String normalizeOrigin(String input, int lineNumber) {
        String address = input;
        if (!input.contains("://")) {
            // A bare IPv6 host needs brackets when placed in a URI.
            if (!input.startsWith("[") && input.indexOf(':') != input.lastIndexOf(':')) {
                String host = input.endsWith("/") ? input.substring(0, input.length() - 1) : input;
                address = "[" + host + "]";
            }
            address = "https://" + address;
        }
        URI uri;
        try {
            uri = URI.create(address);
        } catch (IllegalArgumentException exception) {
            throw invalid(lineNumber, "Enter a valid host or HTTP(S) origin.");
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null
                || uri.getHost().length() > 254 || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(uri.getRawPath().isEmpty() || uri.getRawPath().equals("/"))) {
            throw invalid(lineNumber, "Enter only a host or HTTP(S) origin with an optional port.");
        }
        int port = uri.getPort();
        if (uri.getRawAuthority().endsWith(":") || port == 0 || port > 65_535) {
            throw invalid(lineNumber, "Use a port from 1 to 65535.");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String origin = scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT);
        int defaultPort = scheme.equals("https") ? 443 : 80;
        return port == -1 || port == defaultPort ? origin : origin + ":" + port;
    }

    private static int parseCount(String value, int lineNumber) {
        if (value.matches("[0-9]+")) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException overflow) {
                throw invalid(lineNumber, "The request count exceeds 2,147,483,647.");
            }
        }
        throw invalid(lineNumber, "Use a nonnegative whole number for the request count.");
    }

    private static IllegalArgumentException invalid(int lineNumber, String reason) {
        return new IllegalArgumentException("Line " + lineNumber + " — " + reason);
    }

    static String format(List<Entry> entries) {
        return entries.stream().map(entry -> entry.origin() + " " + entry.requests())
                .collect(Collectors.joining("\n"));
    }
}
