package dev.burpscope;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CaptureStore {
    static final int LIMIT = 2_000;

    record Row(Instant observed, String origin, String method, String path,
               String source, Integer status) {
        Row withStatus(int newStatus) {
            return new Row(observed, origin, method, path, source, newStatus);
        }
    }

    enum ImportSource { SITE_MAP, PROXY_HISTORY, SELECTION }

    record Snapshot(long revision, long generation, List<Row> rows, long evicted, boolean importLimited) {}

    private record Import(List<Row> rows, boolean limited) {}

    private final Map<Integer, Row> live = new LinkedHashMap<>();
    private final Map<ImportSource, Import> imports = new EnumMap<>(ImportSource.class);
    private long generation;
    private long revision;
    private long evicted;
    private boolean enabled;

    synchronized long generation() {
        return generation;
    }

    synchronized long liveGeneration() {
        return enabled ? generation : -1;
    }

    synchronized void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    synchronized void observe(long expectedGeneration, int messageId, Row row) {
        if (!enabled || expectedGeneration != generation) {
            return;
        }
        live.put(messageId, row);
        if (live.size() > LIMIT) {
            live.remove(live.keySet().iterator().next());
            evicted++;
        }
        revision++;
    }

    synchronized void complete(int messageId, int status) {
        Row row = live.get(messageId);
        if (row != null) {
            live.put(messageId, row.withStatus(status));
            revision++;
        }
    }

    synchronized boolean replaceImport(long expectedGeneration, List<Row> rows, boolean limited) {
        return replaceImport(expectedGeneration, ImportSource.SITE_MAP, rows, limited);
    }

    synchronized boolean replaceImport(long expectedGeneration, ImportSource source, List<Row> rows, boolean limited) {
        if (expectedGeneration != generation) {
            return false;
        }
        imports.put(source, new Import(List.copyOf(rows), limited));
        revision++;
        return true;
    }

    synchronized void clearSelection() {
        imports.remove(ImportSource.SELECTION);
        revision++;
    }

    synchronized Snapshot snapshotAfter(long previousRevision) {
        if (previousRevision == revision) {
            return null;
        }
        List<Row> rows = new ArrayList<>(live.values());
        imports.values().forEach(value -> rows.addAll(value.rows()));
        boolean limited = imports.values().stream().anyMatch(Import::limited);
        return new Snapshot(revision, generation, List.copyOf(rows), evicted, limited);
    }

    synchronized void clear() {
        generation++;
        revision++;
        live.clear();
        imports.clear();
        evicted = 0;
    }
}
