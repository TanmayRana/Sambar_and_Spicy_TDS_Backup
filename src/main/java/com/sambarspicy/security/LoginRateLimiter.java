package com.sambarspicy.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/** Per-process limit using the actual peer address, never untrusted forwarding headers. */
@Component
public class LoginRateLimiter {
    private static final int LIMIT = 10;
    private static final int MAX_PEERS = 10_000;
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final Clock clock;

    public LoginRateLimiter() { this(Clock.systemUTC()); }
    LoginRateLimiter(Clock clock) { this.clock = clock; }

    public synchronized boolean allow(String peer) {
        Instant now = clock.instant();
        buckets.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
        Bucket bucket = buckets.get(peer);
        if (bucket == null) {
            if (buckets.size() >= MAX_PEERS) return false;
            buckets.put(peer, new Bucket(1, now.plus(WINDOW)));
            return true;
        }
        if (bucket.count() >= LIMIT) return false;
        buckets.put(peer, new Bucket(bucket.count() + 1, bucket.expiresAt()));
        return true;
    }

    private record Bucket(int count, Instant expiresAt) {}
}
