package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.domain.Trade;
import com.moharajli.miniexchange.domain.TradeSide;
import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.domain.BookDepth;
import com.moharajli.miniexchange.domain.Order;
import com.moharajli.miniexchange.domain.OwnerId;
import com.moharajli.miniexchange.domain.Side;
import com.moharajli.miniexchange.common.Validation;

import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;


public class MatchingEngine {
    private final OrderBook book;
    private final Clock clock;
    private final EventRecorder recorder;
    private final ReentrantLock lock = new ReentrantLock();

    public MatchingEngine(OrderBook book, Clock clock, EventRecorder recorder) {
        Validation.requireNotNull(book, "Order Book");
        Validation.requireNotNull(clock, "Clock");
        Validation.requireNotNull(recorder, "Event recorder");
        this.book = book;
        this.clock = clock;
        this.recorder = recorder;
    }

    public List<Trade> submit(Order incoming) {
        return withLock(() -> {
            Instant now = clock.instant();                          // one time for the order and its trades
            List<Trade> trades = match(incoming, now);
            recorder.record(eventsOf(incoming, trades, now));       // inside the lock: queue order = engine order
            return trades;
        });
    }

    public Optional<Order> cancel(long id, OwnerId ownerId) {
        return withLock(() -> {
            Optional<Order> cancelled = book.cancel(id, ownerId);   // the book owns its data; the engine only routes
            cancelled.ifPresent(order -> recorder.record(List.of(new OrderCancelled(order.id(), clock.instant()))));
            return cancelled;
        });
    }

    public BookDepth depth() {
        return withLock(book::depth);
    }

    public List<Order> ordersOf(OwnerId ownerId) {
        return withLock(() -> book.ordersOf(ownerId));
    }

    private Optional<Order> bestOpposite(Side side) {
        return switch (side) {
            case BUY -> book.bestAsk();
            case SELL -> book.bestBid();
        };
    }

    private boolean crosses(Order incoming, Order resting) {
        return switch (incoming.side()) {
            case BUY -> incoming.price() >= resting.price();
            case SELL -> incoming.price() <= resting.price();
        };
    }

    private void fillBestOpposite(Side side, long quantity) {
        switch (side) {
            case BUY -> book.fillBestAsk(quantity);
            case SELL -> book.fillBestBid(quantity);
        }
    }

    private Trade createTrade(Order incoming, Order resting, long quantity, Instant now) {
        Order buyer = incoming.side() == Side.BUY ? incoming : resting;
        Order seller = incoming.side() == Side.SELL ? incoming : resting;

        return new Trade(TradeSide.of(buyer), TradeSide.of(seller), quantity, resting.price(), now);
    }

    private List<Trade> match(Order incoming, Instant now) {
        long remaining = incoming.quantity();
        List<Trade> trades = new ArrayList<>();

        while (remaining > 0) {
            Optional<Order> resting = bestOpposite(incoming.side());
            if (resting.isEmpty() || !crosses(incoming, resting.get())) {
                break ;
            }

            long quantity = Math.min(remaining, resting.get().quantity());      // never more than either side has left
            trades.add(createTrade(incoming, resting.get(), quantity, now));
            fillBestOpposite(incoming.side(), quantity);
            remaining -= quantity;
        }

        if (remaining > 0) {
            book.add(incoming.withQuantity(remaining));      // the leftover rests
        }
        return trades;
    }

    private static List<OrderEvent> eventsOf(Order incoming, List<Trade> trades, Instant now) {
        List<OrderEvent> events = new ArrayList<>();
        events.add(new OrderAccepted(incoming, now));       // always before its trades
        for (Trade trade : trades) {
            events.add(new TradeExecuted(trade));
        }
        return events;
    }

    private <T> T withLock(Supplier<T> action) {
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }
}
