package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.domain.Order;
import com.moharajli.miniexchange.domain.OwnerId;
import com.moharajli.miniexchange.domain.Side;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderEventTest {

    @Test
    void acceptedRequiresAnOrderAndATime() {
        Order order = new Order(1, new OwnerId(1), Side.BUY, 100, 15000);

        assertThrows(IllegalArgumentException.class, () -> new OrderAccepted(null, Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> new OrderAccepted(order, null));
    }

    @Test
    void tradeExecutedRequiresATrade() {
        assertThrows(IllegalArgumentException.class, () -> new TradeExecuted(null));
    }

    @Test
    void cancelledRequiresAPositiveIdAndATime() {
        assertThrows(IllegalArgumentException.class, () -> new OrderCancelled(0, Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> new OrderCancelled(1, null));
    }
}
