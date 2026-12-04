# MiniExchange: Architecture

## Goal
A small stock exchange: clients connect over TCP, send BUY / SELL / CANCEL orders,
the engine matches them by **price-time priority**, and every order and trade is saved in PostgreSQL.
After a restart, the exchange continues cleanly from what the database holds.

## Overview

```mermaid
flowchart LR
    T["Traders<br/>nc / make client"] -->|TCP lines| H

    subgraph network
        H["ClientHandler<br/>one thread per trader"] --> P["CommandParser"]
        H --> X["CommandExecutor"]
        X --> N["Notifier<br/>(SessionRegistry)"]
    end

    subgraph engine
        E["MatchingEngine<br/>one ReentrantLock"]
    end

    subgraph domain
        B["OrderBook<br/>BookSide, Order, Trade"]
    end

    subgraph persistence
        W["EventWriter<br/>queue + writer thread"] --> R["JdbcEventRepository"]
    end

    X --> E
    E --> B
    E -->|"EventRecorder (interface)"| W
    R --> DB[("PostgreSQL")]
    N -->|TRADE lines| T
```

| Package | Main classes | Responsibility |
|---|---|---|
| `domain` | `Order`, `Trade`, `TradeSide`, `OwnerId`, `Side`, `OrderBook`, `BookSide`, `PriceLevel`, `BookDepth` | Business data and the sorted order book |
| `engine` | `MatchingEngine`, `EventRecorder`, `OrderEvent` (`OrderAccepted`, `TradeExecuted`, `OrderCancelled`) | Match orders, produce trades, report what happened as events |
| `network` | `ExchangeServer`, `ClientHandler`, `ClientSession`, `SessionRegistry`, `CommandParser`, `CommandExecutor`, `Notifier`, `Command` | Accept traders, parse text commands, send replies and notifications |
| `persistence` | `EventWriter`, `JdbcEventRepository`, `JdbcOrderRecovery`, `Schema`, `DatabaseConfig`, `ConnectionFactory` | Save events in order, recover after a restart |
| `common` | `Validation`, `IdGenerator` | Small shared tools |
| root | `Exchange`, `Main` | Wire everything together; `Main` reads the config, `Exchange` owns the running system |

## Dependency rule
- `domain` depends on **nothing** (no sockets, no SQL), so it is tested with plain JUnit.
- `engine` depends on the `EventRecorder` **interface**, not on JDBC (DIP). Tests plug in a simple list; production plugs in the `EventWriter`.
- `network` sends notifications through the `Notifier` **interface**; the `SessionRegistry` implements it.
- A new entry point (REST, WebSocket) or another database can be added without touching the matching logic (OCP).

## Prices and matching rule

**Prices are whole numbers of ticks.** A tick is the smallest price step a product may move by. MiniExchange is the exchange, so it sets the tick: **$0.01** for its single product. `15000` = $150.00.
Prices are never `double`: binary floating point can't store most decimals exactly.

**Price-time priority:**
1. **Price:** best price first: highest bid, lowest ask.
2. **Time:** at the same price, the earliest order fills first.
3. **Trade price:** the price of the resting (already waiting) order.

Each side of the book is a `TreeMap` of price → `ArrayDeque<Order>`. The `TreeMap` keeps prices sorted (rule 1); each deque keeps **arrival order** (rule 2). An id → price map makes cancel fast: it finds the right level without scanning the book.

## Threads and the lock

| Thread | How many | What it does |
|---|---|---|
| `main` | 1 | Accepts new connections (`ExchangeServer.serve`) |
| Client handlers | one per connected trader (cached pool) | Read a line, parse it, call the engine, send the replies |
| `event-writer` | 1 | Takes events from the queue and saves them, one by one |
| `shutdown` | 1, at exit | Runs `Exchange.close()` (see Graceful shutdown) |

**One rule: hold the engine lock only for in-memory work.**
The `MatchingEngine` has one `ReentrantLock`. Inside it: matching, updating the book, and putting the events in the queue.
Outside it: writing to sockets and writing to the database. A slow trader or a slow database never holds the lock.

## Life of an order
Trader B sends `BUY 60 15000` while Trader A's `SELL 100 15000` rests in the book.

