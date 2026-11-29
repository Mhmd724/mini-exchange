package com.moharajli.miniexchange.persistence;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseConfigTest {

    @Test
    void readsAllThreeVariables() {
        DatabaseConfig config = DatabaseConfig.fromEnvironment(Map.of(
                "DB_URL", "jdbc:postgresql://localhost:5433/miniexchange",
                "DB_USER", "trader",
                "DB_PASSWORD", "secret"));

        assertEquals("jdbc:postgresql://localhost:5433/miniexchange", config.url());
        assertEquals("trader", config.user());
        assertEquals("secret", config.password());
    }

    @Test
    void failsFastListingEveryMissingVariable() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> DatabaseConfig.fromEnvironment(Map.of("DB_URL", "jdbc:postgresql://localhost/x", "DB_USER", " ")));

        assertEquals("Missing environment variables: DB_USER, DB_PASSWORD", error.getMessage());
    }

    @Test
    void toStringHidesThePassword() {
        String text = new DatabaseConfig("jdbc:postgresql://localhost/x", "trader", "secret").toString();

        assertFalse(text.contains("secret"));
        assertTrue(text.contains("****"));
    }
}
