package com.moharajli.miniexchange.persistence;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers
class JdbcOrderRecoveryTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private static final Instant RESTART = Instant.parse("2026-12-02T09:00:00Z");

    private final JdbcOrderRecovery recovery = new JdbcOrderRecovery(JdbcOrderRecoveryTest::connectToContainer);

    @BeforeAll
    static void createSchema() throws IOException, SQLException {
        Schema.create(JdbcOrderRecoveryTest::connectToContainer);
    }

    @BeforeEach
    void cleanTables() throws SQLException {
        execute("TRUNCATE trades, orders RESTART IDENTITY");
    }

    @Test
    void cancelsOnlyOpenAndPartialOrders() throws SQLException {
        insertOrder(1, 1, 100, "OPEN");
        insertOrder(2, 1, 40, "PARTIAL");
        insertOrder(3, 2, 0, "FILLED");
        insertOrder(4, 2, 70, "CANCELLED");

        int cancelled = recovery.cancelOpenOrders(RESTART);

        assertEquals(2, cancelled);
        assertEquals("100 CANCELLED", orderRow(1));
        assertEquals("40 CANCELLED", orderRow(2));
        assertEquals("0 FILLED", orderRow(3));
        assertEquals("70 CANCELLED", orderRow(4));
    }

    @Test
    void emptyTableMeansIdsStartFromZero() throws SQLException {
        assertEquals(0, recovery.lastOrderId());
        assertEquals(0, recovery.lastOwnerId());
    }

    @Test
    void lastIdsAreTheHighestSaved() throws SQLException {
        insertOrder(5, 2, 100, "OPEN");
        insertOrder(9, 1, 100, "OPEN");
        insertOrder(7, 3, 100, "OPEN");

        assertEquals(9, recovery.lastOrderId());
        assertEquals(3, recovery.lastOwnerId());
    }

    private static void insertOrder(long id, long ownerId, long remaining, String status) throws SQLException {
        execute("INSERT INTO orders VALUES (" + id + ", " + ownerId + ", 'SELL', 15000, 100, " + remaining
                + ", '" + status + "', now(), now())");
    }

    private static String orderRow(long id) throws SQLException {
        try (Connection connection = connectToContainer();
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery(
                     "SELECT remaining_quantity, status FROM orders WHERE id = " + id)) {
            row.next();
            return row.getLong("remaining_quantity") + " " + row.getString("status");
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = connectToContainer(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static Connection connectToContainer() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