```mermaid
sequenceDiagram
    participant B as Trader B
    participant H as ClientHandler (B)
    participant X as CommandExecutor
    participant E as MatchingEngine
    participant Q as EventWriter queue
    participant WT as event-writer thread
    participant DB as PostgreSQL
    participant A as Trader A

    B->>H: BUY 60 15000
    H->>X: PlaceOrder
    X->>E: submit(order 2)
    Note over E: lock: match 60 against order 1, update the book
    E->>Q: OrderAccepted(2), TradeExecuted(2,1,60)
    Note over E: unlock
    E-->>X: trades
    X->>A: TRADE 2 1 60 15000 (via Notifier)
    X-->>H: ACCEPTED 2, TRADE 2 1 60 15000
    H-->>B: replies
    WT->>Q: take OrderAccepted(2)
    WT->>DB: transaction: insert order 2
    WT->>Q: take TradeExecuted
    WT->>DB: transaction: insert trade, fill orders 1 and 2
```

The trader gets the answer **without waiting for the database**; the writer catches up in the background.

## Persistence

**Events, recorded inside the lock.** For each command the engine produces events:
`OrderAccepted` (always before its trades), `TradeExecuted` per fill, `OrderCancelled`.
They enter the queue **while the lock is held**, so the queue order is exactly the order in which the engine decided things.

**One queue, one writer.** A single `event-writer` thread saves the events in queue order.
Rule: *decide the order in one place, parallelize only after it.*

**One transaction per event.**
- `OrderAccepted` → insert the order (`OPEN`).
- `TradeExecuted` → insert the trade, then subtract the quantity from both orders; `status` becomes `FILLED` or `PARTIAL` (SQL `CASE`).
- `OrderCancelled` → set the order to `CANCELLED`.

If any step fails, the whole event rolls back: never half a trade.

**The database guards itself.**
- `CHECK` constraints: positive prices and quantities, `remaining_quantity` between 0 and the original, known statuses.
- Composite **foreign keys** `(order id, owner id)`: a trade can never point at an unknown order, or at the wrong owner.
- Every `UPDATE` must touch exactly one row, otherwise the event is refused.

**Failures.**
| Failure | What happens |
|---|---|
| Database down or connection lost | Retry the same event, waiting 100 ms, then 200 ms… up to 5 s. The queue keeps the order. |
| Bad data (SQL state classes 22 / 23: invalid value, constraint broken) | Retrying can't fix it: log an ERROR and skip that event. |
| Queue full (10,000 events) | `record` blocks while holding the engine lock, so matching **pauses** until the database is back (backpressure) instead of losing events. |

## Restart recovery
On start, before the writer runs (`Exchange.start`):
1. `Schema.create` runs `schema.sql` (`CREATE TABLE IF NOT EXISTS`): a fresh database needs no manual setup.
2. Orders still `OPEN` or `PARTIAL` from the previous run are set to `CANCELLED`: the in-memory book is empty, so they can't be matched any more.
3. The id generators continue after the last used ids: `COALESCE(MAX(id), 0)` returns the highest id, or 0 on an empty table. No id is ever reused.

## Graceful shutdown
On Ctrl+C or a normal stop, the shutdown hook runs `Exchange.close()`:
1. Close the server socket: no new traders.
2. Send `SERVER SHUTTING DOWN` to every connected trader and close their connections.
3. Wait up to 2 s for commands already in progress; after that, stop the handlers.
4. Close the `EventWriter`: it saves every event still in the queue, then stops.
5. Close the database connection.

The order matters: traders stop producing events **before** the writer drains the queue.

## Decisions and rejected alternatives

| Decision | Chosen | Rejected, and why |
|---|---|---|
| Thread safety | One `ReentrantLock` around the engine | **One engine thread fed by a queue** (LMAX style): faster at scale, but more moving parts; one short lock is enough and easy to prove with a stress test |
| Persistence order | One queue, one writer thread | **Two queues (orders, trades) with locks**: a trade could be saved before the order it belongs to, and two locks invite deadlocks |
| Write speed | One writer, one transaction per event | **A pool of writers**: faster, but events for the same order could be saved out of order |
| Save timing | Asynchronous, after the lock | **Saving inside the lock**: every trader would wait for the database on every command |
| After a restart | Cancel orders left open | **Rebuild the book from the database**: possible, but more logic; noted for V2 |
| Price type | `long` ticks | **`double`**: rounding errors; money must be exact |
| Frameworks | None (no Spring, no ORM) | Keeps concurrency, networking and SQL visible |

## Known limitations (V1)
- Orders left open at shutdown are cancelled on restart, not restored.
- On a crash (not a normal stop), events still in the queue are lost.
- No maximum price or quantity per order yet ("fat-finger" checks).
- A client's identity is its connection: after reconnecting, it can't cancel its old orders.
- One instrument only.
