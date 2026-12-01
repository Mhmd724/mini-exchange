package com.moharajli.miniexchange.engine;

/** Something that happened to an order, reported by the engine in the exact order it happened. */
public sealed interface OrderEvent permits OrderAccepted, TradeExecuted, OrderCancelled {
}
