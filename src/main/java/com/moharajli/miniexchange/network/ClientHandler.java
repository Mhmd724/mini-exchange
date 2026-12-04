package com.moharajli.miniexchange.network;

import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.domain.OwnerId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class ClientHandler implements Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(ClientHandler.class);

    private final Socket socket;
    private final OwnerId ownerId;
    private final CommandParser parser;
    private final CommandExecutor executor;
    private final SessionRegistry sessions;

    public ClientHandler(Socket socket, OwnerId ownerId, CommandParser parser,
                         CommandExecutor executor, SessionRegistry sessions) {
        Validation.requireNotNull(socket, "Socket");
        Validation.requireNotNull(ownerId, "Owner id");
        Validation.requireNotNull(parser, "Command parser");
        Validation.requireNotNull(executor, "Command executor");
        Validation.requireNotNull(sessions, "Session registry");
        this.socket = socket;
        this.ownerId = ownerId;
        this.parser = parser;
        this.executor = executor;
        this.sessions = sessions;
    }

    @Override
    public void run() {
        try (socket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))) {

            ClientSession session = new ClientSession(out);
            sessions.register(ownerId, session);
            try {
                serve(in, session);
            } catch (IOException e) {
                if (!session.isClosed()) {
                    throw e;                                     // a real error: logged below
                }                                                // closed on purpose by the server: nothing to log
            } finally {
                sessions.unregister(ownerId);
            }
        } catch (IOException e) {
            LOG.info("Connection error for owner {}: {}", ownerId.value(), e.getMessage());
        }
    }

    private void serve(BufferedReader in, ClientSession session) throws IOException {
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            try {
                Command command = parser.parse(line);
                session.send(executor.execute(command, ownerId));
                if (command instanceof Quit) {
                    return;                                      // the trader said goodbye: end this connection
                }
            } catch (IllegalArgumentException e) {
                session.send(List.of("ERROR " + e.getMessage()));
            }
        }
    }
}
