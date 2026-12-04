# MiniExchange

![CI](https://github.com/Mhmd724/mini-exchange/actions/workflows/ci.yml/badge.svg)

A multithreaded **order-matching engine** in Java: a small stock exchange.
Clients connect over TCP and send BUY / SELL / CANCEL orders; the engine matches them by **price-time priority**.
Every order and trade is saved in **PostgreSQL**, and the exchange recovers cleanly after a restart.

```mermaid
flowchart LR
    T["Traders<br/>nc / make client"] -->|TCP lines| S["ExchangeServer<br/>one thread per trader"]
    S --> X["CommandExecutor"]
    X --> E["MatchingEngine<br/>one lock + OrderBook"]
    E -->|events, in order| W["EventWriter<br/>queue + writer thread"]
    W -->|one transaction per event| DB[("PostgreSQL")]
```

## Features
- **Limit orders** with price-time priority: best price first, then first come first served
- **Partial fills** and **multi-level sweeps**; trades execute at the resting order's price
- **Cancel**: only the client that placed an order can cancel it
- **Full order book depth** (`BOOK`), like a trader's screen, and your own open orders (`ORDERS`)
- **TCP server**, one thread per client, plain-text protocol (testable with `nc`)
- **Trade notifications** to both sides: the resting order's owner is told when it fills
- **Thread-safe engine**, proven by a stress test (8 threads, 40,000 orders, no lost trades)
- **Persistence**: orders and trades saved in PostgreSQL, in the exact order the engine decided them
- **Restart recovery**: orders left open by the previous run are cancelled, ids continue where they stopped
- **Graceful shutdown**: every connected trader is told, queued events are written before exit
- **Logging** with SLF4J + Logback, to standard output
- **120 automated tests** (unit, database with Testcontainers, end-to-end), run by GitHub Actions on every push

## Tech stack
- Java 21, Maven
- PostgreSQL (plain JDBC)
- JUnit 5, Testcontainers
- SLF4J + Logback
- Make, Bash, ShellCheck
- GitHub Actions (CI, builds a runnable jar)

No frameworks (no Spring, no ORM): the concurrency, networking and SQL stay visible on purpose.

## Quick start
Requirements: JDK 21, Maven, Docker (for the tests), `nc`, ShellCheck, and a running PostgreSQL.
`rlwrap` is optional (arrow keys and history in the client).

```bash
make doctor     # checks that every tool above is installed
make setup      # creates .env from .env.example
```
Edit `.env` with your database URL, user and password (`.env` is never committed).
The database must exist; the tables are created automatically on the first start.

```bash
make server     # builds the jar if needed, then listens on port 9000
make client     # in other terminals: connect as traders
```
Run `make` alone to see every target.

## Protocol
One command per line.

| Command | Reply |
|---|---|
| `BUY <qty> <price>` | `ACCEPTED <id>`, then one `TRADE` line per fill |
| `SELL <qty> <price>` | same as BUY |
| `CANCEL <id>` | `CANCELLED <id>` or `UNKNOWN <id>` |
| `BOOK` | `BOOK`, `ASK qty@price`…, `BID qty@price`…, `END` |
| `ORDERS` | `ORDERS`, `ORDER <id> <side> qty@price`…, `END` (your open orders) |
| `HELP` | the list of commands, then `END` |
| `QUIT` | `BYE`, then the server closes the connection |
| anything invalid | `ERROR <reason>` |

A trade is reported as `TRADE <buyOrderId> <sellOrderId> <qty> <price>`, to **both** the buyer and the seller.
Prices are in ticks of $0.01: `15000` = $150.00.
When the server stops, every connected trader receives `SERVER SHUTTING DOWN`.

> With `nc`, press **Enter** once after `BYE` (or `SERVER SHUTTING DOWN`) to get your prompt back.

## Example session
```
Trader A                          Trader B
--------                          --------
SELL 100 15000
ACCEPTED 1
                                  BUY 60 15000
                                  ACCEPTED 2
                                  TRADE 2 1 60 15000
TRADE 2 1 60 15000     ← A is notified of the fill
                                  BOOK
                                  BOOK
                                  ASK 40@15000
                                  END
                                  CANCEL 1
                                  UNKNOWN 1   ← only A can cancel order 1
CANCEL 1
CANCELLED 1
```

## Design highlights
- **Layered packages**: `domain` (orders, book), `engine` (matching), `network` (protocol, server), `persistence` (database), `common` (tools). Packages by meaning, not by kind.
- **One lock, short and in memory**: the engine is guarded by a single `ReentrantLock`; socket writes and database writes happen *after* it is released, so a slow client or a slow database never blocks matching.
- **Price-time priority**: each side of the book is a `TreeMap` of price levels, each level a FIFO queue; an id → price index makes cancel fast.
- **Events in engine order**: the engine records `OrderAccepted` / `TradeExecuted` / `OrderCancelled` *inside* its lock, so the queue order is exactly the matching order.
- **One ordered writer**: a single background thread saves each event in its own transaction, with retry and backoff; foreign keys stop a trade from ever pointing at an unknown order.
- **Ports and adapters**: the executor talks to a `Notifier` interface, the engine to an `EventRecorder` interface; the network and the database are plugged in from outside.
- **Type safety**: `sealed` command types (exhaustive `switch`), value types like `OwnerId` and `TradeSide` so ids can't be swapped.

The full design (threads, the life of an order, persistence, recovery, shutdown, rejected alternatives) is in [docs/architecture.md](docs/architecture.md).

## Project structure
```
src/main/java/com/moharajli/miniexchange/
├── common/        Validation, IdGenerator
├── domain/        Order, Trade, TradeSide, OwnerId, Side, OrderBook, BookSide, PriceLevel, BookDepth
├── engine/        MatchingEngine, EventRecorder, OrderEvent (+ OrderAccepted, TradeExecuted, OrderCancelled)
├── network/       CommandParser, CommandExecutor, ClientHandler, ExchangeServer,
│                  ClientSession, SessionRegistry, Notifier, Command (+ one record per command)
├── persistence/   EventWriter, JdbcEventRepository, JdbcOrderRecovery, Schema, DatabaseConfig, ...
├── Exchange.java  builds and owns the running system
└── Main.java      reads the config, starts the exchange
src/main/resources/   db/schema.sql, logback.xml
scripts/              run.sh, client.sh, doctor.sh
docs/                 architecture.md
Makefile              every command a developer needs
```

## Build & test
```bash
make test       # all tests (Docker must be running for the database tests)
make check      # lint the scripts + full build and tests: exactly what CI runs
```

## Known limitations (V1)
- On restart, orders left open by the previous run are **cancelled**, not restored into the book.
- If the process crashes (not a normal stop), events still waiting in the queue are lost.
- No maximum price or quantity per order yet ("fat-finger" checks).
- A client's identity is its connection: after reconnecting, it can no longer cancel its old orders.
- One instrument only; prices and quantities are whole numbers.

## Roadmap
- [x] Project setup (Maven, JUnit 5, PostgreSQL driver)
- [x] Domain model: Order, Trade, OrderBook
- [x] Matching engine (full and partial fills, multi-level sweeps, cancel)
- [x] TCP server with multiple clients
- [x] Order ownership and trade notifications to both sides
- [x] Thread safety under load (lock + stress test)
- [x] CI with GitHub Actions
- [x] Persist orders and trades in PostgreSQL, with restart recovery
- [x] Run scripts, logging, graceful shutdown, documentation

**V2**: in planning. The task list will be published here when work starts.

## License
MIT. See [LICENSE](LICENSE).
