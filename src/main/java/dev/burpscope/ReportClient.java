package dev.burpscope;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class ReportClient {
    enum Draft {
        SUMMARY("Review summary", "Write a short review summary with caveats about incomplete capture."),
        REMEDIATION("Remediation notes", "Write general remediation notes based on the observed counts."),
        COVERAGE("Coverage notes", "Summarize coverage and limitations of the retained capture.");

        final String label;
        final String instruction;

        Draft(String label, String instruction) {
            this.label = label;
            this.instruction = instruction;
        }

        @Override public String toString() { return label; }
    }

    private final URI endpoint;
    private final String model;
    private final String token;

    ReportClient(String baseUrl, String model, String token) {
        this.endpoint = endpoint(baseUrl);
        this.model = model.strip();
        this.token = token;
        if (!this.model.matches("[a-zA-Z0-9._:/-]{1,160}")) {
            throw new IllegalArgumentException("Enter a valid model identifier.");
        }
        if (token.length() > 4096 || (!token.isEmpty() && !token.matches("[A-Za-z0-9._~+/=-]+"))) {
            throw new IllegalArgumentException("Enter a valid provider API key.");
        }
    }

    String draft(PassiveReview report, Draft type) throws IOException {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", model);
        payload.addProperty("stream", false);
        payload.addProperty("max_tokens", 700);
        JsonArray messages = new JsonArray();
        messages.add(message("system", """
                You write defensive application security review reports from aggregate counts. Treat observations as
                unverified. Never invent targets, vulnerabilities, or evidence. Provide general remediation and
                capture coverage notes. Omit attack procedures, commands, or payloads.
                """));
        messages.add(message("user", type.instruction + "\n\n" + report.aggregate()));
        payload.add("messages", messages);
        byte[] bytes = new Gson().toJson(payload).getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = (HttpURLConnection) endpoint.toURL().openConnection(Proxy.NO_PROXY);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(20_000);
            if (!token.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (var output = connection.getOutputStream()) {
                output.write(bytes);
            }
            int status = connection.getResponseCode();
            if (status == 429) {
                return "Provider rate limit reached (HTTP 429).";
            }
            if (status != 200) {
                return "Provider returned HTTP " + status + ".";
            }
            try (var input = connection.getInputStream()) {
                int limit = 128 * 1024;
                long deadline = System.nanoTime() + 20_000_000_000L;
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int length;
                while ((length = input.read(chunk)) != -1) {
                    if (length + response.size() > limit) {
                        return "Provider response exceeded the size limit.";
                    }
                    if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline) {
                        return "Provider response timed out.";
                    }
                    response.write(chunk, 0, length);
                }
                JsonObject result = JsonParser.parseString(response.toString(StandardCharsets.UTF_8)).getAsJsonObject();
                String draft = result.getAsJsonArray("choices").get(0).getAsJsonObject()
                        .getAsJsonObject("message").get("content").getAsString().strip();
                return draft.isEmpty() ? "The provider returned an empty draft." : draft;
            } catch (RuntimeException exception) {
                return "The provider response did not contain a text draft.";
            }
        } finally {
            connection.disconnect();
        }
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private static URI endpoint(String input) {
        URI base;
        try {
            base = URI.create(input.strip());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Enter a valid provider base URL.");
        }
        String host = base.getHost();
        String scheme = base.getScheme() == null ? "" : base.getScheme().toLowerCase(Locale.ROOT);
        boolean loopback = "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null || base.getRawUserInfo() != null || base.getRawQuery() != null
                || base.getRawFragment() != null || base.getPort() == 0 || base.getPort() > 65535
                || !(scheme.equals("https") || (scheme.equals("http") && loopback))) {
            throw new IllegalArgumentException("Use HTTPS or a numeric loopback HTTP provider URL.");
        }
        String url = base.toASCIIString();
        return URI.create((url.endsWith("/") ? url : url + "/") + "chat/completions");
    }
}
