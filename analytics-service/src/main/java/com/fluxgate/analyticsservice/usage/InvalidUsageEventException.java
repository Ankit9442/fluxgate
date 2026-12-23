package com.fluxgate.analyticsservice.usage;

/** The record itself is wrong, so trying again cannot help. */
class InvalidUsageEventException extends RuntimeException {

    InvalidUsageEventException(String message) {
        super(message);
    }

    InvalidUsageEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
