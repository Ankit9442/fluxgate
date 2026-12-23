package com.fluxgate.gateway.ssrf;

import java.io.IOException;

public class SsrfBlockedException extends IOException {

    SsrfBlockedException(String host) {
        super("Blocked connection to non-public address of " + host);
    }
}
