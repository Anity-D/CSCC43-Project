-- =====================================================================
-- CSCC43 Project - Group 51: A Social Network for Stocks
-- DDL for the Task 2 relational schema (PostgreSQL)
-- =====================================================================

DROP VIEW  IF EXISTS Price          CASCADE;
DROP TABLE IF EXISTS Reviews        CASCADE;
DROP TABLE IF EXISTS SharedWith     CASCADE;
DROP TABLE IF EXISTS FriendsWith    CASCADE;
DROP TABLE IF EXISTS FriendRequest  CASCADE;
DROP TABLE IF EXISTS PairStat       CASCADE;
DROP TABLE IF EXISTS StockStat      CASCADE;
DROP TABLE IF EXISTS TimeRange      CASCADE;
DROP TABLE IF EXISTS Transaction    CASCADE;
DROP TABLE IF EXISTS NewPrice       CASCADE;
DROP TABLE IF EXISTS HistoricalPrice CASCADE;
DROP TABLE IF EXISTS Contains       CASCADE;
DROP TABLE IF EXISTS Stock          CASCADE;
DROP TABLE IF EXISTS StockList      CASCADE;
DROP TABLE IF EXISTS Portfolio      CASCADE;
DROP TABLE IF EXISTS Collection     CASCADE;
DROP TABLE IF EXISTS Users          CASCADE;

-- ---------------------------------------------------------------------
-- 1. Users
--    (named Users because "User" is a reserved word in PostgreSQL)
-- ---------------------------------------------------------------------
CREATE TABLE Users (
    username       VARCHAR(50)  PRIMARY KEY,
    email          VARCHAR(255) NOT NULL UNIQUE,          -- candidate key
    password_hash  VARCHAR(255) NOT NULL,
    CONSTRAINT users_username_nonempty CHECK (length(trim(username)) > 0),
    CONSTRAINT users_email_format      CHECK (email LIKE '%_@_%')
);

-- ---------------------------------------------------------------------
-- 2. Collection (superclass of Portfolio and StockList)
-- ---------------------------------------------------------------------
CREATE TABLE Collection (
    cid    INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name   VARCHAR(100) NOT NULL,
    owner  VARCHAR(50)  NOT NULL
           REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT collection_name_nonempty CHECK (length(trim(name)) > 0)
);
CREATE INDEX idx_collection_owner ON Collection(owner);

-- 3. Portfolio (subclass)
CREATE TABLE Portfolio (
    cid           INTEGER PRIMARY KEY
                  REFERENCES Collection(cid) ON DELETE CASCADE,
    cash_balance  NUMERIC(15,2) NOT NULL DEFAULT 0.00,
    CONSTRAINT portfolio_cash_nonneg CHECK (cash_balance >= 0)
);

-- 4. StockList (subclass)
CREATE TABLE StockList (
    cid        INTEGER PRIMARY KEY
               REFERENCES Collection(cid) ON DELETE CASCADE,
    is_public  BOOLEAN NOT NULL DEFAULT FALSE
);

-- ---------------------------------------------------------------------
-- 5. Stock
-- ---------------------------------------------------------------------
CREATE TABLE Stock (
    symbol  VARCHAR(10) PRIMARY KEY,
    CONSTRAINT stock_symbol_upper CHECK (symbol = upper(symbol))
);

-- 6. Contains: (stock, shares) pairs of a portfolio or stock list
CREATE TABLE Contains (
    cid     INTEGER     NOT NULL
            REFERENCES Collection(cid) ON DELETE CASCADE,
    symbol  VARCHAR(10) NOT NULL
            REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE RESTRICT,
    shares  BIGINT      NOT NULL,
    PRIMARY KEY (cid, symbol),
    CONSTRAINT contains_shares_positive CHECK (shares > 0)
);
CREATE INDEX idx_contains_symbol ON Contains(symbol);

-- ---------------------------------------------------------------------
-- 7. HistoricalPrice (read-only, supplied 5-year S&P 500 data)
-- ---------------------------------------------------------------------
CREATE TABLE HistoricalPrice (
    symbol      VARCHAR(10) NOT NULL
                REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE CASCADE,
    price_date  DATE        NOT NULL,
    open        NUMERIC(12,4) NOT NULL,
    high        NUMERIC(12,4) NOT NULL,
    low         NUMERIC(12,4) NOT NULL,
    close       NUMERIC(12,4) NOT NULL,
    volume      BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (symbol, price_date),
    CONSTRAINT hp_prices_positive CHECK (open > 0 AND high > 0 AND low > 0 AND close > 0),
    CONSTRAINT hp_high_low        CHECK (low <= high),
    CONSTRAINT hp_open_in_range   CHECK (open  BETWEEN low AND high),
    CONSTRAINT hp_close_in_range  CHECK (close BETWEEN low AND high),
    CONSTRAINT hp_volume_nonneg   CHECK (volume >= 0)
);

