package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import com.aidoc.model.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private final DocumentParserService parserService;
    private final TextSplitterService splitterService;
    private final GeminiService geminiService;
    private final VectorStoreService vectorStoreService;
    private final UserService userService;
    private final GeminiConfig geminiConfig;
    private final ObjectMapper objectMapper;

    @Value("${storage.upload-dir:data/uploads}")
    private String uploadDir;

    private final Map<String, DocumentMetadata> documentRegistry = new ConcurrentHashMap<>();

    private Path storagePath;

    @PostConstruct
    public void init() {
        try {
            storagePath = Paths.get(uploadDir).toAbsolutePath().normalize();
            if (!Files.exists(storagePath)) {
                Files.createDirectories(storagePath);
            }
            log.info("Initialized document storage directory at: {}", storagePath);
            loadMetadata();
        } catch (IOException e) {
            log.error("Could not initialize upload storage directory: {}", e.getMessage(), e);
        }
    }

    /**
     * Tự động đồng bộ dữ liệu mẫu cũ (userId=null -> sinhvien), khôi phục vector embeddings bị thiếu
     * và sinh tóm tắt AI cho các tài liệu cũ khi khởi động server.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void healLegacyDataAndEmbeddings() {
        User demoUser = userService.getUserByUsername("sinhvien");
        if (demoUser != null) {
            boolean metadataMigrated = false;
            for (DocumentMetadata doc : documentRegistry.values()) {
                if (doc.getUserId() == null || doc.getUserId().trim().isEmpty()) {
                    doc.setUserId(demoUser.getId());
                    metadataMigrated = true;
                }
            }
            if (metadataMigrated) {
                saveMetadata();
            }
            vectorStoreService.migrateLegacyOwner(demoUser.getId());
        }

        reindexMismatchedEmbeddings();

        if (geminiConfig.hasApiKey()) {
            boolean insightsUpdated = false;
            for (DocumentMetadata doc : documentRegistry.values()) {
                boolean needsSummary = doc.getSummary() == null || doc.getSummary().startsWith("Đã đánh chỉ mục ");
                boolean needsQuestions = doc.getSuggestedQuestions() == null || doc.getSuggestedQuestions().isEmpty();
                if (needsSummary || needsQuestions) {
                    List<DocumentChunk> chunks = vectorStoreService.getChunksByDocumentId(doc.getUserId(), doc.getId());
                    if (!chunks.isEmpty()) {
                        GeminiService.DocumentInsights insights = geminiService.generateDocumentInsights(doc.getFilename(), chunks);
                        doc.setSummary(insights.getSummary());
                        doc.setSuggestedQuestions(insights.getSuggestedQuestions());
                        insightsUpdated = true;
                    }
                }
            }
            if (insightsUpdated) {
                saveMetadata();
            }
        }
    }

    public DocumentMetadata processAndStoreDocument(String userId, MultipartFile file) throws IOException {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Chưa xác thực người dùng");
        }
        String rawFilename = file.getOriginalFilename();
        if (rawFilename == null || rawFilename.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên file không hợp lệ");
        }
        String originalFilename = Paths.get(rawFilename).getFileName().toString().trim();
        if (originalFilename.isEmpty() || originalFilename.contains("..")) {
            throw new IllegalArgumentException("Tên file không hợp lệ");
        }

        String docId = UUID.randomUUID().toString();
        String extension = getFileExtension(originalFilename);
        String savedFileName = docId + "_" + originalFilename;

        Path destinationPath = storagePath.resolve(savedFileName).normalize();
        if (!destinationPath.startsWith(storagePath)) {
            throw new IllegalArgumentException("Đường dẫn file không hợp lệ");
        }
        Files.copy(file.getInputStream(), destinationPath, StandardCopyOption.REPLACE_EXISTING);
        File destinationFile = destinationPath.toFile();

        log.info("Saved file {} ({}) for user {} to {}", originalFilename, file.getSize(), userId, destinationFile.getAbsolutePath());

        DocumentParserService.ParseResult parseResult;
        List<DocumentChunk> chunks;
        try {
            // 1. Trích xuất văn bản từ tài liệu (PDF, DOCX, PPTX, XLSX, CSV, TXT)
            parseResult = parserService.parseDocument(destinationFile, originalFilename);
            // 2. Chia nhỏ thành các đoạn chunks
            chunks = splitterService.splitPagesIntoChunks(docId, originalFilename, parseResult.getPages());
            if (chunks.isEmpty()) {
                throw new IllegalArgumentException("Không trích xuất được nội dung văn bản từ tài liệu '" + originalFilename + "'. Hãy kiểm tra lại file.");
            }
        } catch (Exception e) {
            Files.deleteIfExists(destinationPath);
            throw e;
        }
        log.info("Split document {} into {} chunks across {} pages", originalFilename, chunks.size(), parseResult.getTotalPages());

        // 3. Tính toán vector embedding song song (:batchEmbedContents) & gắn userId
        List<String> chunkTexts = chunks.stream().map(DocumentChunk::getContent).collect(Collectors.toList());
        List<List<Float>> embeddings = geminiService.getBatchEmbeddings(chunkTexts);
        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunk chunk = chunks.get(i);
            chunk.setUserId(userId);
            if (i < embeddings.size()) {
                chunk.setEmbedding(embeddings.get(i));
            }
        }

        // 4. Lưu chunks vào Vector Store
        vectorStoreService.addChunks(chunks);

        // 5. Lưu Document Metadata trước để phản hồi UI ngay lập tức
        DocumentMetadata metadata = DocumentMetadata.builder()
                .id(docId)
                .userId(userId)
                .filename(originalFilename)
                .fileType(extension.toUpperCase())
                .fileSize(file.getSize())
                .chunkCount(chunks.size())
                .pageCount(parseResult.getTotalPages())
                .uploadDate(LocalDateTime.now())
                .status("INDEXED")
                .summary("Đã đánh chỉ mục " + chunks.size() + " đoạn ngữ cảnh.")
                .suggestedQuestions(List.of(
                        "Nội dung chính của tài liệu \"" + originalFilename + "\" là gì?",
                        "Tóm tắt các ý quan trọng nhất trong tài liệu này."
                ))
                .build();

        documentRegistry.put(docId, metadata);
        saveMetadata();

        // 6. Sinh tóm tắt & câu hỏi gợi ý bằng Gemini bất đồng bộ ở nền (không chặn thao tác upload)
        if (geminiConfig.hasApiKey() && !chunks.isEmpty()) {
            CompletableFuture.runAsync(() -> {
                try {
                    GeminiService.DocumentInsights insights = geminiService.generateDocumentInsights(originalFilename, chunks);
                    DocumentMetadata current = documentRegistry.get(docId);
                    if (current != null) {
                        current.setSummary(insights.getSummary());
                        current.setSuggestedQuestions(insights.getSuggestedQuestions());
                        saveMetadata();
                    }
                } catch (Exception e) {
                    log.debug("Async document insights skipped for {}: {}", originalFilename, e.getMessage());
                }
            });
        }

        return metadata;
    }

    public List<DocumentMetadata> getAllDocuments(String userId) {
        if (userId == null || userId.isBlank()) {
            return Collections.emptyList();
        }
        return new ArrayList<>(documentRegistry.values()).stream()
                .filter(doc -> userId.equals(doc.getUserId()))
                .sorted(Comparator.comparing(DocumentMetadata::getUploadDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    public DocumentMetadata getDocumentById(String userId, String id) {
        if (userId == null || userId.isBlank() || id == null) {
            return null;
        }
        DocumentMetadata doc = documentRegistry.get(id);
        if (doc != null && userId.equals(doc.getUserId())) {
            return doc;
        }
        return null;
    }

    public List<DocumentChunk> getDocumentChunks(String userId, String id) {
        DocumentMetadata doc = getDocumentById(userId, id);
        if (doc == null) {
            return Collections.emptyList();
        }
        return vectorStoreService.getChunksByDocumentId(userId, id).stream()
                .map(c -> DocumentChunk.builder()
                        .id(c.getId())
                        .userId(c.getUserId())
                        .documentId(c.getDocumentId())
                        .documentName(c.getDocumentName())
                        .chunkIndex(c.getChunkIndex())
                        .pageNumber(c.getPageNumber())
                        .content(c.getContent())
                        .build())
                .collect(Collectors.toList());
    }

    public synchronized boolean deleteDocument(String userId, String id) {
        if (userId == null || userId.isBlank() || id == null) {
            return false;
        }
        DocumentMetadata doc = documentRegistry.get(id);
        if (doc == null || !userId.equals(doc.getUserId())) {
            return false;
        }

        documentRegistry.remove(id);
        vectorStoreService.removeChunksByDocumentId(userId, id);

        File[] files = storagePath.toFile().listFiles((dir, name) -> name.startsWith(id + "_"));
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }

        saveMetadata();
        log.info("Deleted document {} ({}) for user {}", id, doc.getFilename(), userId);
        return true;
    }

    public List<SearchResult> searchChunks(String userId, SearchRequest request) {
        int topK = request.getTopK() != null ? request.getTopK() : geminiConfig.getTopK();
        List<Float> queryVector = geminiService.getEmbedding(request.getQuery());
        return vectorStoreService.searchSimilarChunks(userId, queryVector, request.getQuery(), request.getDocumentId(), topK, 0.0);
    }

    /**
     * Quy trình RAG cốt lõi: Kiểm tra quyền truy cập -> Viết lại truy vấn nếu cần -> Tìm kiếm ngữ cảnh -> Tạo trích dẫn -> Gọi Gemini LLM
     */
    public ChatResponse askQuestion(String userId, ChatRequest request) {
        long startTime = System.currentTimeMillis();

        List<DocumentChunk> contextChunks = new ArrayList<>();
        List<CitationDto> citations = retrieveContextAndCitations(userId, request, contextChunks);

        GeminiService.AnswerResult result = geminiService.generateAnswerWithContextDetailed(
                request.getMessage(),
                contextChunks,
                request.getMode(),
                request.getConversationHistory()
        );
        long execTime = System.currentTimeMillis() - startTime;

        return ChatResponse.builder()
                .answer(result.getAnswer())
                .citations(citations)
                .executionTimeMs(execTime)
                .contextFound(!contextChunks.isEmpty())
                .modelUsed(result.getModelUsed())
                .build();
    }

    public List<CitationDto> prepareStreamingContext(String userId, ChatRequest request, List<DocumentChunk> outContextChunks) {
        return retrieveContextAndCitations(userId, request, outContextChunks);
    }

    public void streamAnswer(String question, List<DocumentChunk> contextChunks, String mode,
                             List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer) {
        geminiService.streamAnswerWithContext(question, contextChunks, mode, conversationHistory, chunkConsumer);
    }

    /**
     * Stream câu trả lời và trả về tên model đã thực sự sinh câu trả lời (có thể là model dự phòng).
     */
    public String streamAnswer(String question, List<DocumentChunk> contextChunks, String mode,
                               List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer,
                               java.util.function.BooleanSupplier isCancelled) {
        return streamAnswer(question, contextChunks, mode, conversationHistory, chunkConsumer, isCancelled, null);
    }

    public String streamAnswer(String question, List<DocumentChunk> contextChunks, String mode,
                               List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer,
                               java.util.function.BooleanSupplier isCancelled, Consumer<String> statusConsumer) {
        return geminiService.streamAnswerWithContext(question, contextChunks, mode, conversationHistory,
                chunkConsumer, isCancelled, statusConsumer);
    }

    /** Số đoạn ngữ cảnh tối đa đưa vào prompt cho yêu cầu cần bao quát (tóm tắt, so sánh, ôn tập...). */
    private static final int BROAD_CONTEXT_LIMIT = 14;

    private static final List<String> BROAD_KEYWORDS = List.of(
            "tóm tắt", "tóm lược", "tổng hợp", "tổng quan", "toàn bộ", "nội dung chính", "ý chính",
            "trắc nghiệm", "bộ câu hỏi", "ôn tập", "dàn ý", "mục lục", "các chương", "so sánh", "đối chiếu",
            "summarize", "summary", "overview"
    );

    private List<CitationDto> retrieveContextAndCitations(String userId, ChatRequest request, List<DocumentChunk> outContextChunks) {
        if (userId == null || userId.isBlank()) {
            return Collections.emptyList();
        }
        String mode = request.getMode() != null ? request.getMode().toLowerCase() : "qa";
        String docId = request.getDocumentId() != null && !request.getDocumentId().isBlank() ? request.getDocumentId().trim() : null;
        int baseTopK = request.getTopK() != null && request.getTopK() > 0 ? Math.min(request.getTopK(), 20) : geminiConfig.getTopK();
        double minScore = request.getMinSimilarity() != null ? request.getMinSimilarity() : 0.0;

        // Không cho phép hỏi trên tài liệu không thuộc quyền sở hữu
        if (docId != null && getDocumentById(userId, docId) == null) {
            return Collections.emptyList();
        }

        String lowerMsg = request.getMessage() != null ? request.getMessage().toLowerCase() : "";

        // Câu chào hỏi / cảm ơn / hỏi về trợ lý: không cần tìm tài liệu (tránh hiển thị trích dẫn không liên quan)
        if (isSmallTalk(lowerMsg)) {
            return Collections.emptyList();
        }

        boolean broadCoverageRequest = "summarize".equals(mode) || "compare".equals(mode)
                || BROAD_KEYWORDS.stream().anyMatch(lowerMsg::contains);

        // 1. Viết lại câu hỏi nối tiếp (vd: "còn điều kiện thứ 2 thì sao?") thành truy vấn độc lập
        String retrievalQuery = request.getMessage();
        if (request.getConversationHistory() != null && !request.getConversationHistory().isEmpty()) {
            retrievalQuery = geminiService.rewriteQueryWithHistory(request.getMessage(), request.getConversationHistory());
        }

        // 2. Tìm kiếm ngữ nghĩa lai (vector + từ khóa) trong phạm vi tài liệu của người dùng
        int effectiveTopK = broadCoverageRequest ? Math.max(baseTopK, 8) : baseTopK;
        List<Float> queryVector = geminiService.getEmbedding(retrievalQuery);
        List<SearchResult> searchResults = vectorStoreService.searchSimilarChunks(
                userId, queryVector, retrievalQuery, docId, effectiveTopK, minScore);

        LinkedHashMap<String, SearchResult> selected = new LinkedHashMap<>();
        for (SearchResult sr : searchResults) {
            selected.putIfAbsent(sr.getChunk().getId(), sr);
        }

        // 3. Với yêu cầu bao quát: bổ sung các đoạn rải đều toàn tài liệu để AI không bỏ sót phần nào,
        //    nhưng vẫn giữ các đoạn liên quan nhất tới câu hỏi (không chỉ lấy mẫu mù).
        if (broadCoverageRequest) {
            List<DocumentChunk> coveragePool = new ArrayList<>();
            if (docId != null) {
                coveragePool.addAll(sampleEvenly(vectorStoreService.getChunksByDocumentId(userId, docId), BROAD_CONTEXT_LIMIT));
            } else {
                // Toàn bộ kho: lấy các đoạn mở đầu (thường chứa tiêu đề/giới thiệu) của từng tài liệu
                for (DocumentMetadata doc : getAllDocuments(userId)) {
                    List<DocumentChunk> docChunks = vectorStoreService.getChunksByDocumentId(userId, doc.getId());
                    coveragePool.addAll(sampleEvenly(docChunks, 2));
                }
            }
            for (DocumentChunk c : coveragePool) {
                if (selected.size() >= BROAD_CONTEXT_LIMIT) break;
                if (!selected.containsKey(c.getId())) {
                    double score = vectorStoreService.scoreChunk(queryVector, retrievalQuery, c);
                    selected.put(c.getId(), new SearchResult(c, score));
                }
            }
        }

        List<SearchResult> finalResults = new ArrayList<>(selected.values());
        if (broadCoverageRequest && docId != null) {
            // Tóm tắt 1 tài liệu: trình bày ngữ cảnh theo đúng thứ tự xuất hiện trong tài liệu
            finalResults.sort(Comparator.comparingInt(r -> r.getChunk().getChunkIndex()));
        }

        List<CitationDto> citations = new ArrayList<>(finalResults.size());
        for (int i = 0; i < finalResults.size(); i++) {
            SearchResult res = finalResults.get(i);
            outContextChunks.add(res.getChunk());
            citations.add(toCitationDto(i + 1, res.getChunk(), res.getSimilarityScore()));
        }
        return citations;
    }

    private static final java.util.regex.Pattern SMALL_TALK = java.util.regex.Pattern.compile(
            "^(xin chào|chào|chao|hello|hi|hey|alo|cảm ơn|cám ơn|cảm ơn bạn|thanks|thank you|ok|oke|okay|tạm biệt|bye)"
                    + "([\\s,!.?]+(bạn|nhé|nha|ạ|nhiều|bot|trợ lý|ad|admin))*[\\s!.?]*$"
                    + "|^(xin chào|chào|hello|hi)?[\\s,!]*(bạn là ai|bạn tên gì|bạn có thể (giúp|làm) (được )?gì( cho tôi| cho mình)?|bạn làm được gì|giúp gì được)[\\s!.?]*$");

    static boolean isSmallTalk(String lowerMsg) {
        if (lowerMsg == null) return false;
        String m = lowerMsg.trim().replaceAll("\\s+", " ");
        return !m.isEmpty() && m.length() <= 60 && SMALL_TALK.matcher(m).matches();
    }

    private List<DocumentChunk> sampleEvenly(List<DocumentChunk> chunks, int maxItems) {
        if (chunks.size() <= maxItems) {
            return chunks;
        }
        if (maxItems <= 1) {
            return chunks.subList(0, Math.max(0, maxItems));
        }
        List<DocumentChunk> sampled = new ArrayList<>(maxItems);
        double step = (double) (chunks.size() - 1) / (maxItems - 1);
        for (int i = 0; i < maxItems; i++) {
            int idx = (int) Math.round(i * step);
            sampled.add(chunks.get(idx));
        }
        return sampled;
    }

    private CitationDto toCitationDto(int number, DocumentChunk c, double score) {
        String snippet = c.getContent();
        if (snippet != null && snippet.length() > 200) {
            snippet = snippet.substring(0, 200) + "...";
        }
        return CitationDto.builder()
                .citationNumber(number)
                .documentId(c.getDocumentId())
                .documentName(c.getDocumentName())
                .pageNumber(c.getPageNumber())
                .chunkIndex(c.getChunkIndex())
                .snippet(snippet)
                .score(Math.round(score * 1000.0) / 1000.0)
                .build();
    }

    public SystemStatusDto getSystemStatus(String userId) {
        long totalStorage = 0;
        File dir = storagePath.toFile();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                totalStorage += f.length();
            }
        }

        int userDocs = (userId == null || userId.isBlank()) ? 0 : (int) documentRegistry.values().stream()
                .filter(d -> userId.equals(d.getUserId()))
                .count();

        int userChunks = vectorStoreService.getUserChunks(userId);

        return SystemStatusDto.builder()
                .geminiConfigured(geminiConfig.hasApiKey())
                .model(geminiConfig.getModel())
                .embeddingModel(geminiConfig.getEmbeddingModel())
                .thinkingLevel(geminiConfig.getThinkingLevel())
                .totalDocuments(userDocs)
                .totalChunks(userChunks)
                .totalStorageBytes(totalStorage)
                .status("ONLINE")
                .build();
    }

    /**
     * Tính lại embedding cho các chunk bị thiếu vector hoặc lệch số chiều
     * (vd: lúc upload Gemini lỗi tạm thời nên phải dùng vector dự phòng offline).
     * @return số chunk đã được lập chỉ mục lại
     */
    public synchronized int reindexMismatchedEmbeddings() {
        return reindexMismatchedEmbeddings(Integer.MAX_VALUE);
    }

    /**
     * Index lại tối đa maxChunks đoạn đang thiếu vector hoặc sai số chiều (vd: vector TF-IDF dự phòng
     * được tạo khi Gemini Embedding API lỗi tạm thời).
     */
    public synchronized int reindexMismatchedEmbeddings(int maxChunks) {
        int expectedDim = geminiConfig.hasApiKey() ? 3072 : 128;
        List<DocumentChunk> chunksToEmbed = vectorStoreService.getChunksNeedingReindex(expectedDim);
        if (chunksToEmbed.isEmpty()) {
            return 0;
        }
        if (chunksToEmbed.size() > maxChunks) {
            chunksToEmbed = new ArrayList<>(chunksToEmbed.subList(0, maxChunks));
        }
        log.info("Reindexing {} chunks missing embeddings or dimension mismatch...", chunksToEmbed.size());
        List<String> texts = chunksToEmbed.stream().map(DocumentChunk::getContent).collect(Collectors.toList());
        List<List<Float>> embeddings = geminiService.getBatchEmbeddings(texts);
        int fixed = 0;
        for (int i = 0; i < chunksToEmbed.size() && i < embeddings.size(); i++) {
            chunksToEmbed.get(i).setEmbedding(embeddings.get(i));
            if (embeddings.get(i) != null && embeddings.get(i).size() == expectedDim) fixed++;
        }
        vectorStoreService.persistStore();
        log.info("Completed reindexing: {}/{} chunks now have {}-dim embeddings.", fixed, chunksToEmbed.size(), expectedDim);
        return fixed;
    }

    // ======================= QUẢN TRỊ (ADMIN) =======================

    /** Danh sách toàn bộ tài liệu trong hệ thống (chỉ dành cho quản trị viên). */
    public List<DocumentMetadata> getAllDocumentsForAdmin() {
        return new ArrayList<>(documentRegistry.values()).stream()
                .sorted(Comparator.comparing(DocumentMetadata::getUploadDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    /** Quản trị viên xóa tài liệu vi phạm / không còn sử dụng của bất kỳ người dùng nào. */
    public synchronized DocumentMetadata deleteDocumentAsAdmin(String id) {
        if (id == null) return null;
        DocumentMetadata doc = documentRegistry.remove(id);
        if (doc == null) return null;
        vectorStoreService.removeAllChunksOfDocument(id);
        deleteStoredFiles(id);
        saveMetadata();
        log.info("Admin deleted document {} ({}) of user {}", id, doc.getFilename(), doc.getUserId());
        return doc;
    }

    /** Xóa toàn bộ tài liệu, file và vector của 1 người dùng (khi quản trị viên xóa tài khoản). */
    public synchronized int deleteAllDocumentsOfUser(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        List<String> ids = documentRegistry.values().stream()
                .filter(d -> userId.equals(d.getUserId()))
                .map(DocumentMetadata::getId)
                .collect(Collectors.toList());
        for (String id : ids) {
            documentRegistry.remove(id);
            deleteStoredFiles(id);
        }
        vectorStoreService.removeChunksByUser(userId);
        if (!ids.isEmpty()) {
            saveMetadata();
        }
        return ids.size();
    }

    public long getTotalStorageBytes() {
        long total = 0;
        File[] files = storagePath.toFile().listFiles();
        if (files != null) {
            for (File f : files) {
                if (!"documents.json".equals(f.getName())) {
                    total += f.length();
                }
            }
        }
        return total;
    }

    private void deleteStoredFiles(String docId) {
        File[] files = storagePath.toFile().listFiles((dir, name) -> name.startsWith(docId + "_"));
        if (files != null) {
            for (File f : files) {
                if (!f.delete()) {
                    log.warn("Could not delete stored file {}", f.getAbsolutePath());
                }
            }
        }
    }

    private String getFileExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(dot + 1) : "";
    }

    private synchronized void saveMetadata() {
        try {
            File file = storagePath.resolve("documents.json").toFile();
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, new ArrayList<>(documentRegistry.values()));
        } catch (IOException e) {
            log.error("Failed to save documents metadata: {}", e.getMessage(), e);
        }
    }

    private synchronized void loadMetadata() {
        File file = storagePath.resolve("documents.json").toFile();
        if (!file.exists()) return;

        try {
            List<DocumentMetadata> list = objectMapper.readValue(file, new TypeReference<List<DocumentMetadata>>() {});
            for (DocumentMetadata doc : list) {
                documentRegistry.put(doc.getId(), doc);
            }
            log.info("Loaded {} documents from metadata registry", list.size());
        } catch (IOException e) {
            log.warn("Failed to load documents metadata: {}", e.getMessage());
        }
    }
}
