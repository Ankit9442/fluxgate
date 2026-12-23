package com.fluxgate.userservice.auth;

import java.time.Duration;

record Session(String accessToken, Duration accessTokenTtl, String refreshToken, Duration refreshTokenTtl) {

    @Override
    public String toString() {
        return "Session[redacted]";
    }
}
