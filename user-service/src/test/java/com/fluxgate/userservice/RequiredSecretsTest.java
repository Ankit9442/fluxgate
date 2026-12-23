package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.boot.SpringApplication;

/** Needs no containers: startup has to fail before anything is contacted. */
class RequiredSecretsTest {

    private static final List<String> NAMES = List.of("JWT_PRIVATE_KEY", "FLUXGATE_INTERNAL_TOKEN", "FLUXGATE_ANALYTICS_TOKEN", "POSTGRES_PASSWORD");

    static Stream<Arguments> emptyAndBlank() {
        return NAMES.stream().flatMap(name -> Stream.of("", " ".repeat(40))
                .map(value -> Arguments.of(name, value)));
    }

    @ParameterizedTest(name = "{0}=[{1}]")
    @MethodSource("emptyAndBlank")
    void startupFailsAndNamesTheSecret(String secret, String value) {
        var args = new ArrayList<String>();
        args.add("--server.port=0");
        NAMES.forEach(name -> args.add(
                "--" + name + "=" + (name.equals(secret) ? value : name + "-0123456789-0123456789")));

        assertThatThrownBy(() -> SpringApplication.run(UserServiceApplication.class, args.toArray(String[]::new)).close())
                .hasStackTraceContaining("Required secret " + secret + " is not set, empty or blank");
    }
}
