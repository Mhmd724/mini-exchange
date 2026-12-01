package com.moharajli.miniexchange.common;

import java.util.concurrent.atomic.AtomicLong;

public final class IdGenerator {

    private final AtomicLong last;

    public IdGenerator() {
        this(0);
    }

    public IdGenerator(long lastUsed) {
        Validation.requireTrue(lastUsed >= 0, "Last used id must not be negative: " + lastUsed);
        this.last = new AtomicLong(lastUsed);
    }

    public long next() {
        return last.incrementAndGet();
    }
}
