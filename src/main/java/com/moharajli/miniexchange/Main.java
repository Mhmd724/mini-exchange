package com.moharajli.miniexchange;

import com.moharajli.miniexchange.common.IdGenerator;
import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.engine.MatchingEngine;
import com.moharajli.miniexchange.network.CommandExecutor;
import com.moharajli.miniexchange.network.CommandParser;
import com.moharajli.miniexchange.network.ExchangeServer;
import com.moharajli.miniexchange.network.SessionRegistry;
import com.moharajli.miniexchange.persistence.ConnectionFactory;
import com.moharajli.miniexchange.persistence.DatabaseConfig;
import com.moharajli.miniexchange.persistence.JdbcTradeRepository;
import com.moharajli.miniexchange.persistence.Schema;
import com.moharajli.miniexchange.persistence.TradeWriter;

import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

public final class Main {

    private static final int PORT = 9000;
    private static final int QUEUE_CAPACITY = 10_000;
    private static final Duration INITIAL_BACKOFF = Duration.ofMillis(100);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(5);

    private Main() {
    }

    public static void main(String[] args) throws IOException, SQLException {
        DatabaseConfig db = DatabaseConfig.fromEnvironment(System.getenv());
        ConnectionFactory connections = () -> DriverManager.getConnection(db.url(), db.user(), db.password());
        Schema.create(connections);

        JdbcTradeRepository repository = new JdbcTradeRepository(connections);
        TradeWriter writer = new TradeWriter(repository, QUEUE_CAPACITY, INITIAL_BACKOFF, MAX_BACKOFF);
        writer.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            writer.close();
            repository.close();
        }, "shutdown"));

        SessionRegistry sessions = new SessionRegistry();
        MatchingEngine engine = new MatchingEngine(new OrderBook(), Clock.systemUTC());
        CommandExecutor executor = new CommandExecutor(engine, new IdGenerator(), sessions, writer);

        try (ExchangeServer server = new ExchangeServer(PORT, new CommandParser(), executor, sessions)) {
            System.out.println("MiniExchange listening on port " + server.port());
            server.serve();
        }
    }
}
