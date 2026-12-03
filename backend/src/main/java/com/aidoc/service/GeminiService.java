package com.aidoc.service;

import com.aidoc.config.GeminiConfig;
import com.aidoc.model.ChatMessage;
import com.aidoc.model.DocumentChunk;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Slf4j
@Service
@RequiredArgsConstructor
public class GeminiService {

    private final GeminiConfig geminiConfig;
    private final ObjectMapper objectMapper;
    /** Dùng cho embedding (phản hồi nhanh). */
    private final RestTemplate restTemplate = createRestTemplate(30_000);
    /** Dùng cho sinh văn bản: model có bật suy luận (thinking) có thể mất vài chục giây mới trả lời. */
    private final RestTemplate generationRestTemplate = createRestTemplate(120_000);

    private static RestTemplate createRestTemplate(int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(8000);
        factory.setReadTimeout(readTimeoutMs);
        return new RestTemplate(factory);
    }

    /** Mức suy luận thấp cho các tác vụ phụ (viết lại truy vấn, tóm tắt, OCR) để nhanh và không "ăn" hết token đầu ra. */
    private static final String HELPER_THINKING_LEVEL = "LOW";
    /** Thời gian chờ tối đa giữa 2 lần nhận dữ liệu khi stream (model HIGH thinking có thể suy nghĩ lâu trước token đầu tiên). */
    private static final int STREAM_READ_TIMEOUT_MS = 90_000;

    private static final String GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta";
    private static final String FALLBACK_MODEL = "gemini-3.5-flash-lite";
    private static final List<String> FALLBACK_CHAIN = List.of(
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.5-flash"
    );
    private static final int EMBEDDING_BATCH_SIZE = 25;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AnswerResult {
        private String answer;
        private String modelUsed;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DocumentInsights {
        private String summary;
        private List<String> suggestedQuestions;
    }

    /**
     * Lấy vector embedding cho 1 đoạn văn bản (Dùng Gemini embedding nếu có key, fallback TF-IDF nếu chưa có)
     */
    public List<Float> getEmbedding(String text) {
        if (!geminiConfig.hasApiKey()) {
            return generateTfIdfEmbedding(text);
        }

        try {
            String url = String.format("%s/models/%s:embedContent?key=%s",
                    GEMINI_API_BASE, geminiConfig.getEmbeddingModel(), geminiConfig.getApiKey());

            Map<String, Object> requestBody = Map.of(
                    "model", "models/" + geminiConfig.getEmbeddingModel(),
                    "content", Map.of("parts", List.of(Map.of("text", text)))
            );

            ResponseEntity<String> response = postJson(url, requestBody);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode valuesNode = objectMapper.readTree(response.getBody()).path("embedding").path("values");
                if (valuesNode.isArray()) {
                    return parseFloatList(valuesNode);
                }
            }
        } catch (Exception e) {
            log.warn("Gemini Embedding API call failed: {}. Falling back to TF-IDF embedding.", e.getMessage());
        }

        return generateTfIdfEmbedding(text);
    }

    /**
     * Batch embedding song song tối ưu bằng endpoint :batchEmbedContents (25 đoạn/request, tối đa 4 luồng)
     */
    public List<List<Float>> getBatchEmbeddings(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return Collections.emptyList();
        }
        if (!geminiConfig.hasApiKey()) {
            List<List<Float>> offline = new ArrayList<>(texts.size());
            for (String t : texts) {
                offline.add(generateTfIdfEmbedding(t));
            }
            return offline;
        }

        List<List<String>> slices = new ArrayList<>();
        for (int start = 0; start < texts.size(); start += EMBEDDING_BATCH_SIZE) {
            int end = Math.min(start + EMBEDDING_BATCH_SIZE, texts.size());
            slices.add(texts.subList(start, end));
        }

