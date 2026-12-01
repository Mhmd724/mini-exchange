package com.moharajli.miniexchange;

import com.moharajli.miniexchange.network.TestClient;

import org.junit.jupiter.api.AfterEach;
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

    @BeforeEach
    void startExchange() throws IOException, SQLException {
        exchange = Exchange.start(ExchangeEndToEndTest::connectToContainer, 0);
        try (Connection connection = connectToContainer(); Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE trades RESTART IDENTITY");
        }
        serverThread = new Thread(exchange::serve, "test-server");
        serverThread.start();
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

            waitForTradeRows(1);
            try (Connection connection = connectToContainer();
                 Statement statement = connection.createStatement();
                 ResultSet row = statement.executeQuery("SELECT * FROM trades")) {
                assertTrue(row.next());
                assertEquals(2, row.getLong("buy_order_id"));
                assertEquals(1, row.getLong("sell_order_id"));
                assertEquals(60, row.getLong("quantity"));
                assertEquals(15000, row.getLong("price"));
            }

            seller.send("ORDERS");
            assertEquals("ORDERS", seller.read());
            assertEquals("ORDER 1 SELL 40@15000", seller.read());
            assertEquals("END", seller.read());
        }
    }

    private static void waitForTradeRows(long expected) throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (countTrades() < expected) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("trade not saved within 5 seconds");
            }
            Thread.sleep(20);
        }
    }

    private static long countTrades() throws SQLException {
        try (Connection connection = connectToContainer();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM trades")) {
            result.next();
            return result.getLong(1);
        }
    }

    private static Connection connectToContainer() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
