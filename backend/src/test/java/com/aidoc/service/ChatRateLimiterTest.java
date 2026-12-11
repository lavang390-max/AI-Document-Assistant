package com.aidoc.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatRateLimiterTest {

    @Test
    void blocksAfterLimitPerUser_andKeepsUsersIndependent() {
        ChatRateLimiter limiter = new ChatRateLimiter(3);
        assertEquals(0, limiter.tryAcquire("u1"));
        assertEquals(0, limiter.tryAcquire("u1"));
        assertEquals(0, limiter.tryAcquire("u1"));
        long wait = limiter.tryAcquire("u1");
        assertTrue(wait > 0 && wait <= 60, "phải chờ trong khoảng 1-60 giây, thực tế: " + wait);
        assertEquals(0, limiter.tryAcquire("u2"));
    }

    @Test
    void zeroMeansUnlimited() {
        ChatRateLimiter limiter = new ChatRateLimiter(0);
        for (int i = 0; i < 100; i++) {
            assertEquals(0, limiter.tryAcquire("u1"));
        }
    }
}
