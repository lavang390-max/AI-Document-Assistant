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

    /** Dùng cho quản trị viên: xóa toàn bộ chunks của 1 tài liệu bất kể chủ sở hữu. */
    public synchronized void removeAllChunksOfDocument(String documentId) {
        if (documentId == null) return;
        chunkStore.entrySet().removeIf(entry -> documentId.equals(entry.getValue().getDocumentId()));
        saveToDisk();
    }

    public synchronized int removeChunksByUser(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int before = chunkStore.size();
        chunkStore.entrySet().removeIf(entry -> userId.equals(entry.getValue().getUserId()));
        int removed = before - chunkStore.size();
        if (removed > 0) saveToDisk();
        return removed;
    }

    public Map<String, Long> countChunksByUser() {
        return chunkStore.values().stream()
                .filter(c -> c.getUserId() != null)
                .collect(Collectors.groupingBy(DocumentChunk::getUserId, Collectors.counting()));
    }

    /** Đếm số chunk theo số chiều embedding (dùng để quản trị viên phát hiện vector lệch chiều cần reindex). */
    public Map<Integer, Long> countChunksByEmbeddingDimension() {
        return chunkStore.values().stream()
                .collect(Collectors.groupingBy(c -> c.getEmbedding() == null ? 0 : c.getEmbedding().size(),
                        TreeMap::new, Collectors.counting()));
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
     * Tìm kiếm top-K các đoạn văn bản theo điểm lai (Hybrid): Cosine similarity giữa vector embedding
     * + điểm khớp từ khóa (unigram + bigram âm tiết tiếng Việt).
     * Nếu vector truy vấn và vector đoạn văn lệch số chiều (ví dụ embedding Gemini lỗi tạm thời và phải dùng
     * vector dự phòng offline), hệ thống tự chuyển sang điểm từ khóa thay vì trả về kết quả ngẫu nhiên.
     * BẢO MẬT: Chỉ tìm trong phạm vi tài liệu mà userId có quyền truy cập
     */
    public List<SearchResult> searchSimilarChunks(String userId, List<Float> queryVector, String queryText,
                                                  String documentId, int topK, double minScore) {
        if (userId == null || userId.isBlank() || chunkStore.isEmpty()) {
            return Collections.emptyList();
        }
        boolean hasVector = queryVector != null && !queryVector.isEmpty();
        if (!hasVector && (queryText == null || queryText.isBlank())) {
            return Collections.emptyList();
        }

        QueryTerms terms = extractQueryTerms(queryText);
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

            double combinedScore = scoreChunk(queryVector, terms, chunk);
            if (combinedScore >= minScore) {
                results.add(new SearchResult(chunk, combinedScore));
            }
        }

        // Sắp xếp giảm dần theo điểm tương đồng và lấy top-K
        results.sort((a, b) -> Double.compare(b.getSimilarityScore(), a.getSimilarityScore()));

        return results.stream().limit(Math.max(1, topK)).collect(Collectors.toList());
    }

    /** Tính điểm liên quan của 1 đoạn cho truy vấn (dùng chung cho tìm kiếm và trích dẫn). */
    public double scoreChunk(List<Float> queryVector, String queryText, DocumentChunk chunk) {
        return scoreChunk(queryVector, extractQueryTerms(queryText), chunk);
    }

    private double scoreChunk(List<Float> queryVector, QueryTerms terms, DocumentChunk chunk) {
        double lexical = computeLexicalScore(terms, chunk.getContent());
        List<Float> docVector = chunk.getEmbedding();
        boolean comparable = queryVector != null && !queryVector.isEmpty()
                && docVector != null && docVector.size() == queryVector.size();
        if (comparable) {
            double similarity = cosineSimilarity(queryVector, docVector);
            return Math.min(1.0, similarity + Math.min(0.08, 0.08 * lexical));
        }
        // Dự phòng: vector lệch chiều hoặc thiếu -> xếp hạng theo mức khớp từ khóa
        return lexical * 0.9;
    }

    private static final Set<String> STOPWORDS = Set.of(
            "là", "gì", "của", "và", "các", "có", "những", "cho", "trong", "được", "với", "này", "nào",
            "không", "một", "thì", "mà", "về", "khi", "như", "để", "từ", "theo", "đến", "hay", "hoặc",
            "the", "and", "for", "what", "how", "is", "are", "of", "to", "in", "a", "an",
            "hãy", "giúp", "tôi", "bạn", "biết", "nêu", "liệt", "kê", "tài", "liệu", "ạ", "nhé", "vậy"
    );

    private record QueryTerms(List<String> unigrams, List<String> bigrams) {
        boolean isEmpty() {
            return unigrams.isEmpty() && bigrams.isEmpty();
        }
    }

    private QueryTerms extractQueryTerms(String queryText) {
        if (queryText == null || queryText.isBlank()) {
            return new QueryTerms(Collections.emptyList(), Collections.emptyList());
        }
        String[] raw = queryText.toLowerCase().replaceAll("[^\\p{L}\\p{Nd}\\s]", " ").trim().split("\\s+");
        LinkedHashSet<String> unigrams = new LinkedHashSet<>();
        LinkedHashSet<String> bigrams = new LinkedHashSet<>();
        String prev = null;
        for (String t : raw) {
            if (t.isEmpty()) continue;
            boolean stop = STOPWORDS.contains(t);
            if (!stop && (t.length() >= 2 || Character.isDigit(t.charAt(0)))) {
                unigrams.add(t);
            }
            // Bigram âm tiết giúp khớp từ ghép tiếng Việt (vd: "tín chỉ", "tốt nghiệp")
            if (prev != null && !(stop && STOPWORDS.contains(prev))) {
                bigrams.add(prev + " " + t);
            }
            prev = t;
        }
        return new QueryTerms(new ArrayList<>(unigrams), new ArrayList<>(bigrams));
    }

    private double computeLexicalScore(QueryTerms terms, String content) {
        if (terms.isEmpty() || content == null || content.isBlank()) {
            return 0.0;
        }
        String lower = " " + content.toLowerCase().replaceAll("[^\\p{L}\\p{Nd}\\s]", " ").replaceAll("\\s+", " ") + " ";
        double uniScore = 0.0;
        if (!terms.unigrams().isEmpty()) {
            int matched = 0;
            for (String token : terms.unigrams()) {
                if (lower.contains(" " + token + " ")) matched++;
            }
            uniScore = (double) matched / terms.unigrams().size();
        }
        if (terms.bigrams().isEmpty()) {
            return uniScore;
        }
        int matchedBi = 0;
        for (String bigram : terms.bigrams()) {
            if (lower.contains(" " + bigram + " ")) matchedBi++;
        }
        double biScore = (double) matchedBi / terms.bigrams().size();
        return 0.5 * uniScore + 0.5 * biScore;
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
