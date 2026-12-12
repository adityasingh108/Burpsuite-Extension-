package dev.burpscope;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ReviewWorkbenchTest {
    private static final CaptureStore.Row REQUEST =
            new CaptureStore.Row(Instant.EPOCH, "http://private.example", "GET", "/private-path", "Selection", null);

    @Test
    void distinguishesObservedRequestsFromRoutesAndChecks() {
        PassiveReview review = PassiveReview.from(List.of(REQUEST, REQUEST.withStatus(503)));
        assertEquals(new PassiveReview(2, 1, 2, 1, 1), review);
        assertFalse(review.aggregate().contains("private"));
    }

    @Test
    void clearingAttachmentsPreservesSiteMapAndHistory() {
        CaptureStore store = new CaptureStore();
        store.replaceImport(store.generation(), CaptureStore.ImportSource.SITE_MAP, List.of(REQUEST), false);
        store.replaceImport(store.generation(), CaptureStore.ImportSource.PROXY_HISTORY, List.of(REQUEST), false);
        store.replaceImport(store.generation(), CaptureStore.ImportSource.SELECTION, List.of(REQUEST), true);
        store.clearSelection();
        CaptureStore.Snapshot snapshot = store.snapshotAfter(-1);
        assertEquals(2, snapshot.rows().size());
        assertFalse(snapshot.importLimited());
    }

    @Test
    void workbenchBuildsAndClosesOnSwingThread() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ReviewPanel panel = new ReviewPanel(new CaptureStore(), () -> "", () -> "");
            try {
                var tabs = (javax.swing.JTabbedPane) panel.getComponent(0);
                assertEquals(List.of("Targets", "Workspace", "Skills", "Settings"),
                        java.util.stream.IntStream.range(0, tabs.getTabCount()).mapToObj(tabs::getTitleAt).toList());
                assertInstanceOf(TargetsPanel.class, tabs.getSelectedComponent());
                var workspace = (javax.swing.JPanel) tabs.getComponentAt(tabs.indexOfTab("Workspace"));
                assertTrue(java.util.Arrays.stream(workspace.getComponents())
                        .anyMatch(javax.swing.JSplitPane.class::isInstance));
            } finally {
                panel.close();
            }
        });
    }

    @Test
    void providerReceivesOnlyReportInstructionsAndAggregates() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> request = new AtomicReference<>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] result = "{\"choices\":[{\"message\":{\"content\":\"Draft ready.\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, result.length);
                exchange.getResponseBody().write(result);
            }
        });
        server.start();
        try {
            ReportClient client = new ReportClient("http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "example/model", "");
            PassiveReview counts = PassiveReview.from(List.of(REQUEST));
            assertEquals("Draft ready.", client.draft(counts, ReportClient.Draft.SUMMARY));
            var body = JsonParser.parseString(request.get()).getAsJsonObject();
            var user = body.getAsJsonArray("messages").get(1).getAsJsonObject();
            assertEquals(ReportClient.Draft.SUMMARY.instruction + "\n\n" + counts.aggregate(),
                    user.get("content").getAsString());
            assertFalse(request.get().contains("private"));
            assertFalse(body.has("tools"));
        } finally {
            server.stop(0);
        }
    }
}
