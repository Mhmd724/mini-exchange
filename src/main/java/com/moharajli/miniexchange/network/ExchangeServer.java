package com.moharajli.miniexchange.network;

import com.moharajli.miniexchange.common.IdGenerator;
import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.domain.OwnerId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class ExchangeServer implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(ExchangeServer.class);
    private static final String FAREWELL = "SERVER SHUTTING DOWN";
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(2);

    private final ServerSocket serverSocket;
    private final ExecutorService clients = Executors.newCachedThreadPool();
    private final IdGenerator ownerIds;
    private final CommandParser parser;
    private final CommandExecutor executor;
    private final SessionRegistry sessions;

    public ExchangeServer(int port, CommandParser parser, CommandExecutor executor,
                          SessionRegistry sessions, IdGenerator ownerIds) throws IOException {
        Validation.requireNotNull(parser, "Command parser");
        Validation.requireNotNull(executor, "Command executor");
        Validation.requireNotNull(sessions, "Session registry");
        Validation.requireNotNull(ownerIds, "Owner id generator");
        this.parser = parser;
        this.executor = executor;
        this.sessions = sessions;
        this.ownerIds = ownerIds;
        this.serverSocket = new ServerSocket(port);
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public void serve() {
        while (!serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                OwnerId owner = new OwnerId(ownerIds.next());
                clients.submit(new ClientHandler(client, owner, parser, executor, sessions));
            } catch (IOException e) {
                if (!serverSocket.isClosed()) {
                    LOG.warn("Accept failed: {}", e.getMessage());
                }
            }
        }
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();                                    // 1. no new traders
        sessions.closeAll(FAREWELL);                             // 2. tell everyone, close their connections
        clients.shutdown();                                      // no new handler tasks
        awaitHandlers();                                         // 3. let in-flight commands finish
    }

    private void awaitHandlers() {
        try {
            if (!clients.awaitTermination(CLOSE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                LOG.warn("Client handlers still running after {} s, stopping them", CLOSE_TIMEOUT.toSeconds());
                clients.shutdownNow();
            }
        } catch (InterruptedException e) {
            clients.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
