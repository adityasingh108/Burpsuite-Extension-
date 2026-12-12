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
import burp.api.montoya.proxy.ProxyHttpRequestResponse;
import burp.api.montoya.ui.contextmenu.ContextMenuEvent;
import burp.api.montoya.ui.contextmenu.ContextMenuItemsProvider;
import burp.api.montoya.ui.contextmenu.MessageEditorHttpRequestResponse;

import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import java.awt.Component;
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
        api.userInterface().registerContextMenuItemsProvider(new ContextMenuItemsProvider() {
            @Override
            public List<Component> provideMenuItems(ContextMenuEvent event) {
                List<HttpRequestResponse> tableSelection = event.selectedRequestResponses();
                List<HttpRequestResponse> selected = tableSelection.isEmpty()
                        ? event.messageEditorRequestResponse().map(MessageEditorHttpRequestResponse::requestResponse)
                                .map(List::of).orElseGet(List::of)
                        : tableSelection;
                if (selected.isEmpty()) {
                    return List.of();
                }
                JMenuItem attach = new JMenuItem("Attach metadata to Scope Review");
                attach.addActionListener(action -> {
                    if (unloaded.get()) {
                        return;
                    }
                    long generation = store.generation();
                    List<CaptureStore.Row> rows = new ArrayList<>();
                    int limit = Math.min(selected.size(), 200);
                    for (HttpRequestResponse exchange : selected.subList(0, limit)) {
                        CaptureStore.Row row = siteMapRow(api, exchange, "Selection");
                        if (row != null) {
                            rows.add(row);
                        }
                    }
                    store.replaceImport(generation, CaptureStore.ImportSource.SELECTION, rows, selected.size() > limit);
                });
                return List.of(attach);
            }
        });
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
            panel = new ReviewPanel(store, () -> importSiteMap(api), () -> importProxyHistory(api));
            api.userInterface().applyThemeToComponent(panel);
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
            CaptureStore.Row row = siteMapRow(api, exchange, "Site map");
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

    private String importProxyHistory(MontoyaApi api) {
        long generation = store.generation();
        List<ProxyHttpRequestResponse> history = new ArrayList<>(api.proxy().history());
        history.sort(java.util.Comparator.comparingInt(ProxyHttpRequestResponse::id).reversed());
        List<CaptureStore.Row> rows = new ArrayList<>();
        boolean limited = false;
        for (ProxyHttpRequestResponse exchange : history) {
            if (unloaded.get() || Thread.currentThread().isInterrupted()) {
                return "Import cancelled.";
            }
            Integer status = exchange.hasResponse() ? (int) exchange.response().statusCode() : null;
            HttpRequest request = exchange.finalRequest();
            if (request == null) {
                continue;
            }
            CaptureStore.Row row = toRow(api, request, "Proxy history", status);
            if (row != null) {
                if (rows.size() == CaptureStore.LIMIT) {
                    limited = true;
                    break;
                }
                rows.add(row);
            }
        }
        if (!store.replaceImport(generation, CaptureStore.ImportSource.PROXY_HISTORY, rows, limited)) {
            return "Import discarded because capture was cleared or scope changed.";
        }
        return "Imported " + rows.size() + " in-scope Proxy history rows.";
    }

    private static CaptureStore.Row siteMapRow(MontoyaApi api, HttpRequestResponse exchange, String source) {
        Integer status = exchange.hasResponse() ? (int) exchange.response().statusCode() : null;
        return toRow(api, exchange.request(), source, status);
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
