package dev.burpscope;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

final class McpClient {
    private static final String REQUESTED_VERSION = "2025-11-25";
    private static final Set<String> SUPPORTED_VERSIONS = Set.of(REQUESTED_VERSION, "2025-06-18", "2025-03-26");
    private static final int TIMEOUT_MS = 5_000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final Gson JSON = new Gson();

    private final URI endpoint;
    private final String token;
    private String protocol;
    private String session;

    record ProbeResult(String protocol, boolean toolsSupported, int firstPageCount, boolean hasMore) {
        String describe() {
            if (!toolsSupported) {
                return "Connected using MCP " + protocol + ". Server reports no tool capability.";
            }
            String quantity = hasMore ? firstPageCount + " tool(s) on the first page" : firstPageCount + " tool(s)";
            return "Connected using MCP " + protocol + ". Server reports " + quantity + ".";
        }
    }

    static final class ProbeException extends IOException {
        ProbeException(String message) {
            super(message);
        }
    }

    McpClient(String endpoint, String token) {
        this.endpoint = validateEndpoint(endpoint);
        if (token.length() > 4096 || (!token.isEmpty() && !token.matches("[A-Za-z0-9._~+/=-]+"))) {
            throw new IllegalArgumentException("Enter a valid bearer token.");
        }
        this.token = token;
    }

    ProbeResult probe() throws IOException {
        try {
            JsonObject client = new JsonObject();
            client.addProperty("name", "Burp Scope Review");
            client.addProperty("version", "0.1.0");
            JsonObject initialize = new JsonObject();
            initialize.addProperty("protocolVersion", REQUESTED_VERSION);
            initialize.add("capabilities", new JsonObject());
            initialize.add("clientInfo", client);
            JsonObject result = exchange("initialize", 1, initialize);
            protocol = stringValue(result.get("protocolVersion"));
            if (protocol == null || !SUPPORTED_VERSIONS.contains(protocol)) {
                throw new ProbeException("The server selected an unsupported MCP protocol version.");
            }
            JsonElement capabilities = result.get("capabilities");
            if (capabilities == null || !capabilities.isJsonObject()) {
                throw new ProbeException("MCP initialization did not return capabilities.");
            }
            exchange("notifications/initialized", null, null);
            if (!capabilities.getAsJsonObject().has("tools")) {
                return new ProbeResult(protocol, false, 0, false);
            }

            JsonObject listing = exchange("tools/list", 2, null);
            JsonElement tools = listing.get("tools");
            if (tools == null || !tools.isJsonArray()) {
                throw new ProbeException("The MCP server did not return a tool list.");
            }
            String cursor = stringValue(listing.get("nextCursor"));
            return new ProbeResult(protocol, true, tools.getAsJsonArray().size(), cursor != null && !cursor.isEmpty());
        } finally {
            endSession();
        }
    }

    private JsonObject exchange(String method, Integer id, JsonObject params) throws IOException {
        JsonObject message = new JsonObject();
        message.addProperty("jsonrpc", "2.0");
        message.addProperty("method", method);
        if (id != null) {
            message.addProperty("id", id);
        }
        if (params != null) {
            message.add("params", params);
        }
        byte[] payload = JSON.toJson(message).getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = connect("POST");
        try {
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (var output = connection.getOutputStream()) {
                output.write(payload);
            }
            int status = connection.getResponseCode();
            if (id == null && status == 202) {
                return null;
            }
            if (status != 200 || id == null) {
                throw new ProbeException("MCP returned HTTP " + status + " for " + method + ".");
            }
            if (id == 1) {
                String assignedSession = connection.getHeaderField("Mcp-Session-Id");
                if (assignedSession != null && !assignedSession.matches("[!-~]{1,512}")) {
                    throw new ProbeException("MCP returned an invalid session ID.");
                }
                session = assignedSession;
            }
            String contentType = connection.getContentType();
            if (contentType == null || !contentType.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
                throw new ProbeException("This connection check requires an MCP server that returns JSON responses.");
            }
            try (InputStream input = connection.getInputStream()) {
                return readResult(input, method, id);
            }
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection connect(String method) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) endpoint.toURL().openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod(method);
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setRequestProperty("Accept", "application/json, text/event-stream");
        if (!token.isEmpty()) {
            connection.setRequestProperty("Authorization", "Bearer " + token);
        }
        if (protocol != null && SUPPORTED_VERSIONS.contains(protocol)) {
            connection.setRequestProperty("MCP-Protocol-Version", protocol);
        }
        if (session != null) {
            connection.setRequestProperty("Mcp-Session-Id", session);
        }
        return connection;
    }

    private void endSession() {
        if (session == null || Thread.currentThread().isInterrupted()) {
            return;
        }
        try {
            HttpURLConnection connection = connect("DELETE");
            try {
                connection.getResponseCode();
            } finally {
                connection.disconnect();
            }
        } catch (IOException ignored) {
            // Session teardown is best effort. Servers can also expire idle sessions.
        } finally {
            session = null;
        }
    }

    private static JsonObject readResult(InputStream input, String method, int id) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000L;
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (length + body.size() > MAX_RESPONSE_BYTES) {
                throw new ProbeException("MCP response exceeded the connection check size limit.");
            }
            if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline) {
                throw new ProbeException("MCP response timed out.");
            }
            body.write(buffer, 0, length);
        }
        JsonObject envelope;
        try {
            JsonReader reader = new JsonReader(new StringReader(body.toString(StandardCharsets.UTF_8)));
            reader.setStrictness(Strictness.STRICT);
            reader.setNestingLimit(40);
            envelope = JSON.fromJson(reader, JsonObject.class);
            if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) {
                throw new ProbeException("MCP returned trailing data after its JSON response.");
            }
        } catch (RuntimeException exception) {
            throw new ProbeException("MCP returned invalid JSON.");
        }
        if (envelope == null || !"2.0".equals(stringValue(envelope.get("jsonrpc")))
                || !new com.google.gson.JsonPrimitive(id).equals(envelope.get("id"))) {
            throw new ProbeException("MCP returned an invalid JSON-RPC envelope.");
        }
        if (envelope.has("error")) {
            throw new ProbeException("MCP returned a JSON-RPC error for " + method + ".");
        }
        JsonElement result = envelope.get("result");
        if (result == null || !result.isJsonObject()) {
            throw new ProbeException("MCP did not return a result for " + method + ".");
        }
        return result.getAsJsonObject();
    }

    private static URI validateEndpoint(String value) {
        try {
            URI uri = URI.create(value.strip());
            String host = uri.getHost();
            String scheme = uri.getScheme();
            if (host != null && scheme != null && uri.getRawUserInfo() == null
                    && uri.getRawFragment() == null && uri.getRawQuery() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535) {
                scheme = scheme.toLowerCase(Locale.ROOT);
                if (scheme.equals("https") || (scheme.equals("http")
                        && (host.equals("127.0.0.1") || host.equals("[::1]")))) {
                    return uri;
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Return the same message for malformed and unsupported endpoints.
        }
        throw new IllegalArgumentException("Use an HTTPS MCP URL or a numeric loopback HTTP URL.");
    }

    private static String stringValue(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return null;
        }
        return element.getAsString();
    }
}
