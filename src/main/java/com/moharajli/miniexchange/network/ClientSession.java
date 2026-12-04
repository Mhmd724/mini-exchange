package com.moharajli.miniexchange.network;

import com.moharajli.miniexchange.common.Validation;

import java.io.PrintWriter;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

public final class ClientSession {

    private final PrintWriter out;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile boolean closed;

    public ClientSession(PrintWriter out) {
        Validation.requireNotNull(out, "Output");
        this.out = out;
    }

    public void send(List<String> lines) {
        lock.lock();
        try {
            for (String line : lines) {
                out.print(line + "\n");
            }
            out.flush();
        } finally {
            lock.unlock();
        }
    }

    /** Sends a last line, then closes the connection: the trader's thread stops waiting in readLine(). */
    public void close(String farewell) {
        lock.lock();
        try {
            closed = true;
            out.print(farewell + "\n");
            out.flush();
            out.close();                                         // closing the socket's stream closes the socket
        } finally {
            lock.unlock();
        }
    }

    /** True once the server closed this connection on purpose. */
    public boolean isClosed() {
        return closed;
    }
}
