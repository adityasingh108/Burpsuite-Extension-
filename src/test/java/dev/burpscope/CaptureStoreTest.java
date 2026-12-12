package dev.burpscope;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CaptureStoreTest {
    private static final CaptureStore.Row REQUEST =
            new CaptureStore.Row(Instant.EPOCH, "https://example.test", "GET", "/", "PROXY", null);

    @Test
    void captureRequiresOptInAndMatchesResponsesToRequests() {
        CaptureStore store = new CaptureStore();
        store.observe(store.liveGeneration(), 1, REQUEST);
        assertTrue(store.snapshotAfter(-1).rows().isEmpty());
        store.setEnabled(true);
        store.observe(store.liveGeneration(), 1, REQUEST);
        store.setEnabled(false);
        store.observe(store.liveGeneration(), 2, REQUEST);
        store.complete(2, 404);
        store.complete(1, 200);
        assertEquals(List.of(REQUEST.withStatus(200)), store.snapshotAfter(-1).rows());
    }

    @Test
    void clearInvalidatesPendingImportsAndObservations() {
        CaptureStore store = new CaptureStore();
        store.setEnabled(true);
        long oldGeneration = store.liveGeneration();
        store.observe(oldGeneration, 1, REQUEST);
        store.clear();
        store.complete(1, 200);
        store.observe(oldGeneration, 2, REQUEST);
        assertFalse(store.replaceImport(oldGeneration, List.of(REQUEST), false));
        assertTrue(store.snapshotAfter(-1).rows().isEmpty());
    }

    @Test
    void evictsOldLiveRowsAndReplacesTheSiteMapSnapshot() {
        CaptureStore store = new CaptureStore();
        store.setEnabled(true);
        for (int id = 0; id <= CaptureStore.LIMIT; id++) {
            store.observe(store.liveGeneration(), id, REQUEST);
        }
        store.complete(0, 404);
        assertTrue(store.replaceImport(store.generation(), List.of(REQUEST), true));
        assertTrue(store.replaceImport(store.generation(), List.of(REQUEST.withStatus(204)), false));
        CaptureStore.Snapshot snapshot = store.snapshotAfter(-1);
        assertEquals(CaptureStore.LIMIT + 1, snapshot.rows().size());
        assertEquals(1, snapshot.evicted());
        assertFalse(snapshot.importLimited());
        assertNull(snapshot.rows().get(0).status());
        assertEquals(204, snapshot.rows().get(CaptureStore.LIMIT).status());
        assertNull(store.snapshotAfter(snapshot.revision()));
    }
}
