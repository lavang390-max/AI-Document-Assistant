package com.aidoc.service;

import com.aidoc.model.DocumentChunk;
import com.aidoc.model.SearchResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class VectorStoreService {

    private final ObjectMapper objectMapper;

    @Value("${storage.vector-dir:data/vectors}")
    private String vectorStorageDir;

    private File storageDirectory;
    private final Map<String, DocumentChunk> chunkStore = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        storageDirectory = new File(vectorStorageDir).getAbsoluteFile();
        if (!storageDirectory.exists() && !storageDirectory.mkdirs()) {
            log.warn("Could not create vector storage directory: {}", storageDirectory.getAbsolutePath());
        }
        loadFromDisk();
    }

    public synchronized void addChunks(List<DocumentChunk> chunks) {
        for (DocumentChunk chunk : chunks) {
            chunkStore.put(chunk.getId(), chunk);
        }
        saveToDisk();
        log.info("Saved {} chunks into vector store. Total chunks: {}", chunks.size(), chunkStore.size());
    }

    public synchronized void removeChunksByDocumentId(String userId, String documentId) {
        if (userId == null || userId.isBlank() || documentId == null) {
            return;
        }
        chunkStore.entrySet().removeIf(entry -> {
            DocumentChunk c = entry.getValue();
            return documentId.equals(c.getDocumentId()) && userId.equals(c.getUserId());
        });
        saveToDisk();
        log.info("Removed chunks for document {}. Remaining chunks: {}", documentId, chunkStore.size());
    }

    public List<DocumentChunk> getChunksByDocumentId(String userId, String documentId) {
        if (userId == null || userId.isBlank() || documentId == null) {
            return Collections.emptyList();
        }
        return chunkStore.values().stream()
                .filter(chunk -> documentId.equals(chunk.getDocumentId()) && userId.equals(chunk.getUserId()))
                .sorted(Comparator.comparingInt(DocumentChunk::getChunkIndex))
                .collect(Collectors.toList());
    }

    public synchronized boolean migrateLegacyOwner(String defaultUserId) {
        if (defaultUserId == null || defaultUserId.isEmpty()) return false;
        boolean changed = false;
        for (DocumentChunk chunk : chunkStore.values()) {
            if (chunk.getUserId() == null || chunk.getUserId().trim().isEmpty()) {
                chunk.setUserId(defaultUserId);
                changed = true;
            }
        }
        if (changed) {
            saveToDisk();
            log.info("Migrated legacy chunks with null userId to user {}", defaultUserId);
        }
        return changed;
    }

    public List<DocumentChunk> getChunksNeedingReindex(int expectedDimension) {
        return chunkStore.values().stream()
                .filter(c -> c.getEmbedding() == null || c.getEmbedding().isEmpty()
                        || (expectedDimension > 0 && c.getEmbedding().size() != expectedDimension))
                .collect(Collectors.toList());
    }

    public synchronized void persistStore() {
        saveToDisk();
    }

    public int getTotalChunks() {
        return chunkStore.size();
    }

    public int getUserChunks(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        return (int) chunkStore.values().stream().filter(c -> userId.equals(c.getUserId())).count();
    }

    public List<SearchResult> searchSimilarChunks(String userId, List<Float> queryVector, String documentId, int topK, double minScore) {
        return searchSimilarChunks(userId, queryVector, null, documentId, topK, minScore);
    }

    /**
     * Tìm kiếm top-K các đoạn văn bản có độ tương đồng cosine cao nhất (kèm cộng điểm nhẹ khi khớp từ khóa chính xác)
     * BẢO MẬT: Chỉ tìm trong phạm vi tài liệu mà userId có quyền truy cập
     */
    public List<SearchResult> searchSimilarChunks(String userId, List<Float> queryVector, String queryText,
                                                  String documentId, int topK, double minScore) {
        if (userId == null || userId.isBlank() || queryVector == null || queryVector.isEmpty() || chunkStore.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> queryTokens = extractQueryKeywords(queryText);
        List<SearchResult> results = new ArrayList<>();

        for (DocumentChunk chunk : chunkStore.values()) {
            // NGUYÊN TẮC THIẾT KẾ: Chỉ tìm kiếm trong đúng phạm vi tài liệu thuộc sở hữu của userId
            if (!userId.equals(chunk.getUserId())) {
                continue;
            }

            // Lọc theo documentId nếu người dùng chọn hỏi trong 1 tài liệu cụ thể
            if (documentId != null && !documentId.trim().isEmpty() && !documentId.equals(chunk.getDocumentId())) {
                continue;
            }

            List<Float> docVector = chunk.getEmbedding();
            if (docVector == null || docVector.isEmpty()) {
                continue;
            }

            double similarity = cosineSimilarity(queryVector, docVector);
            double keywordBoost = computeKeywordBoost(queryTokens, chunk.getContent());
            double combinedScore = Math.min(1.0, similarity + keywordBoost);
            if (combinedScore >= minScore) {
                results.add(new SearchResult(chunk, combinedScore));
            }
        }

        // Sắp xếp giảm dần theo điểm tương đồng và lấy top-K
        results.sort((a, b) -> Double.compare(b.getSimilarityScore(), a.getSimilarityScore()));

        return results.stream().limit(topK).collect(Collectors.toList());
    }

    private List<String> extractQueryKeywords(String queryText) {
        if (queryText == null || queryText.isBlank()) {
            return Collections.emptyList();
        }
        String[] raw = queryText.toLowerCase().replaceAll("[^\\p{L}\\p{Nd}\\s]", " ").split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String t : raw) {
            if (t.length() >= 3) {
                tokens.add(t);
            }
        }
        return tokens;
    }

    private double computeKeywordBoost(List<String> queryTokens, String content) {
        if (queryTokens.isEmpty() || content == null || content.isBlank()) {
            return 0.0;
        }
        String lower = content.toLowerCase();
        int matched = 0;
        for (String token : queryTokens) {
            if (lower.contains(token)) {
                matched++;
            }
        }
        if (matched == 0) {
            return 0.0;
        }
        return Math.min(0.06, 0.06 * ((double) matched / queryTokens.size()));
    }

    private double cosineSimilarity(List<Float> vecA, List<Float> vecB) {
        if (vecA == null || vecB == null || vecA.size() != vecB.size()) {
            return 0.0;
        }

        double dotProduct = 0.0;
        double normA = 0.0;
        double normB = 0.0;

        for (int i = 0; i < vecA.size(); i++) {
            float a = vecA.get(i);
            float b = vecB.get(i);
            dotProduct += a * b;
            normA += a * a;
            normB += b * b;
        }

        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }

        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private synchronized void saveToDisk() {
        try {
            File file = new File(storageDirectory, "chunks.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, new ArrayList<>(chunkStore.values()));
        } catch (IOException e) {
            log.error("Failed to save chunks to disk: {}", e.getMessage(), e);
        }
    }

    private synchronized void loadFromDisk() {
        File file = new File(storageDirectory, "chunks.json");
        if (!file.exists()) {
            return;
        }

        try {
            List<DocumentChunk> chunks = objectMapper.readValue(file, new TypeReference<List<DocumentChunk>>() {});
            for (DocumentChunk chunk : chunks) {
                chunkStore.put(chunk.getId(), chunk);
            }
            log.info("Loaded {} chunks from {}", chunks.size(), file.getAbsolutePath());
        } catch (IOException e) {
            log.warn("Failed to load chunks from disk: {}", e.getMessage());
        }
    }
}
