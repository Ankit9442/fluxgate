package com.fluxgate.userservice.auth;

import java.time.Duration;
import java.util.List;

import com.fluxgate.userservice.security.Secrets;
import com.fluxgate.userservice.web.ApiException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limits failed logins per email and IP, and per email across all IPs. An attempt is counted before
 * the password is checked, so parallel guesses cannot slip past the limit; a successful login takes
 * its count back. Without Redis, logins are allowed.
 */
@Component
class LoginThrottle {

    private static final Logger log = LoggerFactory.getLogger(LoginThrottle.class);

    /** Returns 0 and counts the attempt, or returns the milliseconds to wait. */
    private static final RedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local wait = 0
            for i = 1, 2 do
              if tonumber(redis.call('GET', KEYS[i]) or '0') >= tonumber(ARGV[i]) then
                wait = math.max(wait, redis.call('PTTL', KEYS[i]))
              end
            end
            if wait > 0 then return wait end
            for i = 1, 2 do
              if redis.call('INCR', KEYS[i]) == 1 then redis.call('PEXPIRE', KEYS[i], ARGV[3]) end
            end
            return 0
            """, Long.class);

    /** Forgets this email and IP, and returns the one attempt to the email's total. */
    private static final RedisScript<Long> SUCCEEDED = new DefaultRedisScript<>("""
            redis.call('DEL', KEYS[1])
            if tonumber(redis.call('GET', KEYS[2]) or '0') > 0 then redis.call('DECR', KEYS[2]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final LoginThrottleProperties properties;
    private final Counter unavailable;

    LoginThrottle(StringRedisTemplate redis, LoginThrottleProperties properties, MeterRegistry metrics) {
        this.redis = redis;
        this.properties = properties;
        this.unavailable = metrics.counter("fluxgate.login.throttle.unavailable");
    }

    /** Throws 429 with Retry-After when either limit is reached. */
    void reserve(String email, String ip) {
        Long wait;
        try {
            wait = redis.execute(RESERVE, keys(email, ip), Integer.toString(properties.maxPerEmailAndIp()),
                    Integer.toString(properties.maxPerEmail()), Long.toString(properties.window().toMillis()));
        }
        catch (DataAccessException ex) {
            skipped(ex);
            return;
        }
        if (wait != null && wait > 0) {
            var error = new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed logins; try again later");
            long seconds = Duration.ofMillis(wait).plusMillis(999).toSeconds();
            error.getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
            throw error;
        }
    }

    void succeeded(String email, String ip) {
        try {
            redis.execute(SUCCEEDED, keys(email, ip));
        }
        catch (DataAccessException ex) {
            skipped(ex);
        }
    }

    private static List<String> keys(String email, String ip) {
        return List.of("login:pair:" + Secrets.sha256(email + "|" + ip), "login:email:" + Secrets.sha256(email));
    }

    private void skipped(DataAccessException ex) {
        unavailable.increment();
        log.warn("Login throttle skipped, Redis unavailable: {}", ex.toString());
    }
}
