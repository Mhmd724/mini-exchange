package com.moharajli.miniexchange;

import com.moharajli.miniexchange.common.IdGenerator;
import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.engine.MatchingEngine;
import com.moharajli.miniexchange.network.CommandExecutor;
import com.moharajli.miniexchange.network.CommandParser;
import com.moharajli.miniexchange.network.ExchangeServer;
import com.moharajli.miniexchange.network.SessionRegistry;
import com.moharajli.miniexchange.persistence.ConnectionFactory;
import com.moharajli.miniexchange.persistence.EventWriter;
import com.moharajli.miniexchange.persistence.JdbcEventRepository;
import com.moharajli.miniexchange.persistence.JdbcOrderRecovery;
import com.moharajli.miniexchange.persistence.Schema;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

/**
 * Builds and owns the whole running system: database writer, engine and TCP server.
 * Used by Main in production and by the end-to-end test, so both run the same wiring.
 */
public final class Exchange implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(Exchange.class);
    private static final int QUEUE_CAPACITY = 10_000;
    private static final Duration INITIAL_BACKOFF = Duration.ofMillis(100);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(5);

    private final JdbcEventRepository repository;
    private final EventWriter writer;
    private final ExchangeServer server;

    private Exchange(JdbcEventRepository repository, EventWriter writer, ExchangeServer server) {
        this.repository = repository;
        this.writer = writer;
        this.server = server;
    }

    public static Exchange start(ConnectionFactory connections, int port) throws IOException, SQLException {
        Schema.create(connections);
        Clock clock = Clock.systemUTC();

        JdbcOrderRecovery recovery = new JdbcOrderRecovery(connections);    // before the writer starts: nothing else writes yet
        int cancelled = recovery.cancelOpenOrders(clock.instant());
        if (cancelled > 0) {
            LOG.warn("Cancelled {} order(s) left open by the previous run", cancelled);
        }
        IdGenerator orderIds = new IdGenerator(recovery.lastOrderId());
        IdGenerator ownerIds = new IdGenerator(recovery.lastOwnerId());

        JdbcEventRepository repository = new JdbcEventRepository(connections);
        EventWriter writer = new EventWriter(repository, QUEUE_CAPACITY, INITIAL_BACKOFF, MAX_BACKOFF);
        writer.start();

        SessionRegistry sessions = new SessionRegistry();
        MatchingEngine engine = new MatchingEngine(new OrderBook(), clock, writer);
        CommandExecutor executor = new CommandExecutor(engine, orderIds, sessions);
        try {
            ExchangeServer server = new ExchangeServer(port, new CommandParser(), executor, sessions, ownerIds);
            return new Exchange(repository, writer, server);
        } catch (IOException e) {
            writer.close();
            repository.close();
            throw e;
        }
    }

    public int port() {
        return server.port();
    }

    public void serve() {
        server.serve();
    }

    @Override
    public void close() {
        LOG.info("Shutting down");
        try {
            server.close();
        } catch (IOException e) {
            LOG.warn("Could not close the server: {}", e.getMessage());
        }
        writer.close();
        repository.close();
        LOG.info("Stopped");
    }
}
