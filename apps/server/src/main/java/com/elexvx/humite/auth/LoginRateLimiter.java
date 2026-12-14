package com.elexvx.humite.auth;

import com.elexvx.humite.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
// 进程内正交多桶滑动时间窗限流（IP:username 细粒度桶 + 源 IP 聚合桶 + 目标真实账户/2FA 独立桶）。
// Process-local orthogonal multi-bucket sliding-window rate limiter (IP:username, source IP, and target account/2FA buckets).
public class LoginRateLimiter {
    static final int LIMIT = 8;
    static final int IP_LIMIT = 24;
    static final int ACCOUNT_LIMIT = 12;
    static final int TWO_FACTOR_ACCOUNT_LIMIT = 8;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_TRACKED_KEYS = 10_000;
    private static final int PRUNE_INTERVAL = 256;

    private final Map<String, Deque<Instant>> failures = new LinkedHashMap<>(128, 0.75f, true);
    private final Map<String, Deque<Instant>> ipFailures = new LinkedHashMap<>(128, 0.75f, true);
    private final Map<UUID, Deque<Instant>> accountFailures = new LinkedHashMap<>(128, 0.75f, true);
    private final Map<UUID, Deque<Instant>> twoFactorAccountFailures = new LinkedHashMap<>(128, 0.75f, true);
    private final Clock clock;
    private int operations;

    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized void consumeRegistration(String address) {
        String key = "registration:" + address;
        recordOrReject(failures, key, LIMIT, "REGISTRATION_RATE_LIMITED", "error.rate_limit.registration");
    }

    public synchronized void consumeRecovery(String value) {
        String key = "recovery:" + value;
        recordOrReject(failures, key, LIMIT, "RECOVERY_RATE_LIMITED", "error.rate_limit.recovery");
    }

    public synchronized void check(String key) {
        checkBucket(failures, key, LIMIT, "LOGIN_RATE_LIMITED", "error.rate_limit.login");
    }

    public synchronized void checkIp(String remoteAddress) {
        if (remoteAddress == null || remoteAddress.isBlank()) {
            return;
        }
        checkBucket(ipFailures, remoteAddress, IP_LIMIT, "LOGIN_RATE_LIMITED", "error.rate_limit.login");
    }

    public synchronized void checkAccount(UUID userId) {
        if (userId == null) {
            return;
        }
        checkBucket(accountFailures, userId, ACCOUNT_LIMIT, "LOGIN_RATE_LIMITED", "error.rate_limit.login");
    }

    public synchronized void checkTwoFactorRecovery(String key) {
        checkBucket(failures, key, LIMIT, "TWO_FACTOR_RATE_LIMITED", "error.two_factor.rate_limited");
    }

    public synchronized void checkTwoFactorAccount(UUID userId) {
        if (userId == null) {
            return;
        }
        checkBucket(
                twoFactorAccountFailures,
                userId,
                TWO_FACTOR_ACCOUNT_LIMIT,
                "TWO_FACTOR_RATE_LIMITED",
                "error.two_factor.rate_limited");
    }

    public synchronized void failure(String key) {
        recordFailure(failures, key);
    }

    public synchronized void failureIp(String remoteAddress) {
        if (remoteAddress == null || remoteAddress.isBlank()) {
            return;
        }
        recordFailure(ipFailures, remoteAddress);
    }

    public synchronized void failureAccount(UUID userId) {
        if (userId == null) {
            return;
        }
        recordFailure(accountFailures, userId);
    }

    public synchronized void failureTwoFactorAccount(UUID userId) {
        if (userId == null) {
            return;
        }
        recordFailure(twoFactorAccountFailures, userId);
    }

    public synchronized void success(String key) {
        failures.remove(key);
    }

    public synchronized void successAccount(UUID userId) {
        if (userId != null) {
            accountFailures.remove(userId);
        }
    }

    public synchronized void successTwoFactorAccount(UUID userId) {
        if (userId != null) {
            twoFactorAccountFailures.remove(userId);
        }
    }

    int trackedKeyCount() {
        return failures.size();
    }

    private <K> void checkBucket(Map<K, Deque<Instant>> bucket, K key, int threshold, String code, String messageKey) {
        Deque<Instant> attempts = bucket.get(key);
        if (attempts == null) {
            return;
        }
        evict(attempts);
        if (attempts.isEmpty()) {
            bucket.remove(key);
            return;
        }
        if (attempts.size() >= threshold) {
            throw ApiException.localized(HttpStatus.TOO_MANY_REQUESTS, code, messageKey);
        }
    }

    private <K> void recordFailure(Map<K, Deque<Instant>> bucket, K key) {
        pruneIfNeeded(bucket, key);
        Deque<Instant> attempts = bucket.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        evict(attempts);
        attempts.addLast(clock.instant());
    }

    private <K> void recordOrReject(
            Map<K, Deque<Instant>> bucket,
            K key,
            int threshold,
            String code,
            String messageKey) {
        pruneIfNeeded(bucket, key);
        Deque<Instant> attempts = bucket.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        evict(attempts);
        if (attempts.size() >= threshold) {
            throw ApiException.localized(HttpStatus.TOO_MANY_REQUESTS, code, messageKey);
        }
        attempts.addLast(clock.instant());
    }

    private <K> void pruneIfNeeded(Map<K, Deque<Instant>> bucket, K incomingKey) {
        operations++;
        boolean atCapacity = !bucket.containsKey(incomingKey) && bucket.size() >= MAX_TRACKED_KEYS;
        if (operations < PRUNE_INTERVAL && !atCapacity) {
            return;
        }
        operations = 0;
        bucket.entrySet().removeIf(entry -> {
            evict(entry.getValue());
            return entry.getValue().isEmpty();
        });
        if (!bucket.containsKey(incomingKey) && bucket.size() >= MAX_TRACKED_KEYS) {
            // 优先淘汰仅探测过 1 次的随机噪音键，防止海量随机用户名冲刷掉已累计多次失败的热点键。
            // Evict single-probe noise entries before multi-failure hot keys so random username floods cannot reset active brute-force counters.
            Iterator<Map.Entry<K, Deque<Instant>>> singleProbeIterator = bucket.entrySet().iterator();
            while (singleProbeIterator.hasNext() && bucket.size() >= MAX_TRACKED_KEYS) {
                Map.Entry<K, Deque<Instant>> entry = singleProbeIterator.next();
                if (entry.getValue().size() <= 1) {
                    singleProbeIterator.remove();
                }
            }
            Iterator<Map.Entry<K, Deque<Instant>>> fallbackIterator = bucket.entrySet().iterator();
            while (fallbackIterator.hasNext() && bucket.size() >= MAX_TRACKED_KEYS) {
                fallbackIterator.next();
                fallbackIterator.remove();
            }
        }
    }

    private void evict(Deque<Instant> attempts) {
        Instant cutoff = clock.instant().minus(WINDOW);
        while (!attempts.isEmpty() && attempts.peekFirst().isBefore(cutoff)) {
            attempts.removeFirst();
        }
    }
}
