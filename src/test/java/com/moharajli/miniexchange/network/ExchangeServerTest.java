package com.moharajli.miniexchange.network;

import com.moharajli.miniexchange.common.IdGenerator;
import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.engine.MatchingEngine;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ExchangeServerTest {

    private ExchangeServer server;
    private Thread serverThread;

    @BeforeEach
    void startServer() throws IOException {
        MatchingEngine engine = new MatchingEngine(new OrderBook(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), events -> { });
        SessionRegistry sessions = new SessionRegistry();
        CommandExecutor executor = new CommandExecutor(engine, new IdGenerator(), sessions);
        server = new ExchangeServer(0, new CommandParser(), executor, sessions, new IdGenerator());
        serverThread = new Thread(server::serve);
        serverThread.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
        serverThread.join(2000);
    }

    @Test
    void quitSaysByeAndClosesTheConnection() throws IOException {
        try (TestClient client = new TestClient(server.port())) {
            client.send("QUIT");

            assertEquals("BYE", client.read());
            assertNull(client.read());                           // null = the server closed the connection
        }
    }

    @Test
    void closeTellsConnectedTradersAndDisconnectsThem() throws IOException {
        try (TestClient client = new TestClient(server.port())) {
            client.send("ORDERS");                               // one round trip: the trader is now registered
            assertEquals("ORDERS", client.read());
            assertEquals("END", client.read());

            server.close();

            assertEquals("SERVER SHUTTING DOWN", client.read());
            assertNull(client.read());
        }
    }

    @Test
    void placesOrderOverTcp() throws IOException {
        try (TestClient client = new TestClient(server.port())) {
            client.send("BUY 100 15000");

            assertEquals("ACCEPTED 1", client.read());
        }
    }

    @Test
    void invalidCommandGetsError() throws IOException {
        try (TestClient client = new TestClient(server.port())) {
            client.send("HELLO");

            assertEquals("ERROR unknown command: HELLO", client.read());
        }
    }

    @Test
    void twoClientsTrade() throws IOException {
        try (TestClient seller = new TestClient(server.port());
                TestClient buyer = new TestClient(server.port())) {
            seller.send("SELL 100 15000");
            assertEquals("ACCEPTED 1", seller.read());

            buyer.send("BUY 100 15000");

            assertEquals("ACCEPTED 2", buyer.read());
            assertEquals("TRADE 2 1 100 15000", buyer.read());
        }
    }

    @Test
    void otherClientCannotCancel() throws IOException {
        try (TestClient owner = new TestClient(server.port());
             TestClient other = new TestClient(server.port())) {
            owner.send("SELL 100 15000");
            assertEquals("ACCEPTED 1", owner.read());

            other.send("CANCEL 1");
            assertEquals("UNKNOWN 1", other.read());

            owner.send("CANCEL 1");
            assertEquals("CANCELLED 1", owner.read());
        }
    }

    @Test
    void bothSidesReceiveTheTrade() throws IOException {
        try (TestClient seller = new TestClient(server.port());
             TestClient buyer = new TestClient(server.port())) {
            seller.send("SELL 100 15000");
            assertEquals("ACCEPTED 1", seller.read());

            buyer.send("BUY 100 15000");
            assertEquals("ACCEPTED 2", buyer.read());
            assertEquals("TRADE 2 1 100 15000", buyer.read());

            assertEquals("TRADE 2 1 100 15000", seller.read());
        }
    }
}
