package com.moharajli.miniexchange.engine;

import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.domain.Trade;

public record TradeExecuted(Trade trade) implements OrderEvent {

    public TradeExecuted {
        Validation.requireNotNull(trade, "Trade");
    }
}
