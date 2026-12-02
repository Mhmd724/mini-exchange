package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.common.Validation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Runs once at startup, before trading begins: closes the orders the previous run left open
 * and tells where order and owner ids must continue.
 */
public final class JdbcOrderRecovery {

    private static final String CANCEL_OPEN_ORDERS = """
            UPDATE orders SET status = 'CANCELLED', updated_at = ?
            WHERE status IN ('OPEN', 'PARTIAL')
            """;

    private static final String LAST_ORDER_ID = "SELECT COALESCE(MAX(id), 0) FROM orders";
    private static final String LAST_OWNER_ID = "SELECT COALESCE(MAX(owner_id), 0) FROM orders";

    private final ConnectionFactory connections;

    public JdbcOrderRecovery(ConnectionFactory connections) {
        Validation.requireNotNull(connections, "Connection factory");
        this.connections = connections;
    }

    /** Returns how many orders were cancelled. */
    public int cancelOpenOrders(Instant now) throws SQLException {
        Validation.requireNotNull(now, "Now");
        try (Connection connection = connections.open();
             PreparedStatement statement = connection.prepareStatement(CANCEL_OPEN_ORDERS)) {
            statement.setObject(1, OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
            return statement.executeUpdate();
        }
    }

    public long lastOrderId() throws SQLException {
        return queryLong(LAST_ORDER_ID);
    }

    public long lastOwnerId() throws SQLException {
        return queryLong(LAST_OWNER_ID);
    }

    private long queryLong(String sql) throws SQLException {
        try (Connection connection = connections.open();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
