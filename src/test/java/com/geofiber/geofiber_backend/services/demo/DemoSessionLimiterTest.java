package com.geofiber.geofiber_backend.services.demo;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSessionLimiterTest {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-03T10:00:00Z"));
    private final DemoSessionLimiter limiter = new DemoSessionLimiter(now::get);

    @Test
    void fiveAllowedSixthRefused() {
        for (int i = 0; i < DemoSessionLimiter.MAX_PER_HOUR; i++) {
            assertTrue(limiter.tryAcquire("10.0.0.1"));
        }
        assertFalse(limiter.tryAcquire("10.0.0.1"));
    }

    @Test
    void windowSlides() {
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.tryAcquire("10.0.0.1"));
        }
        now.set(Instant.parse("2026-12-03T11:00:01Z"));
        assertTrue(limiter.tryAcquire("10.0.0.1"));
    }

    @Test
    void addressesAreIndependent() {
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("10.0.0.1");
        }
        assertFalse(limiter.tryAcquire("10.0.0.1"));
        assertTrue(limiter.tryAcquire("10.0.0.2"));
    }

    @Test
    void nullAddressCountsAsOneKey() {
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.tryAcquire(null));
        }
        assertFalse(limiter.tryAcquire(null));
    }
}
