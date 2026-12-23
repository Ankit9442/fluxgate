package com.fluxgate.userservice.auth;

import com.fluxgate.userservice.member.MaxBytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

final class AuthDtos {

    private AuthDtos() {
    }

    record Signup(@NotBlank @Size(max = 100) String organizationName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12) @MaxBytes(72) String password) {

        @Override
        public String toString() {
            return "Signup[redacted]";
        }
    }

    record Login(@NotBlank @Size(max = 254) String email, @NotBlank @MaxBytes(72) String password) {

        @Override
        public String toString() {
            return "Login[redacted]";
        }
    }

    record AccessToken(String accessToken, String tokenType, long expiresIn) {
    }
}
