package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.engine.OrderEvent;

public interface EventRepository {

    void save(OrderEvent event);
}
