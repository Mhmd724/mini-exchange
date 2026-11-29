package com.moharajli.miniexchange.network;

import com.moharajli.miniexchange.common.IdGenerator;
import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.domain.Side;
import com.moharajli.miniexchange.domain.Trade;
import com.moharajli.miniexchange.engine.MatchingEngine;
import com.moharajli.miniexchange.domain.OwnerId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommandExecutorTest {

    private CommandExecutor executor;
    private final List<String> notifications = new ArrayList<>();
    private final List<Trade> recorded = new ArrayList<>();

    @BeforeEach
    void setUp() {
        MatchingEngine engine = new MatchingEngine(new OrderBook(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        executor = new CommandExecutor(engine, new IdGenerator(),
                (owner, line) -> notifications.add(owner.value() + " " + line), recorded::addAll);
    }

    @Test
    void placeIsAcceptedWithNewId() {
        assertEquals(List.of("ACCEPTED 1"), executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1)));
    }

    @Test
    void placeReportsTrades() {
        executor.execute(new PlaceOrder(Side.SELL, 100, 15000), new OwnerId(1));

        List<String> replies = executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1));

        assertEquals(List.of("ACCEPTED 2", "TRADE 2 1 100 15000"), replies);
    }

    @Test
    void placeRecordsItsTrades() {
        executor.execute(new PlaceOrder(Side.SELL, 100, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(2));

        assertEquals(1, recorded.size());
        assertEquals(2, recorded.get(0).buy().orderId());
        assertEquals(1, recorded.get(0).sell().orderId());
    }

    @Test
    void cancelKnownOrder() {
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1));

        assertEquals(List.of("CANCELLED 1"), executor.execute(new CancelOrder(1), new OwnerId(1)));
    }

    @Test
    void cancelUnknownOrder() {
        assertEquals(List.of("UNKNOWN 99"), executor.execute(new CancelOrder(99), new OwnerId(1)));
    }

    @Test
    void showEmptyBook() {
        assertEquals(List.of("BOOK", "END"), executor.execute(new ShowBook(), new OwnerId(1)));
    }

    @Test
    void showBookAsLadder() {
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 50, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 80, 14900), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.SELL, 50, 15100), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.SELL, 30, 15200), new OwnerId(1));

        assertEquals(List.of(
                "BOOK",
                "ASK 30@15200",
                "ASK 50@15100",
                "BID 150@15000",
                "BID 80@14900",
                "END"), executor.execute(new ShowBook(), new OwnerId(1)));
    }

    @Test
    void cancelByOtherOwnerIsUnknown() {
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1));

        assertEquals(List.of("UNKNOWN 1"), executor.execute(new CancelOrder(1), new OwnerId(2)));
    }

    @Test
    void tradeNotifiesRestingOwner() {
        executor.execute(new PlaceOrder(Side.SELL, 100, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(2));

        assertEquals(List.of("1 TRADE 2 1 100 15000"), notifications);
    }

    @Test
    void selfTradeIsNotNotified() {
        executor.execute(new PlaceOrder(Side.SELL, 100, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 100, 15000), new OwnerId(1));

        assertEquals(List.of(), notifications);
    }

    @Test
    void ordersListsOnlyMyOpenOrdersWithRemainingQuantity() {
        executor.execute(new PlaceOrder(Side.SELL, 30, 15000), new OwnerId(1));
        executor.execute(new PlaceOrder(Side.BUY, 50, 14900), new OwnerId(2));
        executor.execute(new PlaceOrder(Side.BUY, 10, 15000), new OwnerId(2));

        assertEquals(List.of("ORDERS", "ORDER 1 SELL 20@15000", "END"),
                executor.execute(new ListOrders(), new OwnerId(1)));
    }

    @Test
    void helpListsEveryCommand() {
        assertEquals(List.of("HELP", "BUY <quantity> <price>", "SELL <quantity> <price>",
                        "CANCEL <orderId>", "BOOK", "ORDERS", "HELP", "END"),
                executor.execute(new Help(), new OwnerId(1)));
    }
}