        if (slices.size() == 1) {
            return callBatchEmbedApiWithRetry(slices.get(0));
        }

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, slices.size()));
        try {
            List<Future<List<List<Float>>>> futures = new ArrayList<>(slices.size());
            for (List<String> slice : slices) {
                futures.add(pool.submit(() -> callBatchEmbedApiWithRetry(slice)));
            }
            List<List<Float>> results = new ArrayList<>(texts.size());
            for (int i = 0; i < futures.size(); i++) {
                try {
                    results.addAll(futures.get(i).get(45, TimeUnit.SECONDS));
                } catch (Exception e) {
                    log.warn("Parallel batch embed slice {} failed: {}", i, e.getMessage());
                    for (String t : slices.get(i)) {
                        results.add(generateTfIdfEmbedding(t));
                    }
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<List<Float>> callBatchEmbedApiWithRetry(List<String> texts) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                String url = String.format("%s/models/%s:batchEmbedContents?key=%s",
                        GEMINI_API_BASE, geminiConfig.getEmbeddingModel(), geminiConfig.getApiKey());

                List<Map<String, Object>> requests = new ArrayList<>(texts.size());
                String modelName = "models/" + geminiConfig.getEmbeddingModel();
                for (String text : texts) {
                    requests.add(Map.of(
                            "model", modelName,
                            "content", Map.of("parts", List.of(Map.of("text", text)))
                    ));
                }

                ResponseEntity<String> response = postJson(url, Map.of("requests", requests));
                if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                    JsonNode embeddingsNode = objectMapper.readTree(response.getBody()).path("embeddings");
                    if (embeddingsNode.isArray() && embeddingsNode.size() == texts.size()) {
                        List<List<Float>> vectors = new ArrayList<>(texts.size());
                        for (JsonNode item : embeddingsNode) {
                            vectors.add(parseFloatList(item.path("values")));
                        }
                        return vectors;
                    }
                }
            } catch (Exception e) {
                log.warn("Gemini BatchEmbed attempt {} failed ({} texts): {}", attempt, texts.size(), e.getMessage());
                if (attempt == 1) {
                    try {
                        Thread.sleep(600);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        List<List<Float>> fallback = new ArrayList<>(texts.size());
        for (String t : texts) {
            fallback.add(generateTfIdfEmbedding(t));
        }
        return fallback;
    }

    /**
     * Viết lại câu hỏi nối tiếp dựa trên lịch sử hội thoại để truy xuất ngữ cảnh chính xác hơn
     */
    public String rewriteQueryWithHistory(String question, List<ChatMessage> history) {
        if (!geminiConfig.hasApiKey() || history == null || history.isEmpty()) {
            return question;
        }

        try {
            StringBuilder conv = new StringBuilder();
            int start = Math.max(0, history.size() - 4);
            for (int i = start; i < history.size(); i++) {
                ChatMessage msg = history.get(i);
                if (msg.getContent() == null || msg.getContent().isBlank()) continue;
                String snippet = msg.getContent().length() > 300
                        ? msg.getContent().substring(0, 300) + "..."
                        : msg.getContent();
                conv.append("user".equalsIgnoreCase(msg.getRole()) ? "Người dùng: " : "Trợ lý: ")
                        .append(snippet).append("\n");
            }

            String prompt = "Dựa vào lịch sử hội thoại ngắn dưới đây, hãy viết lại câu hỏi mới nhất thành một câu truy vấn tìm kiếm tài liệu độc lập, rõ nghĩa (giữ nguyên ngôn ngữ của câu hỏi, giữ nguyên tên riêng/thuật ngữ/số liệu). "
                    + "Nếu câu hỏi mới đã đầy đủ ý nghĩa thì giữ nguyên. Chỉ trả về đúng một dòng là câu truy vấn, không giải thích, không đặt trong dấu ngoặc kép.\n\n"
                    + "Lịch sử:\n" + conv
                    + "\nCâu hỏi mới: " + question;

            String rewritten = callGenerateContentText(FALLBACK_MODEL, null, List.of(
                    Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))
            ), 0.0, 1024, HELPER_THINKING_LEVEL);

            if (rewritten != null) {
                String cleaned = rewritten.trim()
                        .replaceFirst("(?i)^(câu truy vấn|truy vấn|query)\\s*:\\s*", "")
                        .replaceAll("^[\"'“”]+|[\"'“”]+$", "")
                        .trim();
                int newline = cleaned.indexOf('\n');
                if (newline > 0) cleaned = cleaned.substring(0, newline).trim();
                if (!cleaned.isBlank() && cleaned.length() < 400) {
                    log.debug("Rewrote follow-up query '{}' -> '{}'", question, cleaned);
                    // Ghép cả câu gốc để không mất từ khóa người dùng gõ
                    return cleaned.equalsIgnoreCase(question.trim()) ? cleaned : cleaned + " " + question;
                }
            }
        } catch (Exception e) {
            log.debug("Query rewrite skipped: {}", e.getMessage());
        }
        return question;
    }

    /**
     * Tự động sinh tóm tắt & câu hỏi gợi ý khi upload tài liệu
     */
    public DocumentInsights generateDocumentInsights(String filename, List<DocumentChunk> chunks) {
        int totalChunks = chunks != null ? chunks.size() : 0;
        String defaultSummary = "Đã đánh chỉ mục " + totalChunks + " đoạn ngữ cảnh.";
        List<String> defaultQuestions = List.of(
                "Nội dung chính của tài liệu \"" + filename + "\" là gì?",
                "Liệt kê các điểm quan trọng nhất trong tài liệu này."
        );

        if (!geminiConfig.hasApiKey() || chunks == null || chunks.isEmpty()) {
            return new DocumentInsights(defaultSummary, defaultQuestions);
        }

        try {
            // Lấy mẫu rải đều toàn tài liệu (không chỉ phần đầu) để tóm tắt bao quát hơn
            StringBuilder sample = new StringBuilder();
            int budgetChars = 9000;
            int maxChunks = Math.max(1, budgetChars / 750);
            double step = chunks.size() <= maxChunks ? 1.0 : (double) chunks.size() / maxChunks;
            for (double idx = 0; idx < chunks.size() && sample.length() < budgetChars; idx += step) {
                DocumentChunk chunk = chunks.get((int) idx);
                sample.append("[Trang ").append(chunk.getPageNumber()).append("] ")
                        .append(chunk.getContent()).append("\n\n");
            }

            String prompt = "Bạn là trợ lý phân tích tài liệu. Dựa vào các trích đoạn rải đều trong tài liệu '" + filename + "' dưới đây, hãy trả về JSON hợp lệ theo đúng schema:\n"
                    + "{\"summary\": \"Tóm tắt ngắn gọn 2-3 câu bằng tiếng Việt về nội dung cốt lõi\", \"suggestedQuestions\": [\"Câu hỏi gợi ý 1\", \"Câu hỏi gợi ý 2\", \"Câu hỏi gợi ý 3\"]}\n\n"
                    + "Nội dung trích đoạn:\n" + sample;

            Map<String, Object> generationConfig = buildGenerationConfig(FALLBACK_MODEL, 0.2, 2048, HELPER_THINKING_LEVEL);
            generationConfig.put("responseMimeType", "application/json");
            String text = callGenerateContentRaw(FALLBACK_MODEL, null, List.of(
                    Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))
            ), generationConfig);

            if (text != null && !text.isBlank()) {
                String json = stripCodeFence(text);
                    JsonNode parsed = objectMapper.readTree(json);
                    String summary = parsed.path("summary").asText("").trim();
                    List<String> questions = new ArrayList<>();
                    JsonNode qNode = parsed.path("suggestedQuestions");
                    if (qNode.isArray()) {
                        for (JsonNode q : qNode) {
                            if (!q.asText("").isBlank()) {
                                questions.add(q.asText().trim());
                            }
                        }
                    }
                    return new DocumentInsights(
                            summary.isEmpty() ? defaultSummary : summary,
                            questions.isEmpty() ? defaultQuestions : questions
                    );
            }
        } catch (Exception e) {
            log.warn("Could not generate document insights via Gemini: {}", e.getMessage());
        }

        return new DocumentInsights(defaultSummary, defaultQuestions);
    }

    /**
     * Dùng Gemini Multimodal OCR trang PDF scan / ảnh có bảng biểu
     */
    public String extractTextFromImage(byte[] imageBytes, String mimeType, int pageNumber) {
        if (!geminiConfig.hasApiKey() || imageBytes == null || imageBytes.length == 0) {
            return "";
        }

        try {
            String base64 = Base64.getEncoder().encodeToString(imageBytes);
            String prompt = "Hãy trích xuất toàn bộ văn bản, tiêu đề và bảng biểu (định dạng Markdown nếu có bảng) từ trang tài liệu số "
                    + pageNumber + " này. Giữ nguyên ngôn ngữ gốc, chỉ trả về nội dung trích xuất.";

            Map<String, Object> inlineData = Map.of(
                    "mime_type", mimeType,
                    "data", base64
            );
            List<Map<String, Object>> parts = List.of(
                    Map.of("text", prompt),
                    Map.of("inline_data", inlineData)
            );

            String extracted = callGenerateContentText(FALLBACK_MODEL, null, List.of(
                    Map.of("role", "user", "parts", parts)
            ), 0.1, 8192, HELPER_THINKING_LEVEL);

            return extracted != null ? extracted.trim() : "";
        } catch (Exception e) {
            log.warn("Gemini Multimodal OCR failed for page {}: {}", pageNumber, e.getMessage());
            return "";
        }
    }

    /**
     * Kiểm tra kết nối trực tiếp tới Google Gemini API với key và model hiện tại
     */
    public Map<String, Object> testConnection() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("model", geminiConfig.getModel());
        result.put("embeddingModel", geminiConfig.getEmbeddingModel());
        result.put("thinkingLevel", geminiConfig.getThinkingLevel());

        if (!geminiConfig.hasApiKey()) {
            result.put("ok", false);
            result.put("message", "Chưa cấu hình Google Gemini API Key.");
            return result;
        }

        long start = System.currentTimeMillis();
        try {
            String reply = callGenerateContentText(geminiConfig.getModel(), null, List.of(
                    Map.of("role", "user", "parts", List.of(Map.of("text", "Trả lời ngắn gọn 1 từ: OK")))
            ), 0.0, 1024, HELPER_THINKING_LEVEL);
            long latency = System.currentTimeMillis() - start;
            result.put("ok", reply != null && !reply.isBlank());
            result.put("latencyMs", latency);
            result.put("reply", reply != null ? reply.trim() : "");
            result.put("message", "Kết nối Google Gemini thành công (" + latency + " ms)");
        } catch (Exception e) {
            boolean isAuthError = e instanceof HttpStatusCodeException httpEx
                    && (httpEx.getStatusCode().value() == 401 || httpEx.getStatusCode().value() == 403);
            if (!isAuthError && !FALLBACK_MODEL.equalsIgnoreCase(geminiConfig.getModel())) {
                try {
                    String fallbackReply = callGenerateContentText(FALLBACK_MODEL, null, List.of(
                            Map.of("role", "user", "parts", List.of(Map.of("text", "Trả lời ngắn gọn 1 từ: OK")))
                    ), 0.0, 1024, HELPER_THINKING_LEVEL);
                    long latency = System.currentTimeMillis() - start;
                    result.put("ok", fallbackReply != null && !fallbackReply.isBlank());
                    result.put("latencyMs", latency);
                    result.put("reply", fallbackReply != null ? fallbackReply.trim() : "");
                    result.put("message", "Kết nối Google Gemini thành công (" + latency + " ms)");
                    return result;
                } catch (Exception ignored) {}
            }
            long latency = System.currentTimeMillis() - start;
            result.put("ok", false);
            result.put("latencyMs", latency);
            if (e instanceof HttpStatusCodeException httpEx) {
                result.put("statusCode", httpEx.getStatusCode().value());
                result.put("message", "Gemini API trả về lỗi HTTP " + httpEx.getStatusCode().value() + ": " + httpEx.getResponseBodyAsString());
            } else {
                result.put("message", "Lỗi kết nối: " + e.getMessage());
            }
        }
        return result;
    }

    public String generateAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode) {
        return generateAnswerWithContext(question, contextChunks, mode, null);
    }

    /**
     * Tạo câu trả lời RAG dựa trên các đoạn tài liệu tìm thấy và lịch sử hội thoại (Synchronous)
     */
    public String generateAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode, List<ChatMessage> conversationHistory) {
        return generateAnswerWithContextDetailed(question, contextChunks, mode, conversationHistory).getAnswer();
    }

    /**
     * Như generateAnswerWithContext nhưng trả thêm tên model đã thực sự trả lời (có thể là model dự phòng).
     */
    public AnswerResult generateAnswerWithContextDetailed(String question, List<DocumentChunk> contextChunks, String mode, List<ChatMessage> conversationHistory) {
        if (!geminiConfig.hasApiKey()) {
            return new AnswerResult(generateOfflineAnswer(question, contextChunks), OFFLINE_MODEL_LABEL);
        }

        String systemPrompt = buildSystemPrompt(contextChunks, mode);
        List<Map<String, Object>> contents = buildContents(question, conversationHistory);
        String primaryModel = geminiConfig.getModel();

        List<String> candidates = buildModelCandidates(primaryModel);
        Exception lastException = null;
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            boolean useThinking = i == 0 || FALLBACK_MODEL.equalsIgnoreCase(candidate);
            try {
                String answer = callGenerateContentText(candidate, systemPrompt, contents, geminiConfig.getTemperature(), 8192,
                        useThinking ? geminiConfig.getThinkingLevel() : null);
                if (answer != null && !answer.isBlank()) {
                    if (!candidate.equalsIgnoreCase(primaryModel)) {
                        log.info("Auto-switched sync response from {} to {}", primaryModel, candidate);
                    }
                    return new AnswerResult(answer, candidate);
                }
            } catch (Exception e) {
                lastException = e;
                log.warn("Gemini model {} failed: {}", candidate, e.getMessage());
            }
        }

        String prefix = lastException != null
                ? "⚠️ Không gọi được Google Gemini API (" + describeError(lastException) + "). Dưới đây là các đoạn trích liên quan nhất từ tài liệu:\n\n"
                : "⚠️ Gemini không trả về nội dung. Dưới đây là các đoạn trích liên quan nhất từ tài liệu:\n\n";
        return new AnswerResult(prefix + generateOfflineAnswer(question, contextChunks), OFFLINE_MODEL_LABEL);
    }

    public static final String OFFLINE_MODEL_LABEL = "Offline Semantic Retrieval";

    private String describeError(Exception e) {
        if (e instanceof HttpStatusCodeException httpEx) {
            int code = httpEx.getStatusCode().value();
            if (code == 401 || code == 403) return "API Key không hợp lệ hoặc không có quyền";
            if (code == 429) return "vượt hạn mức gọi API, hãy thử lại sau";
            if (code >= 500) return "máy chủ Gemini đang quá tải";
            return "HTTP " + code;
        }
        return e.getMessage();
    }

    private List<String> buildModelCandidates(String primaryModel) {
        List<String> candidates = new ArrayList<>();
        if (primaryModel != null && !primaryModel.isBlank()) {
            candidates.add(primaryModel.trim());
        }
        for (String fb : FALLBACK_CHAIN) {
            if (candidates.stream().noneMatch(m -> m.equalsIgnoreCase(fb))) {
                candidates.add(fb);
            }
        }
        return candidates;
    }

    public String streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode, Consumer<String> chunkConsumer) {
        return streamAnswerWithContext(question, contextChunks, mode, null, chunkConsumer);
    }

    /**
     * Streaming câu trả lời theo Server-Sent Events (SSE) có hỗ trợ lịch sử hội thoại và tự fallback model
     */
    public String streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode,
                                          List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer) {
        return streamAnswerWithContext(question, contextChunks, mode, conversationHistory, chunkConsumer, () -> false);
    }

    /**
     * Streaming câu trả lời theo Server-Sent Events (SSE) có hỗ trợ lịch sử hội thoại, tự fallback model và hủy tức thì khi client ngắt
     */
    /**
     * Streaming câu trả lời. Trả về tên model đã thực sự sinh câu trả lời.
     */
    public String streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode,
                                          List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer,
                                          BooleanSupplier isCancelled) {
        BooleanSupplier cancelled = isCancelled != null ? isCancelled : () -> false;
        if (!geminiConfig.hasApiKey()) {
            streamTextSlowly(generateOfflineAnswer(question, contextChunks), chunkConsumer, cancelled);
            return OFFLINE_MODEL_LABEL;
        }

        String systemPrompt = buildSystemPrompt(contextChunks, mode);
        List<Map<String, Object>> contents = buildContents(question, conversationHistory);
        String primaryModel = geminiConfig.getModel();
        List<String> candidates = buildModelCandidates(primaryModel);
        String lastError = null;

        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            boolean useThinking = i == 0 || FALLBACK_MODEL.equalsIgnoreCase(candidate);
            String thinkingLevel = useThinking ? geminiConfig.getThinkingLevel() : null;

            StreamResult result = executeStreamRequest(candidate, systemPrompt, contents, chunkConsumer, cancelled, thinkingLevel);
            if (!result.success && !result.emittedAnyToken && result.thinkingRejected && thinkingLevel != null && !cancelled.getAsBoolean()) {
                // Model không hỗ trợ cấu hình thinkingLevel -> thử lại chính model đó không kèm thinking
                result = executeStreamRequest(candidate, systemPrompt, contents, chunkConsumer, cancelled, null);
            }
            if (cancelled.getAsBoolean()) {
                return candidate;
            }
            if (result.emittedAnyToken) {
                if (!candidate.equalsIgnoreCase(primaryModel)) {
                    log.info("Auto-switched stream response from {} to {}", primaryModel, candidate);
                }
                if (!result.success) {
                    chunkConsumer.accept("\n\n> ⚠️ *Kết nối tới Gemini bị gián đoạn giữa chừng, câu trả lời có thể chưa đầy đủ. Hãy thử hỏi lại.*");
                } else if ("MAX_TOKENS".equals(result.finishReason)) {
                    chunkConsumer.accept("\n\n> ⚠️ *Câu trả lời đã chạm giới hạn độ dài. Bạn có thể hỏi \"tiếp tục\" để xem phần còn lại.*");
                }
                return candidate;
            }
            if (result.success) {
                // Kết nối thành công nhưng không có nội dung (bị chặn an toàn hoặc hết token khi suy luận)
                lastError = "Model không trả về nội dung" + (result.finishReason != null ? " (finishReason=" + result.finishReason + ")" : "");
            } else {
                lastError = result.errorMessage;
            }
            log.warn("Stream model {} failed ({}), trying next candidate...", candidate, lastError);
        }

        // Tất cả model đều lỗi: vẫn trả về các đoạn trích liên quan để người dùng không nhận câu trả lời rỗng
        String fallback = "⚠️ **Hiện không gọi được Google Gemini** (" + summarizeError(lastError) + "). "
                + "Dưới đây là các đoạn trích liên quan nhất tìm được trong tài liệu:\n\n"
                + generateOfflineAnswer(question, contextChunks);
        streamTextSlowly(fallback, chunkConsumer, cancelled);
        return OFFLINE_MODEL_LABEL;
    }

    private void streamTextSlowly(String text, Consumer<String> chunkConsumer, BooleanSupplier cancelled) {
        String[] words = text.split("(?<= )");
        StringBuilder batch = new StringBuilder();
        for (String word : words) {
            if (cancelled.getAsBoolean()) return;
            batch.append(word);
            if (batch.length() >= 24) {
                chunkConsumer.accept(batch.toString());
                batch.setLength(0);
                try {
                    Thread.sleep(15);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        if (batch.length() > 0) {
            chunkConsumer.accept(batch.toString());
        }
    }

    private String summarizeError(String error) {
        if (error == null) return "không rõ nguyên nhân";
        if (error.contains("HTTP 401") || error.contains("HTTP 403") || error.contains("API_KEY_INVALID")) return "API Key không hợp lệ";
        if (error.contains("HTTP 429")) return "vượt hạn mức gọi API, vui lòng thử lại sau";
        if (error.contains("HTTP 5")) return "máy chủ Gemini đang quá tải";
        if (error.toLowerCase().contains("timed out")) return "hết thời gian chờ phản hồi";
        return error.length() > 160 ? error.substring(0, 160) + "..." : error;
    }

    private static class StreamResult {
        boolean success;
        boolean emittedAnyToken;
        boolean thinkingRejected;
        String errorMessage;
        String finishReason;
    }

    private StreamResult executeStreamRequest(String modelName, String systemPrompt,
                                              List<Map<String, Object>> contents, Consumer<String> chunkConsumer,
                                              BooleanSupplier cancelled, String thinkingLevel) {
        StreamResult result = new StreamResult();
        HttpURLConnection conn = null;
        try {
            String urlStr = String.format("%s/models/%s:streamGenerateContent?alt=sse&key=%s",
                    GEMINI_API_BASE, modelName, geminiConfig.getApiKey());

            Map<String, Object> requestBody = Map.of(
                    "system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                    "contents", contents,
                    "generationConfig", buildGenerationConfig(modelName, geminiConfig.getTemperature(), 8192, thinkingLevel)
            );

            byte[] postData = objectMapper.writeValueAsBytes(requestBody);
            conn = (HttpURLConnection) URI.create(urlStr).toURL().openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(STREAM_READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.getOutputStream().write(postData);

            int responseCode = conn.getResponseCode();
            if (responseCode >= 400) {
                InputStream errStream = conn.getErrorStream();
                String errText = errStream != null ? new String(errStream.readAllBytes(), StandardCharsets.UTF_8) : "HTTP " + responseCode;
                log.error("Gemini streaming ({}) returned error {}: {}", modelName, responseCode, errText);
                result.errorMessage = "HTTP " + responseCode + ": " + errText;
                result.thinkingRejected = responseCode == 400 && errText.toLowerCase().contains("thinking");
                return result;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!cancelled.getAsBoolean() && (line = reader.readLine()) != null) {
                    if (line.startsWith("data:")) {
                        String json = line.substring(5).trim();
                        if (json.isEmpty()) continue;

                        try {
                            JsonNode node = objectMapper.readTree(json);
                            String token = extractNonThoughtText(node);
                            if (token != null && !token.isEmpty()) {
                                result.emittedAnyToken = true;
                                chunkConsumer.accept(token);
                            }
                            JsonNode finish = node.path("candidates").path(0).path("finishReason");
                            if (finish.isTextual()) {
                                result.finishReason = finish.asText();
                            }
                            JsonNode blockReason = node.path("promptFeedback").path("blockReason");
                            if (blockReason.isTextual()) {
                                result.finishReason = "BLOCKED_" + blockReason.asText();
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }
            result.success = true;
        } catch (Exception e) {
            if (!cancelled.getAsBoolean()) {
                log.error("Streaming error ({}): {}", modelName, e.getMessage());
                result.errorMessage = e.getMessage();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return result;
    }

    private String callGenerateContentText(String modelName, String systemPrompt,
                                           List<Map<String, Object>> contents, double temperature, int maxTokens,
                                           String thinkingLevel) throws Exception {
        try {
            return callGenerateContentRaw(modelName, systemPrompt, contents,
                    buildGenerationConfig(modelName, temperature, maxTokens, thinkingLevel));
        } catch (HttpStatusCodeException e) {
            // Một số model không hỗ trợ thinkingConfig -> thử lại không kèm cấu hình suy luận
            if (thinkingLevel != null && e.getStatusCode().value() == 400
                    && e.getResponseBodyAsString().toLowerCase().contains("thinking")) {
                return callGenerateContentRaw(modelName, systemPrompt, contents,
                        buildGenerationConfig(modelName, temperature, maxTokens, null));
            }
            throw e;
        }
    }

    private String callGenerateContentRaw(String modelName, String systemPrompt,
                                          List<Map<String, Object>> contents, Map<String, Object> generationConfig) throws Exception {
        String url = String.format("%s/models/%s:generateContent?key=%s",
                GEMINI_API_BASE, modelName, geminiConfig.getApiKey());

        Map<String, Object> requestBody = new LinkedHashMap<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            requestBody.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        }
        requestBody.put("contents", contents);
        requestBody.put("generationConfig", generationConfig);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = generationRestTemplate.postForEntity(url, new HttpEntity<>(requestBody, headers), String.class);
        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            return extractNonThoughtText(objectMapper.readTree(response.getBody()));
        }
        return null;
    }

    private Map<String, Object> buildGenerationConfig(String modelName, double temperature, int maxTokens, String thinkingLevel) {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("temperature", temperature);
        cfg.put("maxOutputTokens", maxTokens);
        if (thinkingLevel != null && !thinkingLevel.isBlank()) {
            String level = thinkingLevel.trim().toUpperCase();
            if ("MINIMAL".equals(level) && modelName != null && modelName.contains("3.8")) {
                level = "LOW";
            }
            cfg.put("thinkingConfig", Map.of("thinkingLevel", level));
        }
        return cfg;
    }

    private String stripCodeFence(String text) {
        String t = text.trim();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            int lastFence = t.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                t = t.substring(firstNewline + 1, lastFence).trim();
            }
        }
        int open = t.indexOf('{');
        int close = t.lastIndexOf('}');
        return (open >= 0 && close > open) ? t.substring(open, close + 1) : t;
    }

    private String extractNonThoughtText(JsonNode root) {
        JsonNode parts = root.path("candidates").path(0).path("content").path("parts");
        if (!parts.isArray()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode part : parts) {
            if (part.path("thought").asBoolean(false)) {
                continue;
            }
            JsonNode textNode = part.path("text");
            if (!textNode.isMissingNode() && !textNode.isNull()) {
                sb.append(textNode.asText());
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private ResponseEntity<String> postJson(String url, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.postForEntity(url, new HttpEntity<>(body, headers), String.class);
    }

    private List<Map<String, Object>> buildContents(String question, List<ChatMessage> conversationHistory) {
        List<Map<String, Object>> contents = new ArrayList<>();
        if (conversationHistory != null && !conversationHistory.isEmpty()) {
            int start = Math.max(0, conversationHistory.size() - 6);
            for (int i = start; i < conversationHistory.size(); i++) {
                ChatMessage msg = conversationHistory.get(i);
                if (msg.getContent() == null || msg.getContent().isBlank()) continue;
                String role = "user".equalsIgnoreCase(msg.getRole()) ? "user" : "model";
                String content = msg.getContent().length() > 1500
                        ? msg.getContent().substring(0, 1500) + "..."
                        : msg.getContent();
                contents.add(Map.of("role", role, "parts", List.of(Map.of("text", content))));
            }
        }
        contents.add(Map.of("role", "user", "parts", List.of(Map.of("text", question))));
        return contents;
    }

    private String buildSystemPrompt(List<DocumentChunk> contextChunks, String mode) {
        boolean hasContext = contextChunks != null && !contextChunks.isEmpty();
        StringBuilder sb = new StringBuilder();
        sb.append("Bạn là AI Document Assistant, trợ lý thông minh phân tích và trả lời câu hỏi dựa trên các tài liệu người dùng đã tải lên.\n\n");
        sb.append("QUY TẮC BẮT BUỘC:\n");
        sb.append("1. Chỉ trả lời dựa trên thông tin có trong các đoạn tài liệu ngữ cảnh dưới đây (và mạch hội thoại trước đó nếu người dùng đang hỏi nối tiếp). Được phép suy luận, tính toán, tổng hợp từ các dữ kiện trong tài liệu, nhưng KHÔNG thêm dữ kiện bên ngoài.\n");
        sb.append("2. Trích dẫn nguồn bằng số thứ tự đoạn trong ngoặc vuông, ví dụ: [1], [2], [1, 3], đặt ngay sau luận điểm tương ứng. Chỉ dùng số của các đoạn có trong danh sách, không bịa số trích dẫn.\n");
        sb.append("3. Các đoạn ngữ cảnh được hệ thống tìm kiếm tự động nên có thể có đoạn không liên quan: hãy bỏ qua đoạn không liên quan, đừng cố gắng dùng hết.\n");
        sb.append("4. Nếu tài liệu không đủ thông tin để trả lời, hãy nói rõ \"Tài liệu hiện tại không đề cập đến thông tin này\", nêu những gì tài liệu CÓ đề cập gần nhất (nếu có) và gợi ý người dùng hỏi lại cụ thể hơn hoặc chọn đúng tài liệu. KHÔNG bịa đặt thông tin (anti-hallucination).\n");
        sb.append("5. Nếu người dùng chỉ chào hỏi, cảm ơn hoặc hỏi bạn là ai / có thể làm gì, hãy trả lời ngắn gọn, thân thiện và giới thiệu khả năng hỏi đáp, tóm tắt, giải thích, so sánh tài liệu — không cần trích dẫn.\n");
        sb.append("6. Đi thẳng vào câu trả lời, trình bày mạch lạc bằng Markdown (tiêu đề ngắn, gạch đầu dòng, bảng khi phù hợp). Câu hỏi đơn giản thì trả lời ngắn gọn; câu hỏi phức tạp thì trình bày đầy đủ.\n");
        sb.append("7. Trả lời bằng ngôn ngữ của câu hỏi (mặc định tiếng Việt), văn phong lịch sự, chuẩn xác; giữ nguyên thuật ngữ, số liệu, tên riêng như trong tài liệu.\n\n");

        if ("summarize".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ TÓM TẮT: Tóm tắt cô đọng nội dung chính theo cấu trúc: (1) Tổng quan 2-3 câu, (2) Các ý chính dạng gạch đầu dòng kèm trích dẫn, (3) Số liệu / mốc thời gian / kết luận quan trọng. Các đoạn ngữ cảnh được sắp theo thứ tự xuất hiện trong tài liệu.\n\n");
        } else if ("explain".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ GIẢI THÍCH: Giải thích cặn kẽ, dễ hiểu khái niệm / quy trình / nội dung được hỏi: định nghĩa, ý nghĩa, các bước hoặc thành phần, ví dụ minh họa lấy từ tài liệu; lý giải thuật ngữ chuyên môn.\n\n");
        } else if ("compare".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ SO SÁNH: Xác định các đối tượng cần so sánh, lập bảng Markdown đối chiếu theo từng tiêu chí (mỗi ô có trích dẫn khi có thể), sau đó đưa ra nhận xét tổng hợp điểm giống và khác. Nếu tài liệu thiếu dữ kiện cho tiêu chí nào thì ghi \"Không đề cập\".\n\n");
        } else {
            sb.append("CHẾ ĐỘ HỎI ĐÁP: Trả lời trực tiếp, chính xác câu hỏi; nêu điều kiện, ngoại lệ, số liệu cụ thể nếu tài liệu có.\n\n");
        }

        sb.append("=== DANH SÁCH ĐOẠN TÀI LIỆU NGỮ CẢNH ===\n");

        if (!hasContext) {
            sb.append("(Không tìm thấy đoạn tài liệu nào. Có thể người dùng chưa tải tài liệu lên hoặc phạm vi tài liệu được chọn không chứa nội dung liên quan. ")
              .append("Nếu đây là câu hỏi về nội dung, hãy thông báo không tìm thấy thông tin và hướng dẫn người dùng tải tài liệu lên ở mục \"Tài Liệu Cá Nhân\" hoặc chọn \"Tất cả tài liệu\".)\n");
        } else {
            for (int i = 0; i < contextChunks.size(); i++) {
                DocumentChunk chunk = contextChunks.get(i);
                sb.append(String.format("[%d] Tài liệu: '%s' (Trang %d, Đoạn %d):%n%s%n%n",
                        i + 1, chunk.getDocumentName(), chunk.getPageNumber(), chunk.getChunkIndex(), chunk.getContent()));
            }
        }
        sb.append("=== HẾT NGỮ CẢNH ===\n");

        return sb.toString();
    }

    private String generateOfflineAnswer(String question, List<DocumentChunk> contextChunks) {
        if (contextChunks == null || contextChunks.isEmpty()) {
            return "Hệ thống chưa tìm thấy tài liệu phù hợp để trả lời câu hỏi: \"" + question + "\".\n\n" +
                   "💡 Gợi ý: Hãy tải lên tài liệu liên quan (PDF, Word, PowerPoint, Excel, CSV, TXT) hoặc chọn phạm vi \"Tất cả tài liệu của tôi\".";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📌 **Các đoạn thông tin liên quan nhất trong tài liệu:**\n\n");
        int limit = Math.min(contextChunks.size(), 5);
        for (int i = 0; i < limit; i++) {
            DocumentChunk chunk = contextChunks.get(i);
            String content = chunk.getContent().replace("\n", " ");
            if (content.length() > 600) {
                content = content.substring(0, 600) + "...";
            }
            sb.append(String.format("[%d] **Trích từ '%s' (Trang %d):**%n> %s%n%n",
                    i + 1, chunk.getDocumentName(), chunk.getPageNumber(), content));
        }
        if (!geminiConfig.hasApiKey()) {
            sb.append("\n⚠️ *Lưu ý: Hệ thống đang ở chế độ trích xuất trực tiếp (chưa cấu hình Google Gemini API Key). Quản trị viên có thể nhập API Key trong trang Quản trị để AI tự động phân tích và trả lời tổng hợp.*");
        }
        return sb.toString();
    }

    private List<Float> parseFloatList(JsonNode valuesNode) {
        List<Float> vector = new ArrayList<>(valuesNode.size());
        for (JsonNode val : valuesNode) {
            vector.add((float) val.asDouble());
        }
        return vector;
    }

    /**
     * Thuật toán băm và tạo vector tần suất từ n-gram (fallback offline nhẹ, không phụ thuộc mạng)
     */
    private List<Float> generateTfIdfEmbedding(String text) {
        int dimensions = 128;
        float[] vector = new float[dimensions];
        if (text == null || text.trim().isEmpty()) {
            return floatArrayToList(vector);
        }

        String[] tokens = text.toLowerCase().replaceAll("[^\\p{L}\\p{Nd}\\s]", " ").split("\\s+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            int hash = Math.abs(token.hashCode()) % dimensions;
            vector[hash] += 1.0f;
        }

        float sumSq = 0.0f;
        for (float v : vector) {
            sumSq += v * v;
        }
        if (sumSq > 0) {
            float norm = (float) Math.sqrt(sumSq);
            for (int i = 0; i < dimensions; i++) {
                vector[i] /= norm;
            }
        }

        return floatArrayToList(vector);
    }

    private List<Float> floatArrayToList(float[] arr) {
        List<Float> list = new ArrayList<>(arr.length);
        for (float f : arr) {
            list.add(f);
        }
        return list;
    }
}