-- 8. NewPrice (user-entered daily data; global, same for every user)
CREATE TABLE NewPrice (
    symbol      VARCHAR(10) NOT NULL
                REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE CASCADE,
    price_date  DATE        NOT NULL,
    open        NUMERIC(12,4) NOT NULL,
    high        NUMERIC(12,4) NOT NULL,
    low         NUMERIC(12,4) NOT NULL,
    close       NUMERIC(12,4) NOT NULL,
    volume      BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (symbol, price_date),
    CONSTRAINT np_prices_positive CHECK (open > 0 AND high > 0 AND low > 0 AND close > 0),
    CONSTRAINT np_high_low        CHECK (low <= high),
    CONSTRAINT np_open_in_range   CHECK (open  BETWEEN low AND high),
    CONSTRAINT np_close_in_range  CHECK (close BETWEEN low AND high),
    CONSTRAINT np_volume_nonneg   CHECK (volume >= 0)
);

-- Unified price view: NewPrice takes precedence over HistoricalPrice
-- on the same (symbol, price_date) (assumption 13).
CREATE VIEW Price AS
    SELECT symbol, price_date, open, high, low, close, volume 
    FROM NewPrice
    UNION ALL
    SELECT h.symbol, h.price_date, h.open, h.high, h.low, h.close, h.volume
    FROM HistoricalPrice h
    WHERE NOT EXISTS (
        SELECT 1 FROM NewPrice n
        WHERE n.symbol = h.symbol AND n.price_date = h.price_date
    );

-- ---------------------------------------------------------------------
-- 9. Transaction (weak entity of Portfolio)
--    txn_type: 'deposit' / 'withdraw' (cash) or 'buy' / 'sell' (stock)
--    counterpart_cid NULL on a cash transaction = external bank account
-- ---------------------------------------------------------------------
CREATE TABLE Transaction (
    cid              INTEGER NOT NULL
                     REFERENCES Portfolio(cid) ON DELETE CASCADE,
    txn_no           INTEGER NOT NULL,
    txn_type         VARCHAR(10) NOT NULL,
    amount           NUMERIC(15,2) NOT NULL,
    shares           BIGINT,
    price            NUMERIC(12,4),
    executed_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    symbol           VARCHAR(10)
                     REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE RESTRICT,
    counterpart_cid  INTEGER
                     REFERENCES Portfolio(cid) ON DELETE SET NULL,
    PRIMARY KEY (cid, txn_no),
    CONSTRAINT txn_type_valid CHECK (txn_type IN ('deposit','withdraw','buy','sell')),
    CONSTRAINT txn_amount_positive CHECK (amount > 0),
    CONSTRAINT txn_no_positive CHECK (txn_no > 0),
    CONSTRAINT txn_not_self_counterpart CHECK (counterpart_cid IS NULL OR counterpart_cid <> cid),
    -- buy/sell: need symbol, shares, price; no counterpart portfolio
    -- deposit/withdraw: no stock fields
    CONSTRAINT txn_fields_match_type CHECK (
        (txn_type IN ('buy','sell')
            AND symbol IS NOT NULL AND shares IS NOT NULL AND shares > 0
            AND price  IS NOT NULL AND price  > 0
            AND counterpart_cid IS NULL)
        OR
        (txn_type IN ('deposit','withdraw')
            AND symbol IS NULL AND shares IS NULL AND price IS NULL)
    )
);
CREATE INDEX idx_txn_symbol   ON Transaction(symbol);
CREATE INDEX idx_txn_executed ON Transaction(cid, executed_at);

-- ---------------------------------------------------------------------
-- 10. TimeRange (date intervals for cached statistics)
-- ---------------------------------------------------------------------
CREATE TABLE TimeRange (
    tr_id       INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    start_date  DATE NOT NULL,
    end_date    DATE NOT NULL,
    CONSTRAINT tr_valid_range CHECK (start_date <= end_date),
    CONSTRAINT tr_unique_range UNIQUE (start_date, end_date)
);

-- 11. StockStat: cached COV and Beta per stock per time range
CREATE TABLE StockStat (
    symbol       VARCHAR(10) NOT NULL
                 REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE CASCADE,
    tr_id        INTEGER NOT NULL
                 REFERENCES TimeRange(tr_id) ON DELETE CASCADE,
    coef_var     DOUBLE PRECISION,
    beta         DOUBLE PRECISION,
    computed_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol, tr_id)
);

