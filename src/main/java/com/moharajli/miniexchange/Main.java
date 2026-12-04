package com.moharajli.miniexchange;

import com.moharajli.miniexchange.persistence.ConnectionFactory;
import com.moharajli.miniexchange.persistence.DatabaseConfig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class Main {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);
    private static final int PORT = 9000;

    private Main() {
    }

    public static void main(String[] args) throws IOException, SQLException {
        DatabaseConfig db = DatabaseConfig.fromEnvironment(System.getenv());
        ConnectionFactory connections = () -> DriverManager.getConnection(db.url(), db.user(), db.password());

        Exchange exchange = Exchange.start(connections, PORT);
        Runtime.getRuntime().addShutdownHook(new Thread(exchange::close, "shutdown"));

        LOG.info("MiniExchange listening on port {}", exchange.port());
        exchange.serve();
    }
}
