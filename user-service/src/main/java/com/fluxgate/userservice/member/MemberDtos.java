package com.fluxgate.userservice.member;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class MemberDtos {

    private MemberDtos() {
    }

    /** Role defaults to MEMBER. */
    public record CreateMember(@NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12) @MaxBytes(72) String password, Role role) {

        @Override
        public String toString() {
            return "CreateMember[role=" + role + "]";
        }
    }

    public record Member(UUID id, String email, Role role, Instant createdAt) {

        static Member from(User user) {
            return new Member(user.getId(), user.getEmail(), user.getRole(), user.getCreatedAt());
        }
    }

    public record Me(UUID id, String email, Role role, UUID organizationId, String organizationName) {
    }
}
