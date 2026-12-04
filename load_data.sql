-- load_data.sql : loads SP500History.csv into Stock and HistoricalPrice
-- Run from the folder that contains SP500History.csv:
--   psql -h 127.0.0.1 -U postgres -d mydb -f load_data.sql

\set ON_ERROR_STOP on

-- 1. staging table that matches the CSV file exactly
DROP TABLE IF EXISTS staging_sp500;
CREATE TABLE staging_sp500 (
    ts      DATE,
    open    NUMERIC,
    high    NUMERIC,
    low     NUMERIC,
    close   NUMERIC,
    volume  BIGINT,
    symbol  VARCHAR(20)
);

-- 2. copy the file into it (client side copy, so no server file permissions are needed)
\copy staging_sp500 (ts, open, high, low, close, volume, symbol) FROM 'SP500History.csv' WITH (FORMAT csv, HEADER true)

-- 3. keep only the rows that satisfy the CHECK constraints of HistoricalPrice
DROP TABLE IF EXISTS staging_clean;
CREATE TABLE staging_clean AS
SELECT UPPER(TRIM(symbol)) AS symbol, ts AS price_date, open, high, low, close, volume
FROM staging_sp500
WHERE symbol IS NOT NULL AND TRIM(symbol) <> '' AND LENGTH(TRIM(symbol)) <= 10
  AND ts IS NOT NULL
  AND open IS NOT NULL AND high IS NOT NULL AND low IS NOT NULL AND close IS NOT NULL
  AND volume IS NOT NULL AND volume >= 0
  AND open > 0 AND high > 0 AND low > 0 AND close > 0
  AND low <= high
  AND open BETWEEN low AND high
  AND close BETWEEN low AND high;

-- 4. fill the real tables (stocks first, because HistoricalPrice references Stock)
INSERT INTO Stock (symbol)
SELECT DISTINCT symbol FROM staging_clean
ON CONFLICT (symbol) DO NOTHING;

INSERT INTO HistoricalPrice (symbol, price_date, open, high, low, close, volume)
SELECT symbol, price_date, open, high, low, close, volume FROM staging_clean
ON CONFLICT (symbol, price_date) DO NOTHING;

-- 5. report what was skipped, then clean up
SELECT (SELECT COUNT(*) FROM staging_sp500) AS rows_in_csv,
       (SELECT COUNT(*) FROM staging_clean) AS rows_valid,
       (SELECT COUNT(*) FROM staging_sp500) - (SELECT COUNT(*) FROM staging_clean) AS rows_skipped;

DROP TABLE staging_clean;
DROP TABLE staging_sp500;

-- 6. check
SELECT COUNT(*) AS stocks FROM Stock;
SELECT COUNT(*) AS historical_rows, MIN(price_date) AS first_date, MAX(price_date) AS last_date FROM HistoricalPrice;
