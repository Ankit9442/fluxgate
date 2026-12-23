package com.fluxgate.userservice.member;

import java.util.UUID;

import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.common.internal.UserStatus;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** For analytics-service only; SecurityConfig requires its service credential. */
@RestController
class InternalUserController {

    private final MemberService members;

    InternalUserController(MemberService members) {
        this.members = members;
    }

    @GetMapping(InternalApi.USER_STATUS_PATH)
    UserStatus status(@PathVariable UUID orgId, @PathVariable UUID userId) {
        return new UserStatus(members.isActive(orgId, userId));
    }
}
