package dev.burpscope;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class McpClientTest {
    @Test
    void handshakeListsToolsAndClosesSessionWithoutCallingTools() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> methods = new ArrayList<>();
        AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        server.createContext("/mcp", exchange -> {
            try (exchange) {
                assertEquals("Bearer sample-token", exchange.getRequestHeaders().getFirst("Authorization"));
                if (exchange.getRequestMethod().equals("DELETE")) {
                    assertSessionHeaders(exchange);
                    methods.add("DELETE");
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }

                String payload = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                JsonObject request = JsonParser.parseString(payload).getAsJsonObject();
                String method = request.get("method").getAsString();
                methods.add(method);
                assertEquals("POST", exchange.getRequestMethod());
                if (method.equals("initialize")) {
                    assertEquals(1, request.get("id").getAsInt());
                    assertEquals("2025-11-25", request.getAsJsonObject("params").get("protocolVersion").getAsString());
                    exchange.getResponseHeaders().set("Mcp-Session-Id", "fixture-session");
                    respond(exchange, """
                            {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18",
                            "serverInfo":{"name":"fixture","version":"1"},"capabilities":{"tools":{}}}}
                            """);
                } else {
                    assertSessionHeaders(exchange);
                    switch (method) {
                        case "notifications/initialized" -> {
                            assertFalse(request.has("id"));
                            exchange.sendResponseHeaders(202, -1);
                        }
                        case "tools/list" -> {
                            assertEquals(2, request.get("id").getAsInt());
                            assertFalse(request.has("params"));
                            respond(exchange, """
                                    {"jsonrpc":"2.0","id":2,"result":{"tools":[
                                    {"name":"fixture","inputSchema":{"type":"object"}}],"nextCursor":"2"}}
                                    """);
                        }
                        default -> fail("Unexpected method " + method);
                    }
                }
            } catch (Throwable exception) {
                serverFailure.set(exception);
            }
        });
        server.start();
        try {
            McpClient client = new McpClient("http://127.0.0.1:" + server.getAddress().getPort() + "/mcp",
                    "sample-token");
            McpClient.ProbeResult result = client.probe();
            assertNull(serverFailure.get());
            assertEquals(new McpClient.ProbeResult("2025-06-18", true, 1, true), result);
            assertEquals(List.of("initialize", "notifications/initialized", "tools/list", "DELETE"), methods);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsPlainHttpOffLoopbackAndCredentialsInEndpoint() {
        assertThrows(IllegalArgumentException.class, () -> new McpClient("http://example.test/mcp", ""));
        assertThrows(IllegalArgumentException.class, () -> new McpClient("https://secret@example.test/mcp", ""));
        assertThrows(IllegalArgumentException.class, () -> new McpClient("https://example.test/mcp?token=x", ""));
    }

    private static void assertSessionHeaders(HttpExchange exchange) {
        assertEquals("fixture-session", exchange.getRequestHeaders().getFirst("Mcp-Session-Id"));
        assertEquals("2025-06-18", exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"));
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
    }
}
