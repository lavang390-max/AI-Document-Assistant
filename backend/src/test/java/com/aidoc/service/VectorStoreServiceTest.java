package com.aidoc.service;

import com.aidoc.model.DocumentChunk;
import com.aidoc.model.SearchResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorStoreServiceTest {

    @TempDir
    Path tempDir;

    private VectorStoreService createStore() {
        VectorStoreService store = new VectorStoreService(new ObjectMapper());
        ReflectionTestUtils.setField(store, "vectorStorageDir", tempDir.toString());
        store.init();
        return store;
    }

    @Test
    void searchSimilarChunks_enforcesStrictUserIsolation() {
        VectorStoreService store = createStore();
        store.addChunks(List.of(
                DocumentChunk.builder()
                        .id("c1").userId("userA").documentId("d1").documentName("a.txt")
                        .chunkIndex(1).pageNumber(1).content("Quy dinh hoc bong xuat sac DT001")
                        .embedding(List.of(1.0f, 0.0f))
                        .build(),
                DocumentChunk.builder()
                        .id("c2").userId("userB").documentId("d2").documentName("b.txt")
                        .chunkIndex(1).pageNumber(1).content("Bi mat noi bo cua user B")
                        .embedding(List.of(1.0f, 0.0f))
                        .build(),
                DocumentChunk.builder()
                        .id("c3").userId(null).documentId("d3").documentName("legacy.txt")
                        .chunkIndex(1).pageNumber(1).content("Chunk legacy null userId")
                        .embedding(List.of(1.0f, 0.0f))
                        .build()
        ));

        List<SearchResult> resultsA = store.searchSimilarChunks("userA", List.of(1.0f, 0.0f), "DT001", null, 5, 0.0);
        assertEquals(1, resultsA.size());
        assertEquals("c1", resultsA.get(0).getChunk().getId());

        // Null or blank userId must never leak any chunks
        assertTrue(store.searchSimilarChunks(null, List.of(1.0f, 0.0f), null, 5, 0.0).isEmpty());
        assertTrue(store.searchSimilarChunks("  ", List.of(1.0f, 0.0f), null, 5, 0.0).isEmpty());
    }

    @Test
    void persistence_retainsEmbeddingsAcrossReload() {
        VectorStoreService store1 = createStore();
        store1.addChunks(List.of(
                DocumentChunk.builder()
                        .id("c1").userId("u1").documentId("d1").documentName("doc.txt")
                        .chunkIndex(1).pageNumber(1).content("Noi dung test luu vector")
                        .embedding(List.of(0.5f, 0.5f))
                        .build()
        ));

        VectorStoreService store2 = createStore();
        List<DocumentChunk> loaded = store2.getChunksByDocumentId("u1", "d1");
        assertEquals(1, loaded.size());
        assertNotNull(loaded.get(0).getEmbedding());
        assertEquals(2, loaded.get(0).getEmbedding().size());
    }

    @Test
    void removeChunksByDocumentId_onlyDeletesMatchingUserDocument() {
        VectorStoreService store = createStore();
        store.addChunks(List.of(
                DocumentChunk.builder().id("c1").userId("userA").documentId("d1").content("A").embedding(List.of(1f)).build(),
                DocumentChunk.builder().id("c2").userId("userB").documentId("d1").content("B").embedding(List.of(1f)).build()
        ));

        store.removeChunksByDocumentId("userA", "d1");
        assertEquals(0, store.getUserChunks("userA"));
        assertEquals(1, store.getUserChunks("userB"));
    }
}

