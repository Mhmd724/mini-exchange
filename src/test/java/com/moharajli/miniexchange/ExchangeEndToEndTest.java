package com.moharajli.miniexchange;

import com.moharajli.miniexchange.network.TestClient;
import com.moharajli.miniexchange.persistence.Schema;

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
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class ExchangeEndToEndTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private Exchange exchange;
    private Thread serverThread;

    @BeforeAll
    static void createSchema() throws IOException, SQLException {
        Schema.create(ExchangeEndToEndTest::connectToContainer);
    }

    @BeforeEach
    void cleanTablesAndStart() throws IOException, SQLException {
        try (Connection connection = connectToContainer(); Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE trades, orders RESTART IDENTITY");     // before start: start reads the last ids
        }
        startExchange();
    }

    @AfterEach
    void stopExchange() throws InterruptedException {
        exchange.close();
        serverThread.join(2000);
    }

    @Test
    void tradeOverTcpIsSavedAndRemainderIsListed() throws Exception {
        try (TestClient seller = new TestClient(exchange.port());
             TestClient buyer = new TestClient(exchange.port())) {
            seller.send("SELL 100 15000");
            assertEquals("ACCEPTED 1", seller.read());

            buyer.send("BUY 60 15000");
            assertEquals("ACCEPTED 2", buyer.read());
            assertEquals("TRADE 2 1 60 15000", buyer.read());
            assertEquals("TRADE 2 1 60 15000", seller.read());

            waitForRows("trades", 1);
            try (Connection connection = connectToContainer();
                 Statement statement = connection.createStatement();
                 ResultSet row = statement.executeQuery("SELECT * FROM trades")) {
                assertTrue(row.next());
                assertEquals(2, row.getLong("buy_order_id"));
                assertEquals(1, row.getLong("sell_order_id"));
                assertEquals(60, row.getLong("quantity"));
                assertEquals(15000, row.getLong("price"));
            }
            assertEquals("40 PARTIAL", orderRow(1));
            assertEquals("0 FILLED", orderRow(2));

            seller.send("ORDERS");
            assertEquals("ORDERS", seller.read());
            assertEquals("ORDER 1 SELL 40@15000", seller.read());
            assertEquals("END", seller.read());
        }
    }

    @Test
    void restartCancelsOpenOrdersAndContinuesIds() throws Exception {
        try (TestClient seller = new TestClient(exchange.port())) {
            seller.send("SELL 100 15000");
            assertEquals("ACCEPTED 1", seller.read());
        }

        restart();

        assertEquals("100 CANCELLED", orderRow(1));
        try (TestClient buyer = new TestClient(exchange.port())) {
            buyer.send("BUY 10 15000");
            assertEquals("ACCEPTED 2", buyer.read());       // id continues; no TRADE: the old SELL is gone
        }
        waitForRows("orders", 2);
        assertEquals(2, ownerOf(2));                        // the first run's only client was owner 1
    }

    private void startExchange() throws IOException, SQLException {
        exchange = Exchange.start(ExchangeEndToEndTest::connectToContainer, 0);
        serverThread = new Thread(exchange::serve, "test-server");
        serverThread.start();
    }

    private void restart() throws IOException, SQLException, InterruptedException {
        stopExchange();                                     // close() lets the writer save what is queued
        startExchange();
    }

    private static void waitForRows(String table, long expected) throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (countRows(table) < expected) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError(table + " rows not saved within 5 seconds");
            }
            Thread.sleep(20);
        }
    }

    private static long countRows(String table) throws SQLException {
        return queryLong("SELECT count(*) FROM " + table);
    }

    private static long ownerOf(long orderId) throws SQLException {
        return queryLong("SELECT owner_id FROM orders WHERE id = " + orderId);
    }

    private static long queryLong(String sql) throws SQLException {
        try (Connection connection = connectToContainer();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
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

    private static Connection connectToContainer() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
