package dev.burpscope;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.handler.HttpHandler;
import burp.api.montoya.http.handler.HttpRequestToBeSent;
import burp.api.montoya.http.handler.HttpResponseReceived;
import burp.api.montoya.http.handler.RequestToBeSentAction;
import burp.api.montoya.http.handler.ResponseReceivedAction;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.http.message.requests.MalformedRequestException;

import javax.swing.SwingUtilities;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScopeReviewExtension implements BurpExtension {
    private final CaptureStore store = new CaptureStore();
    private final AtomicBoolean unloaded = new AtomicBoolean();
    private ReviewPanel panel;

    @Override
    public void initialize(MontoyaApi api) {
        api.extension().setName("Scope Review");
        api.extension().registerUnloadingHandler(() -> {
            unloaded.set(true);
            store.setEnabled(false);
            store.clear();
            SwingUtilities.invokeLater(() -> {
                if (panel != null) {
                    panel.close();
                    panel = null;
                }
            });
        });
        api.scope().registerScopeChangeHandler(event -> store.clear());
        api.http().registerHttpHandler(new HttpHandler() {
            @Override
            public RequestToBeSentAction handleHttpRequestToBeSent(HttpRequestToBeSent request) {
                long generation = store.liveGeneration();
                if (generation >= 0 && !unloaded.get()) {
                    CaptureStore.Row row = toRow(api, request, request.toolSource().toolType().name(), null);
                    if (row != null) {
                        store.observe(generation, request.messageId(), row);
                    }
                }
                return RequestToBeSentAction.continueWith(request);
            }

            @Override
            public ResponseReceivedAction handleHttpResponseReceived(HttpResponseReceived response) {
                store.complete(response.messageId(), response.statusCode());
                return ResponseReceivedAction.continueWith(response);
            }
        });

        SwingUtilities.invokeLater(() -> {
            if (unloaded.get()) {
                return;
            }
            panel = new ReviewPanel(store, () -> importSiteMap(api));
            api.userInterface().registerSuiteTab("Scope Review", panel);
        });
    }

    private String importSiteMap(MontoyaApi api) {
        long generation = store.generation();
        List<CaptureStore.Row> rows = new ArrayList<>();
        boolean limited = false;
        for (HttpRequestResponse exchange : api.siteMap().requestResponses()) {
            if (unloaded.get() || Thread.currentThread().isInterrupted()) {
                return "Import cancelled.";
            }
            Integer status = exchange.hasResponse() ? (int) exchange.response().statusCode() : null;
            CaptureStore.Row row = toRow(api, exchange.request(), "Site map", status);
            if (row != null) {
                if (rows.size() == CaptureStore.LIMIT) {
                    limited = true;
                    break;
                }
                rows.add(row);
            }
        }
        if (!store.replaceImport(generation, rows, limited)) {
            return "Import discarded because capture was cleared or scope changed.";
        }
        return "Imported " + rows.size() + " in-scope site map rows.";
    }

    private static CaptureStore.Row toRow(MontoyaApi api, HttpRequest request, String source, Integer status) {
        try {
            String url = request.url();
            if (!api.scope().isInScope(url)) {
                return null;
            }
            URI uri = URI.create(url);
            String host = uri.getHost();
            String scheme = uri.getScheme();
            if (host == null || scheme == null) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) {
                return null;
            }
            int port = uri.getPort();
            boolean defaultPort = port == -1 || port == (scheme.equals("https") ? 443 : 80);
            String origin = scheme + "://" + host.toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) {
                path = "/";
            }
            return new CaptureStore.Row(Instant.now(), origin, clip(request.method(), 32),
                    clip(path, 512), source, status);
        } catch (IllegalArgumentException | MalformedRequestException ignored) {
            return null;
        }
    }

    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
