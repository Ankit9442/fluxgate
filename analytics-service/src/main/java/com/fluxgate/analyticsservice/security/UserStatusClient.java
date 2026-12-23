package com.fluxgate.analyticsservice.security;

import com.fluxgate.analyticsservice.config.AnalyticsProperties;
import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.common.internal.UserStatus;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** This service cannot read user-service's tables, so it asks. Not cached: removal is immediate. */
@Component
class UserStatusClient {

    private final RestClient client;

    UserStatusClient(AnalyticsProperties properties) {
        this.client = RestClient.builder()
                .requestFactory(SecurityConfig.requestFactory())
                .baseUrl(properties.userServiceUrl().toString())
                .defaultHeader(InternalApi.TOKEN_HEADER, properties.userStatusToken())
                .build();
    }

    boolean isActive(Caller caller) {
        try {
            var status = client.get()
                    .uri(InternalApi.USER_STATUS_PATH, caller.orgId(), caller.userId())
                    .retrieve()
                    .body(UserStatus.class);
            if (status == null) {
                throw new UserCheckUnavailableException(new IllegalStateException("empty answer"));
            }
            return status.active();
        }
        catch (RestClientException ex) {
            throw new UserCheckUnavailableException(ex);
        }
    }
}
