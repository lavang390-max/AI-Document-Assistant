package com.aidoc.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Giới hạn số câu hỏi mỗi người dùng được gửi trong 1 phút (cửa sổ trượt, lưu trong bộ nhớ)
 * để một tài khoản không thể dùng hết hạn mức Gemini API của cả hệ thống.
 */
@Component
public class ChatRateLimiter {

    private static final long WINDOW_MS = 60_000L;

    private final int maxPerMinute;
    private final Map<String, Deque<Long>> requests = new ConcurrentHashMap<>();

    public ChatRateLimiter(@Value("${app.chat.max-questions-per-minute:15}") int maxPerMinute) {
        this.maxPerMinute = maxPerMinute;
    }

    /**
     * Ghi nhận một câu hỏi mới. Trả về 0 nếu được phép, ngược lại là số giây cần chờ.
     */
    public long tryAcquire(String userKey) {
        if (maxPerMinute <= 0 || userKey == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        Deque<Long> window = requests.computeIfAbsent(userKey, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= maxPerMinute) {
                long waitMs = WINDOW_MS - (now - window.peekFirst());
                return Math.max(1, (waitMs + 999) / 1000);
            }
            window.addLast(now);
            return 0;
        }
    }

    public int getMaxPerMinute() {
        return maxPerMinute;
    }

    /** Bị ném khi người dùng hỏi quá nhanh; GlobalExceptionHandler chuyển thành HTTP 429. */
    public static class RateLimitExceededException extends RuntimeException {
        private final long retryAfterSeconds;

        public RateLimitExceededException(long retryAfterSeconds, int maxPerMinute) {
            super("Bạn đã gửi quá " + maxPerMinute + " câu hỏi trong 1 phút. Vui lòng thử lại sau "
                    + retryAfterSeconds + " giây.");
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public long getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}
