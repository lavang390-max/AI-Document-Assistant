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
    private final RestTemplate restTemplate = createRestTemplate();

    private static RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(20000);
        return new RestTemplate(factory);
    }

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

            String prompt = "Dựa vào lịch sử hội thoại ngắn dưới đây, hãy viết lại câu hỏi mới nhất thành một câu truy vấn tìm kiếm tài liệu độc lập, rõ nghĩa bằng tiếng Việt (giữ nguyên tên riêng/thuật ngữ nếu có). Chỉ trả về đúng câu truy vấn đã viết lại, không giải thích thêm.\n\n"
                    + "Lịch sử:\n" + conv
                    + "\nCâu hỏi mới: " + question;

            String rewritten = callGenerateContentText(FALLBACK_MODEL, null, List.of(
                    Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))
            ), 0.0, 128);

            if (rewritten != null && !rewritten.isBlank() && rewritten.length() < 400) {
                return rewritten.trim();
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
            StringBuilder sample = new StringBuilder();
            for (DocumentChunk chunk : chunks) {
                if (sample.length() > 4500) break;
                sample.append(chunk.getContent()).append("\n\n");
            }

            String prompt = "Bạn là trợ lý phân tích tài liệu. Dựa vào trích đoạn đầu của tài liệu '" + filename + "' dưới đây, hãy trả về JSON hợp lệ theo đúng schema:\n"
                    + "{\"summary\": \"Tóm tắt ngắn gọn 2-3 câu bằng tiếng Việt về nội dung cốt lõi\", \"suggestedQuestions\": [\"Câu hỏi gợi ý 1\", \"Câu hỏi gợi ý 2\", \"Câu hỏi gợi ý 3\"]}\n\n"
                    + "Nội dung trích đoạn:\n" + sample;

            String url = String.format("%s/models/%s:generateContent?key=%s",
                    GEMINI_API_BASE, FALLBACK_MODEL, geminiConfig.getApiKey());

            Map<String, Object> requestBody = Map.of(
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))),
                    "generationConfig", Map.of(
                            "temperature", 0.2,
                            "maxOutputTokens", 512,
                            "responseMimeType", "application/json"
                    )
            );

            ResponseEntity<String> response = postJson(url, requestBody);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode textNode = objectMapper.readTree(response.getBody())
                        .path("candidates").path(0).path("content").path("parts").path(0).path("text");
                if (!textNode.isMissingNode()) {
                    JsonNode parsed = objectMapper.readTree(textNode.asText());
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
            ), 0.1, 2048);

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
            ), 0.0, 512, true);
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
                    ), 0.0, 512, true);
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
        if (!geminiConfig.hasApiKey()) {
            return generateOfflineAnswer(question, contextChunks);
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
                String answer = callGenerateContentText(candidate, systemPrompt, contents, geminiConfig.getTemperature(), 8192, useThinking);
                if (answer != null) {
                    if (!candidate.equalsIgnoreCase(primaryModel)) {
                        log.info("Auto-switched sync response from {} to {}", primaryModel, candidate);
                    }
                    return answer;
                }
            } catch (Exception e) {
                lastException = e;
                log.warn("Gemini model {} failed: {}", candidate, e.getMessage());
            }
        }

        if (lastException != null) {
            return "Đã xảy ra lỗi khi gọi Google Gemini API: " + lastException.getMessage() + "\n\n" + generateOfflineAnswer(question, contextChunks);
        }
        return generateOfflineAnswer(question, contextChunks);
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

    public void streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode, Consumer<String> chunkConsumer) {
        streamAnswerWithContext(question, contextChunks, mode, null, chunkConsumer);
    }

    /**
     * Streaming câu trả lời theo Server-Sent Events (SSE) có hỗ trợ lịch sử hội thoại và tự fallback model
     */
    public void streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode,
                                        List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer) {
        streamAnswerWithContext(question, contextChunks, mode, conversationHistory, chunkConsumer, () -> false);
    }

    /**
     * Streaming câu trả lời theo Server-Sent Events (SSE) có hỗ trợ lịch sử hội thoại, tự fallback model và hủy tức thì khi client ngắt
     */
    public void streamAnswerWithContext(String question, List<DocumentChunk> contextChunks, String mode,
                                        List<ChatMessage> conversationHistory, Consumer<String> chunkConsumer,
                                        BooleanSupplier isCancelled) {
        BooleanSupplier cancelled = isCancelled != null ? isCancelled : () -> false;
        if (!geminiConfig.hasApiKey()) {
            String offline = generateOfflineAnswer(question, contextChunks);
            for (String word : offline.split(" ")) {
                if (cancelled.getAsBoolean()) break;
                chunkConsumer.accept(word + " ");
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return;
        }

        String systemPrompt = buildSystemPrompt(contextChunks, mode);
        List<Map<String, Object>> contents = buildContents(question, conversationHistory);
        String primaryModel = geminiConfig.getModel();
        List<String> candidates = buildModelCandidates(primaryModel);
        String lastError = null;

        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            boolean useThinking = i == 0 || FALLBACK_MODEL.equalsIgnoreCase(candidate);
            int readTimeoutMs = (i == 0 && !FALLBACK_MODEL.equalsIgnoreCase(candidate)) ? 12000 : 45000;

            StreamResult result = executeStreamRequest(candidate, systemPrompt, contents, chunkConsumer, cancelled, useThinking, readTimeoutMs);
            if (cancelled.getAsBoolean()) {
                return;
            }
            if (result.success) {
                if (!candidate.equalsIgnoreCase(primaryModel)) {
                    log.info("Auto-switched stream response from {} to {}", primaryModel, candidate);
                }
                return;
            }
            if (result.emittedAnyToken) {
                // Đã stream được một phần câu trả lời trước khi ngắt giữa chừng
                return;
            }
            lastError = result.errorMessage;
            log.warn("Stream model {} failed ({}), trying next candidate...", candidate, lastError);
        }

        chunkConsumer.accept("\n[Tất cả các model Gemini đều đang bận tạm thời. Vui lòng thử lại sau giây lát. Chi tiết: " + lastError + "]");
    }

    private static class StreamResult {
        boolean success;
        boolean emittedAnyToken;
        String errorMessage;
    }

    private StreamResult executeStreamRequest(String modelName, String systemPrompt,
                                              List<Map<String, Object>> contents, Consumer<String> chunkConsumer,
                                              BooleanSupplier cancelled, boolean useThinking, int readTimeoutMs) {
        StreamResult result = new StreamResult();
        HttpURLConnection conn = null;
        try {
            String urlStr = String.format("%s/models/%s:streamGenerateContent?alt=sse&key=%s",
                    GEMINI_API_BASE, modelName, geminiConfig.getApiKey());

            Map<String, Object> requestBody = Map.of(
                    "system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                    "contents", contents,
                    "generationConfig", buildGenerationConfig(modelName, geminiConfig.getTemperature(), 8192, useThinking)
            );

            byte[] postData = objectMapper.writeValueAsBytes(requestBody);
            conn = (HttpURLConnection) URI.create(urlStr).toURL().openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(readTimeoutMs);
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
                return result;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!cancelled.getAsBoolean() && (line = reader.readLine()) != null) {
                    if (line.startsWith("data: ")) {
                        String json = line.substring(6).trim();
                        if (json.isEmpty()) continue;

                        try {
                            JsonNode node = objectMapper.readTree(json);
                            String token = extractNonThoughtText(node);
                            if (token != null && !token.isEmpty()) {
                                result.emittedAnyToken = true;
                                chunkConsumer.accept(token);
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }
            result.success = true;
        } catch (Exception e) {
            if (!cancelled.getAsBoolean()) {
                log.error("Streaming error ({}): {}", modelName, e.getMessage(), e);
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
                                           List<Map<String, Object>> contents, double temperature, int maxTokens) throws Exception {
        return callGenerateContentText(modelName, systemPrompt, contents, temperature, maxTokens, false);
    }

    private String callGenerateContentText(String modelName, String systemPrompt,
                                           List<Map<String, Object>> contents, double temperature, int maxTokens, boolean withThinking) throws Exception {
        String url = String.format("%s/models/%s:generateContent?key=%s",
                GEMINI_API_BASE, modelName, geminiConfig.getApiKey());

        Map<String, Object> requestBody = new LinkedHashMap<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            requestBody.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        }
        requestBody.put("contents", contents);
        requestBody.put("generationConfig", buildGenerationConfig(modelName, temperature, maxTokens, withThinking));

        ResponseEntity<String> response = postJson(url, requestBody);
        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            return extractNonThoughtText(objectMapper.readTree(response.getBody()));
        }
        return null;
    }

    private Map<String, Object> buildGenerationConfig(String modelName, double temperature, int maxTokens, boolean withThinking) {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("temperature", temperature);
        cfg.put("maxOutputTokens", maxTokens);
        if (withThinking && geminiConfig.getThinkingLevel() != null && !geminiConfig.getThinkingLevel().isBlank()) {
            String level = geminiConfig.getThinkingLevel().trim().toUpperCase();
            if ("MINIMAL".equals(level) && modelName != null && modelName.contains("3.8")) {
                level = "LOW";
            }
            cfg.put("thinkingConfig", Map.of("thinkingLevel", level));
        }
        return cfg;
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
        StringBuilder sb = new StringBuilder();
        sb.append("Bạn là AI Document Assistant, trợ lý thông minh phân tích và trả lời câu hỏi dựa trên các tài liệu được cung cấp.\n\n");
        sb.append("QUY TẮC BẮT BUỘC:\n");
        sb.append("1. Chỉ trả lời dựa trên thông tin có trong các đoạn tài liệu ngữ cảnh dưới đây (và mạch hội thoại trước đó nếu đang hỏi nối tiếp).\n");
        sb.append("2. Trích dẫn rõ nguồn tương ứng bằng cách đặt số thứ tự trong ngoặc vuông, ví dụ: [1], [2], [1, 2] ngay sau luận điểm tương ứng.\n");
        sb.append("3. Nếu thông tin trong tài liệu không đủ hoặc không có câu trả lời, hãy nói rõ: 'Tài liệu hiện tại không đề cập đến thông tin này' và giải thích ngắn gọn, KHÔNG tự bịa đặt thông tin (anti-hallucination).\n");
        sb.append("4. Trình bày câu trả lời rõ ràng, mạch lạc, dùng định dạng Markdown (tiêu đề, gạch đầu dòng, bảng biểu khi phù hợp).\n");
        sb.append("5. Luôn trả lời bằng tiếng Việt lịch sự, chuẩn xác.\n\n");

        if ("summarize".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ TÓM TẮT: Hãy tóm tắt cô đọng các nội dung chính, trích xuất các ý cốt lõi, số liệu và kết luận quan trọng nhất từ tài liệu theo các gạch đầu dòng rõ ràng.\n\n");
        } else if ("explain".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ GIẢI THÍCH: Hãy giải thích cặn kẽ, dễ hiểu các khái niệm, quy trình hoặc nội dung được hỏi, lý giải các thuật ngữ dựa trên tài liệu.\n\n");
        } else if ("compare".equalsIgnoreCase(mode)) {
            sb.append("CHẾ ĐỘ SO SÁNH: Hãy đối chiếu, so sánh các khía cạnh, tài liệu hoặc tiêu chí được đề cập trong tài liệu bằng bảng Markdown trực quan kèm nhận xét tổng hợp.\n\n");
        }

        sb.append("=== DANH SÁCH ĐOẠN TÀI LIỆU NGỮ CẢNH ===\n");

        if (contextChunks == null || contextChunks.isEmpty()) {
            sb.append("(Không có tài liệu nào liên quan)\n");
        } else {
            for (int i = 0; i < contextChunks.size(); i++) {
                DocumentChunk chunk = contextChunks.get(i);
                sb.append(String.format("[%d] Tài liệu: '%s' (Trang %d, Đoạn %d):\n%s\n\n",
                        i + 1, chunk.getDocumentName(), chunk.getPageNumber(), chunk.getChunkIndex(), chunk.getContent()));
            }
        }

        return sb.toString();
    }

    private String generateOfflineAnswer(String question, List<DocumentChunk> contextChunks) {
        if (contextChunks == null || contextChunks.isEmpty()) {
            return "Hệ thống chưa tìm thấy tài liệu phù hợp để trả lời câu hỏi: \"" + question + "\".\n\n" +
                   "💡 Gợi ý: Hãy upload thêm tài liệu (PDF, Word, CSV, TXT) hoặc nhập Google Gemini API Key trong phần Cài Đặt để kích hoạt đầy đủ tính năng suy luận AI.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📌 **Tóm tắt thông tin liên quan từ tài liệu:**\n\n");
        for (int i = 0; i < contextChunks.size(); i++) {
            DocumentChunk chunk = contextChunks.get(i);
            sb.append(String.format("[%d] **Trích từ '%s' (Trang %d):**\n> %s\n\n",
                    i + 1, chunk.getDocumentName(), chunk.getPageNumber(), chunk.getContent().replace("\n", " ")));
        }
        sb.append("\n⚠️ *Lưu ý: Bạn đang ở chế độ xem trích xuất trực tiếp. Hãy thiết lập `GEMINI_API_KEY` trong file cấu hình hoặc trên giao diện để AI Gemini tự động phân tích và trả lời câu hỏi tổng hợp.*");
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
