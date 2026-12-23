package com.fluxgate.analyticsservice.usage;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.dao.PermissionDeniedDataAccessException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.TransactionException;

final class Failures {

    private Failures() {
    }

    /**
     * True when the database, not the record, is at fault: it is unreachable or busy, or its schema
     * or permissions are wrong. Such a failure is retried for as long as it takes.
     */
    static boolean isTemporary(Throwable error) {
        return error instanceof TransientDataAccessException || error instanceof RecoverableDataAccessException
                || error instanceof DataAccessResourceFailureException
                || error instanceof InvalidDataAccessResourceUsageException
                || error instanceof PermissionDeniedDataAccessException || error instanceof TransactionException;
    }
}
