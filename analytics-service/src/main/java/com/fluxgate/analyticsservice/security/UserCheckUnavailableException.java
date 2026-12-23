package com.fluxgate.analyticsservice.security;

import org.springframework.security.core.AuthenticationException;

/**
 * user-service could not be asked, so access is refused. Deliberately not an
 * AuthenticationServiceException, which Spring Security turns into a 500.
 */
public class UserCheckUnavailableException extends AuthenticationException {

    UserCheckUnavailableException(Throwable cause) {
        super("user-service is unavailable", cause);
    }
}
