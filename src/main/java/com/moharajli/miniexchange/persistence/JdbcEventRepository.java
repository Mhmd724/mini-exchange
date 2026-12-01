package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.domain.Order;
import com.moharajli.miniexchange.domain.Trade;
import com.moharajli.miniexchange.engine.OrderAccepted;
import com.moharajli.miniexchange.engine.OrderCancelled;
import com.moharajli.miniexchange.engine.OrderEvent;
import com.moharajli.miniexchange.engine.TradeExecuted;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Saves each event in its own transaction: all of its SQL statements succeed together, or none do.
 * Used by a single writer thread only (one connection, not thread-safe).
 */
public final class JdbcEventRepository implements EventRepository, AutoCloseable {

    private static final String INSERT_ORDER = """
            INSERT INTO orders (id, owner_id, side, price, original_quantity, remaining_quantity,
                                status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)
            """;

    private static final String INSERT_TRADE = """
            INSERT INTO trades (buy_order_id, sell_order_id, buy_owner_id, sell_owner_id,
                                quantity, price, executed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    // Never goes negative: the engine sets a trade's quantity to min(both orders' leftovers), and
    // this table has received every earlier fill in the same order. If it ever would (a double save
    // or a bug), the CHECK on remaining_quantity refuses it and the whole transaction rolls back.
    private static final String FILL_ORDER = """
            UPDATE orders
            SET remaining_quantity = remaining_quantity - ?,
                status = CASE WHEN remaining_quantity - ? = 0 THEN 'FILLED' ELSE 'PARTIAL' END,
                updated_at = ?
            WHERE id = ?
            """;

    private static final String CANCEL_ORDER = """
            UPDATE orders SET status = 'CANCELLED', updated_at = ? WHERE id = ?
            """;

    private final ConnectionFactory connections;
    private Connection connection;

    public JdbcEventRepository(ConnectionFactory connections) {
        Validation.requireNotNull(connections, "Connection factory");
        this.connections = connections;
    }

    @Override
    public void save(OrderEvent event) {
        Validation.requireNotNull(event, "Event");
        try {
            Connection current = connection();
            try {
                apply(current, event);
                current.commit();
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(current, e);
                throw e;
            }
        } catch (SQLException e) {
            boolean retryable = isRetryable(e);
            if (retryable) {
                close();
            }
            throw new RepositoryException("could not save " + event + ": " + e.getMessage(), e, retryable);
        }
    }

    @Override
    public void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // already broken; nothing more to do
            }
            connection = null;
        }
    }

    private void apply(Connection current, OrderEvent event) throws SQLException {
        switch (event) {
            case OrderAccepted accepted -> insertOrder(current, accepted.order(), accepted.at());
            case TradeExecuted executed -> saveTrade(current, executed.trade());
            case OrderCancelled cancelled -> cancelOrder(current, cancelled.orderId(), cancelled.at());
        }
    }

    private void insertOrder(Connection current, Order order, Instant at) throws SQLException {
        try (PreparedStatement statement = current.prepareStatement(INSERT_ORDER)) {
            statement.setLong(1, order.id());
            statement.setLong(2, order.ownerId().value());
            statement.setString(3, order.side().name());
            statement.setLong(4, order.price());
            statement.setLong(5, order.quantity());
            statement.setLong(6, order.quantity());
            statement.setObject(7, timestamp(at));
            statement.setObject(8, timestamp(at));
            statement.executeUpdate();
        }
    }

    private void saveTrade(Connection current, Trade trade) throws SQLException {
        try (PreparedStatement statement = current.prepareStatement(INSERT_TRADE)) {
            statement.setLong(1, trade.buy().orderId());
            statement.setLong(2, trade.sell().orderId());
            statement.setLong(3, trade.buy().owner().value());
            statement.setLong(4, trade.sell().owner().value());
            statement.setLong(5, trade.quantity());
            statement.setLong(6, trade.price());
            statement.setObject(7, timestamp(trade.executedAt()));
            statement.executeUpdate();
        }
        fillOrder(current, trade.buy().orderId(), trade);
        fillOrder(current, trade.sell().orderId(), trade);
    }

    private void fillOrder(Connection current, long orderId, Trade trade) throws SQLException {
        try (PreparedStatement statement = current.prepareStatement(FILL_ORDER)) {
            statement.setLong(1, trade.quantity());
            statement.setLong(2, trade.quantity());
            statement.setObject(3, timestamp(trade.executedAt()));
            statement.setLong(4, orderId);
            requireOneRow(statement.executeUpdate(), "order " + orderId);
        }
    }

    private void cancelOrder(Connection current, long orderId, Instant at) throws SQLException {
        try (PreparedStatement statement = current.prepareStatement(CANCEL_ORDER)) {
            statement.setObject(1, timestamp(at));
            statement.setLong(2, orderId);
            requireOneRow(statement.executeUpdate(), "order " + orderId);
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null) {
            connection = connections.open();
            connection.setAutoCommit(false);
        }
        return connection;
    }

    private static void requireOneRow(int rows, String what) {
        if (rows != 1) {
            throw new RepositoryException(what + " not found", null, false);
        }
    }

    private static void rollbackQuietly(Connection current, Exception cause) {
        try {
            current.rollback();
        } catch (SQLException rollbackFailure) {
            cause.addSuppressed(rollbackFailure);
        }
    }

    private static boolean isRetryable(SQLException e) {
        String state = e.getSQLState();
        boolean badData = state != null && (state.startsWith("22") || state.startsWith("23"));
        return !badData;
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
