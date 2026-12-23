package com.fluxgate.gateway.web;

import java.net.ConnectException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLHandshakeException;

import com.fluxgate.gateway.ssrf.SsrfBlockedException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import reactor.netty.internal.shaded.reactor.pool.PoolAcquireTimeoutException;

public final class Failures {

    private Failures() {
    }

    /** True when the target cannot have received the request, so repeating it is safe. */
    public static boolean neverSent(Throwable error) {
        return causedBy(error, ConnectException.class) || causedBy(error, UnknownHostException.class)
                || causedBy(error, SSLHandshakeException.class) || causedBy(error, SsrfBlockedException.class)
                || causedBy(error, CallNotPermittedException.class)
                || causedBy(error, PoolAcquireTimeoutException.class);
    }

    public static boolean causedBy(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
