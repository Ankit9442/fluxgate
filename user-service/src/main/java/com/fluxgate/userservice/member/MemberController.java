package com.fluxgate.userservice.member;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.security.Caller;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MemberController {

    private final MemberService members;

    MemberController(MemberService members) {
        this.members = members;
    }

    @GetMapping("/api/me")
    MemberDtos.Me me(@AuthenticationPrincipal Jwt jwt) {
        return members.me(Caller.of(jwt));
    }

    @GetMapping("/api/members")
    List<MemberDtos.Member> list(@AuthenticationPrincipal Jwt jwt) {
        return members.list(Caller.of(jwt).orgId());
    }

    @PostMapping("/api/members")
    @ResponseStatus(HttpStatus.CREATED)
    MemberDtos.Member create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MemberDtos.CreateMember request) {
        return members.create(Caller.of(jwt).orgId(), request);
    }

    @DeleteMapping("/api/members/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        members.remove(Caller.of(jwt), id);
    }
}
