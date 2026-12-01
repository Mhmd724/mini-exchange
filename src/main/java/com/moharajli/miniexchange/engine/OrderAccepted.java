package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.domain.Order;

import java.time.Instant;

public record OrderAccepted(Order order, Instant at) implements OrderEvent {

    public OrderAccepted {
        Validation.requireNotNull(order, "Order");
        Validation.requireNotNull(at, "Accepted at");
    }
}
