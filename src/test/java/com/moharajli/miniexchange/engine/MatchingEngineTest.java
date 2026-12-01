package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.domain.OrderBook;
import com.moharajli.miniexchange.domain.Side;
import com.moharajli.miniexchange.domain.Order;
import com.moharajli.miniexchange.domain.Trade;
import com.moharajli.miniexchange.domain.OwnerId;
import com.moharajli.miniexchange.domain.TradeSide;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchingEngineTest {

    private static final Instant NOW = Instant.EPOCH;

    private final List<OrderEvent> recorded = new ArrayList<>();
    private OrderBook book;
    private MatchingEngine engine;

    @BeforeEach
    void setUp() {
        book = new OrderBook();
        engine = new MatchingEngine(book, Clock.fixed(NOW, ZoneOffset.UTC), recorded::addAll);
    }

    @Test
    void orderRestsWhenBookIsEmpty() {
        Order order = new Order(1, new OwnerId(1), Side.BUY, 100, 15000);

        List<Trade> trades = engine.submit(order);

        assertTrue(trades.isEmpty());
        assertEquals(order, book.bestBid().orElseThrow());
    }

    @Test
    void buyMatchesRestingSell() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(1), Side.BUY, 100, 15000);

        engine.submit(sell);

        assertEquals(sell, book.bestAsk().orElseThrow());   //  guard

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(new Trade(new TradeSide(2, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 100, 15000, NOW)), trades);

        assertTrue(book.bestAsk().isEmpty());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void sellMatchesRestingBuy() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(1), Side.BUY, 100, 15000);

        engine.submit(buy);

        assertEquals(buy, book.bestBid().orElseThrow());   //  guard

        List<Trade> trades = engine.submit(sell);

        assertEquals(List.of(new Trade(new TradeSide(2, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 100, 15000, NOW)), trades);

        assertTrue(book.bestAsk().isEmpty());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void tradeUsesRestingPrice() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(1), Side.BUY, 100, 15100);

        engine.submit(sell);

        assertEquals(sell, book.bestAsk().orElseThrow());   //  guard

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(new Trade(new TradeSide(2, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 100, 15000, NOW)), trades);

        assertTrue(book.bestAsk().isEmpty());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void noTradeWhenPricesDoNotCross() {
        Order firstSell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order secondSell = new Order(2, new OwnerId(1), Side.SELL, 100, 15100);
        Order buy = new Order(3, new OwnerId(1), Side.BUY, 100, 14900);

        engine.submit(firstSell);
        engine.submit(secondSell);

        List<Trade> trades = engine.submit(buy);

        assertTrue(trades.isEmpty());
    
        assertEquals(firstSell, book.bestAsk().orElseThrow());
        assertEquals(buy, book.bestBid().orElseThrow());
    }

    @Test
    void incomingSmallerPartiallyFillsResting() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(1), Side.BUY, 40, 15000);

        engine.submit(sell);

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(new Trade(new TradeSide(2, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 40, 15000, NOW)), trades);
        assertEquals(new Order(1, new OwnerId(1), Side.SELL, 60, 15000), book.bestAsk().orElseThrow());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void incomingLargerRestsRemainder() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(1), Side.BUY, 150, 15000);

        engine.submit(sell);

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(new Trade(new TradeSide(2, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 100, 15000, NOW)), trades);
        assertTrue(book.bestAsk().isEmpty());
        assertEquals(new Order(2, new OwnerId(1), Side.BUY, 50, 15000), book.bestBid().orElseThrow());
    }

    @Test
    void incomingSweepsMultipleLevels() {
        Order cheaper = new Order(1, new OwnerId(1), Side.SELL, 60, 15000);
        Order pricier = new Order(2, new OwnerId(1), Side.SELL, 40, 15100);
        Order buy = new Order(3, new OwnerId(1), Side.BUY, 100, 15100);

        engine.submit(cheaper);
        engine.submit(pricier);

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(
                new Trade(new TradeSide(3, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 60, 15000, NOW),
                new Trade(new TradeSide(3, new OwnerId(1)), new TradeSide(2, new OwnerId(1)), 40, 15100, NOW)), trades);
        assertTrue(book.bestAsk().isEmpty());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void sweepStopsAtLimitPrice() {
        Order cheaper = new Order(1, new OwnerId(1), Side.SELL, 60, 15000);
        Order tooExpensive = new Order(2, new OwnerId(1), Side.SELL, 40, 15200);
        Order buy = new Order(3, new OwnerId(1), Side.BUY, 100, 15100);

        engine.submit(cheaper);
        engine.submit(tooExpensive);

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(new Trade(new TradeSide(3, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 60, 15000, NOW)), trades);
        assertEquals(tooExpensive, book.bestAsk().orElseThrow());
        assertEquals(new Order(3, new OwnerId(1), Side.BUY, 40, 15100), book.bestBid().orElseThrow());
    }

    @Test
    void sameLevelFillsInTimeOrder() {
        Order first = new Order(1, new OwnerId(1), Side.SELL, 50, 15000);
        Order second = new Order(2, new OwnerId(1), Side.SELL, 50, 15000);
        Order buy = new Order(3, new OwnerId(1), Side.BUY, 70, 15000);

        engine.submit(first);
        engine.submit(second);

        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(
                new Trade(new TradeSide(3, new OwnerId(1)), new TradeSide(1, new OwnerId(1)), 50, 15000, NOW),
                new Trade(new TradeSide(3, new OwnerId(1)), new TradeSide(2, new OwnerId(1)), 20, 15000, NOW)), trades);
        assertEquals(new Order(2, new OwnerId(1), Side.SELL, 30, 15000), book.bestAsk().orElseThrow());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void cancelRemovesRestingOrder() {
        engine.submit(new Order(1, new OwnerId(1), Side.BUY, 10, 100));

        Optional<Order> cancelled = engine.cancel(1, new OwnerId(1));

        assertTrue(cancelled.isPresent());
        assertEquals(1, cancelled.get().id());
        assertTrue(book.bestBid().isEmpty());
    }

    @Test
    void submitRecordsAcceptedBeforeItsTrades() {
        Order sell = new Order(1, new OwnerId(1), Side.SELL, 100, 15000);
        Order buy = new Order(2, new OwnerId(2), Side.BUY, 60, 15000);

        engine.submit(sell);
        List<Trade> trades = engine.submit(buy);

        assertEquals(List.of(
                new OrderAccepted(sell, NOW),
                new OrderAccepted(buy, NOW),
                new TradeExecuted(trades.get(0))), recorded);
    }

    @Test
    void cancelRecordsOrderCancelled() {
        engine.submit(new Order(1, new OwnerId(1), Side.BUY, 10, 100));
        recorded.clear();

        engine.cancel(1, new OwnerId(1));

        assertEquals(List.of(new OrderCancelled(1, NOW)), recorded);
    }

    @Test
    void unknownCancelRecordsNothing() {
        engine.cancel(99, new OwnerId(1));

        assertTrue(recorded.isEmpty());
    }
}
