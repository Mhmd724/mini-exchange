package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.common.Validation;

import java.time.Instant;

public record OrderCancelled(long orderId, Instant at) implements OrderEvent {

    public OrderCancelled {
        Validation.requirePositive(orderId, "Order id");
        Validation.requireNotNull(at, "Cancelled at");
    }
}
