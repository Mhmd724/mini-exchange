CREATE TABLE IF NOT EXISTS orders (
    id                  BIGINT          PRIMARY KEY,
    owner_id            BIGINT          NOT NULL,
    side                TEXT            NOT NULL,
    price               BIGINT          NOT NULL,
    original_quantity   BIGINT          NOT NULL,
    remaining_quantity  BIGINT          NOT NULL,
    status              TEXT            NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    CHECK   (side IN ('BUY', 'SELL')),
    CHECK   (price > 0),
    CHECK   (original_quantity > 0),
    CHECK   (remaining_quantity >= 0 AND remaining_quantity <= original_quantity),
    CHECK   (status IN ('OPEN', 'PARTIAL', 'FILLED', 'CANCELLED')),
    UNIQUE  (id, owner_id)                      -- target for the trades (order, owner) foreign keys
);

CREATE TABLE IF NOT EXISTS trades (
    id                  BIGSERIAL       PRIMARY KEY,
    buy_order_id        BIGINT          NOT NULL,
    sell_order_id       BIGINT          NOT NULL,
    buy_owner_id        BIGINT          NOT NULL,
    sell_owner_id       BIGINT          NOT NULL,
    price               BIGINT          NOT NULL,
    quantity            BIGINT          NOT NULL,
    executed_at         TIMESTAMPTZ     NOT NULL,
    CHECK   (buy_order_id <> sell_order_id),
    CHECK   (quantity > 0),
    CHECK   (price > 0),
    FOREIGN KEY (buy_order_id, buy_owner_id)    REFERENCES orders (id, owner_id),
    FOREIGN KEY (sell_order_id, sell_owner_id)  REFERENCES orders (id, owner_id)
);