-- 12. PairStat: cached covariance / correlation per stock pair per range
--     Each unordered pair is stored once (symbol_a < symbol_b).
CREATE TABLE PairStat (
    symbol_a     VARCHAR(10) NOT NULL
                 REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE CASCADE,
    symbol_b     VARCHAR(10) NOT NULL
                 REFERENCES Stock(symbol) ON UPDATE CASCADE ON DELETE CASCADE,
    tr_id        INTEGER NOT NULL
                 REFERENCES TimeRange(tr_id) ON DELETE CASCADE,
    covariance   DOUBLE PRECISION,
    correlation  DOUBLE PRECISION,
    computed_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (symbol_a, symbol_b, tr_id),
    CONSTRAINT pair_order CHECK (symbol_a < symbol_b),
    CONSTRAINT pair_corr_range CHECK (correlation IS NULL OR correlation BETWEEN -1 AND 1)
);

-- ---------------------------------------------------------------------
-- 13. FriendRequest (one row per sender/receiver pair)
-- ---------------------------------------------------------------------
CREATE TABLE FriendRequest (
    sender       VARCHAR(50) NOT NULL
                 REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    receiver     VARCHAR(50) NOT NULL
                 REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    status       VARCHAR(10) NOT NULL DEFAULT 'pending',
    sent_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at  TIMESTAMP,
    PRIMARY KEY (sender, receiver),
    CONSTRAINT fr_no_self CHECK (sender <> receiver),
    CONSTRAINT fr_status_valid CHECK (status IN ('pending','accepted','rejected','deleted')),
    -- pending <=> not yet resolved
    CONSTRAINT fr_resolved_matches_status CHECK (
        (status = 'pending' AND resolved_at IS NULL)
        OR (status <> 'pending' AND resolved_at IS NOT NULL AND resolved_at >= sent_at)
    )
);
CREATE INDEX idx_fr_receiver ON FriendRequest(receiver, status);

-- 14. FriendsWith: mutual friendship stored once per pair (user1 < user2)
CREATE TABLE FriendsWith (
    user1  VARCHAR(50) NOT NULL
           REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    user2  VARCHAR(50) NOT NULL
           REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    PRIMARY KEY (user1, user2),
    CONSTRAINT fw_order CHECK (user1 < user2)
);
CREATE INDEX idx_fw_user2 ON FriendsWith(user2);

-- ---------------------------------------------------------------------
-- 15. SharedWith: stock list shared with a specific friend
-- ---------------------------------------------------------------------
CREATE TABLE SharedWith (
    cid       INTEGER     NOT NULL
              REFERENCES StockList(cid) ON DELETE CASCADE,
    username  VARCHAR(50) NOT NULL
              REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    PRIMARY KEY (cid, username)
);
CREATE INDEX idx_sharedwith_user ON SharedWith(username);

-- ---------------------------------------------------------------------
-- 16. Reviews: at most one per (user, stock list)
-- ---------------------------------------------------------------------
CREATE TABLE Reviews (
    username     VARCHAR(50) NOT NULL
                 REFERENCES Users(username) ON UPDATE CASCADE ON DELETE CASCADE,
    cid          INTEGER NOT NULL
                 REFERENCES StockList(cid) ON DELETE CASCADE,   -- list deleted => reviews deleted
    review_text  VARCHAR(4000) NOT NULL,
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (username, cid),
    CONSTRAINT rev_text_nonempty CHECK (length(trim(review_text)) > 0),
    CONSTRAINT rev_updated_after_created CHECK (updated_at >= created_at)
);
CREATE INDEX idx_reviews_cid ON Reviews(cid);

-- ---------------------------------------------------------------------
-- Subclass disjointness: a cid cannot be both a Portfolio and a StockList
-- (cannot be expressed with plain constraints)
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION enforce_portfolio_not_list() RETURNS trigger AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM StockList WHERE cid = NEW.cid) THEN
        RAISE EXCEPTION 'cid % is already a StockList', NEW.cid;
    END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION enforce_list_not_portfolio() RETURNS trigger AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM Portfolio WHERE cid = NEW.cid) THEN
        RAISE EXCEPTION 'cid % is already a Portfolio', NEW.cid;
    END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;

CREATE TRIGGER trg_portfolio_disjoint
    BEFORE INSERT OR UPDATE OF cid ON Portfolio
    FOR EACH ROW EXECUTE FUNCTION enforce_portfolio_not_list();

CREATE TRIGGER trg_stocklist_disjoint
    BEFORE INSERT OR UPDATE OF cid ON StockList
    FOR EACH ROW EXECUTE FUNCTION enforce_list_not_portfolio();

-- =====================================================================
-- Rules left to the application layer (cannot be expressed as simple
-- constraints): 5-minute re-send rule for friend requests, no request if
-- already friends or a request is pending in either direction, sharing
-- only with current friends, reviewer must have access and not be the
-- creator, review visibility, txn_no assignment (MAX(txn_no)+1 per
-- portfolio), keeping cash_balance in sync with transactions, and the
-- paired deposit/withdraw rows on a transfer between portfolios.
-- =====================================================================