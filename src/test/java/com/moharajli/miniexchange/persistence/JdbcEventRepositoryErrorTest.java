package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.engine.OrderCancelled;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcEventRepositoryErrorTest {

    @Test
    void connectionErrorsAreRetryable() {
        RepositoryException error = saveWithFailingConnection("08001");

        assertTrue(error.retryable());
    }

    @Test
    void badDataErrorsAreNotRetryable() {
        RepositoryException error = saveWithFailingConnection("23514");

        assertFalse(error.retryable());
    }

    private static RepositoryException saveWithFailingConnection(String sqlState) {
        JdbcEventRepository repository = new JdbcEventRepository(() -> {
            throw new SQLException("simulated failure", sqlState);
        });

        return assertThrows(RepositoryException.class, () -> repository.save(new OrderCancelled(1, Instant.EPOCH)));
    }
}
