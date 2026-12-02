package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.domain.Order;
import com.moharajli.miniexchange.domain.OwnerId;
import com.moharajli.miniexchange.domain.Side;
import com.moharajli.miniexchange.domain.Trade;
import com.moharajli.miniexchange.domain.TradeSide;
import com.moharajli.miniexchange.engine.OrderAccepted;
import com.moharajli.miniexchange.engine.OrderCancelled;
import com.moharajli.miniexchange.engine.TradeExecuted;

import org.junit.jupiter.api.AfterEach;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class JdbcEventRepositoryTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");
    private static final OwnerId SELLER = new OwnerId(7);
    private static final OwnerId BUYER = new OwnerId(9);

    private JdbcEventRepository repository;

    @BeforeAll
    static void createSchema() throws IOException, SQLException {
        Schema.create(JdbcEventRepositoryTest::connectToContainer);
    }

    @BeforeEach
    void setUp() throws SQLException {
        execute("TRUNCATE trades, orders RESTART IDENTITY");
        repository = new JdbcEventRepository(JdbcEventRepositoryTest::connectToContainer);
    }

    @AfterEach
    void tearDown() {
        repository.close();
    }

    @Test
    void acceptedOrderIsInsertedAsOpen() throws SQLException {
        repository.save(new OrderAccepted(new Order(1, SELLER, Side.SELL, 100, 15000), AT));

        assertEquals("1 7 SELL 15000 100 100 OPEN", orderRow(1));
    }

    @Test
    void tradeIsSavedAndFillsBothOrders() throws SQLException {
        repository.save(new OrderAccepted(new Order(1, SELLER, Side.SELL, 100, 15000), AT));
        repository.save(new OrderAccepted(new Order(2, BUYER, Side.BUY, 60, 15000), AT));

        repository.save(new TradeExecuted(trade(2, 1, 60)));

        assertEquals(1, countRows("trades"));
        assertEquals("1 7 SELL 15000 100 40 PARTIAL", orderRow(1));
        assertEquals("2 9 BUY 15000 60 0 FILLED", orderRow(2));
    }

    @Test
    void cancelledOrderKeepsItsRemainingQuantity() throws SQLException {
        repository.save(new OrderAccepted(new Order(1, SELLER, Side.SELL, 100, 15000), AT));

        repository.save(new OrderCancelled(1, AT));

        assertEquals("1 7 SELL 15000 100 100 CANCELLED", orderRow(1));
    }

    @Test
    void tradeIsAllOrNothing() throws SQLException {
        repository.save(new OrderAccepted(new Order(1, SELLER, Side.SELL, 100, 15000), AT));

        RepositoryException error = assertThrows(RepositoryException.class,
                () -> repository.save(new TradeExecuted(trade(2, 1, 60))));

        assertFalse(error.retryable());
        assertEquals(0, countRows("trades"));
        assertEquals("1 7 SELL 15000 100 100 OPEN", orderRow(1));
    }

    @Test
    void cancellingAnUnknownOrderIsRejected() {
        RepositoryException error = assertThrows(RepositoryException.class,
                () -> repository.save(new OrderCancelled(99, AT)));

        assertFalse(error.retryable());
    }

    @Test
    void databaseRefusesATradeForAnUnknownOrder() {
        SQLException error = assertThrows(SQLException.class, () -> execute("""
                INSERT INTO trades (buy_order_id, sell_order_id, buy_owner_id, sell_owner_id, quantity, price, executed_at)
                VALUES (1, 2, 9, 7, 60, 15000, now())
                """));

        assertEquals("23503", error.getSQLState());          // 23503 = foreign key violation
    }

    @Test
    void databaseRefusesATradeWithTheWrongOwner() {
        repository.save(new OrderAccepted(new Order(1, SELLER, Side.SELL, 100, 15000), AT));
        repository.save(new OrderAccepted(new Order(2, BUYER, Side.BUY, 60, 15000), AT));

        SQLException error = assertThrows(SQLException.class, () -> execute("""
                INSERT INTO trades (buy_order_id, sell_order_id, buy_owner_id, sell_owner_id, quantity, price, executed_at)
                VALUES (2, 1, 99, 7, 60, 15000, now())
                """));                                     // order 2 belongs to owner 9, not 99

        assertEquals("23503", error.getSQLState());
    }

    private static Trade trade(long buyOrderId, long sellOrderId, long quantity) {
        return new Trade(new TradeSide(buyOrderId, BUYER), new TradeSide(sellOrderId, SELLER), quantity, 15000, AT);
    }

    private static String orderRow(long id) throws SQLException {
        try (Connection connection = connectToContainer();
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("""
                     SELECT id, owner_id, side, price, original_quantity, remaining_quantity, status
                     FROM orders WHERE id = """ + id)) {
            row.next();
            return row.getLong("id") + " " + row.getLong("owner_id") + " " + row.getString("side") + " "
                    + row.getLong("price") + " " + row.getLong("original_quantity") + " "
                    + row.getLong("remaining_quantity") + " " + row.getString("status");
        }
    }

    private static long countRows(String table) throws SQLException {
        try (Connection connection = connectToContainer();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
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
