package dev.burpscope;

import java.time.Instant;
import java.util.ArrayList;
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

    record Snapshot(long revision, List<Row> rows, long evicted, boolean importLimited) {}

    private final Map<Integer, Row> live = new LinkedHashMap<>();
    private List<Row> imported = List.of();
    private long generation;
    private long revision;
    private long evicted;
    private boolean importLimited;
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
        if (expectedGeneration != generation) {
            return false;
        }
        imported = List.copyOf(rows);
        importLimited = limited;
        revision++;
        return true;
    }

    synchronized Snapshot snapshotAfter(long previousRevision) {
        if (previousRevision == revision) {
            return null;
        }
        List<Row> rows = new ArrayList<>(live.size() + imported.size());
        rows.addAll(live.values());
        rows.addAll(imported);
        return new Snapshot(revision, List.copyOf(rows), evicted, importLimited);
    }

    synchronized void clear() {
        generation++;
        revision++;
        live.clear();
        imported = List.of();
        evicted = 0;
        importLimited = false;
    }
}
