package com.moharajli.miniexchange.engine;

import java.util.List;

/** Receives the engine's events, in order. How they are stored is the implementation's job. */
@FunctionalInterface
public interface EventRecorder {

    void record(List<OrderEvent> events);
}
