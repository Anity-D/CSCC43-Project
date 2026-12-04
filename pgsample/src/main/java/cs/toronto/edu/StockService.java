package cs.toronto.edu;

import java.io.BufferedReader;
import java.io.FileReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public class StockService {

    public static void stockDataMenu(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Stock data ===");
            System.out.println("1. Analyze stocks (history, statistics, prediction)");
            System.out.println("2. Search stock symbols");
            System.out.println("3. Add new price data");
            System.out.println("4. Import historical prices from a CSV file");
            System.out.println("5. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                analyzeTypedStocks();
            } else if (choice == 2) {
                searchSymbols();
            } else if (choice == 3) {
                addNewPrice();
            } else if (choice == 4) {
                importHistoricalCsv();
            } else if (choice == 5) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 5.");
            }
        }
    }

    public static void searchSymbols() {
        String prefix = Main.readText("Symbol starts with (empty = all): ").toUpperCase();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT s.symbol, " +
                "(SELECT p.close FROM Price p WHERE p.symbol = s.symbol ORDER BY p.price_date DESC LIMIT 1) AS last_close, " +
                "(SELECT MAX(p.price_date) FROM Price p WHERE p.symbol = s.symbol) AS last_date " +
                "FROM Stock s WHERE s.symbol LIKE ? ORDER BY s.symbol LIMIT 30";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, prefix + "%");
            ResultSet rs = ps.executeQuery();
            System.out.printf("%-10s %12s %12s%n", "Symbol", "Last close", "Date");
            int count = 0;
            while (rs.next()) {
                count++;
                String closeText = "-";
                if (rs.getBigDecimal("last_close") != null) {
                    closeText = rs.getBigDecimal("last_close").toPlainString();
                }
                String dateText = "-";
                if (rs.getString("last_date") != null) {
                    dateText = rs.getString("last_date");
                }
                System.out.printf("%-10s %12s %12s%n", rs.getString("symbol"), closeText, dateText);
            }
            if (count == 0) {
                System.out.println("(no stocks found)");
            } else if (count == 30) {
                System.out.println("(showing the first 30)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void analyzeTypedStocks() {
        String line = Main.readText("Stock symbols separated by commas (for example AAPL, MSFT): ");
        String[] parts = line.split(",");
        List<String> symbols = new ArrayList<String>();
        List<Long> shares = new ArrayList<Long>();

        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement ps = conn.prepareStatement("SELECT symbol FROM Stock WHERE symbol = ?");
            for (int i = 0; i < parts.length; i++) {
                String oneSymbol = parts[i].trim().toUpperCase();
                if (oneSymbol.length() == 0 || symbols.contains(oneSymbol)) {
                    continue;
                }
                ps.setString(1, oneSymbol);
                ResultSet rs = ps.executeQuery();
                if (rs.next()) {
                    symbols.add(oneSymbol);
                    shares.add(1L);
                } else {
                    System.out.println("Unknown symbol ignored: " + oneSymbol);
                }
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            return;
        } finally {
            Db.closeConnection(conn);
        }
        analysisMenu("selected stocks", symbols, shares);
    }

    // ---------------------------------------------------------------
    // holdings of a portfolio or a stock list
    // ---------------------------------------------------------------

    // fills the two lists with the symbols and shares of a portfolio / stock list
    public static void loadHoldings(int collectionId, List<String> symbols, List<Long> shares) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement ps = conn.prepareStatement("SELECT symbol, shares FROM Contains WHERE cid = ? ORDER BY symbol");
            ps.setInt(1, collectionId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                symbols.add(rs.getString("symbol"));
                shares.add(rs.getLong("shares"));
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // prints the stocks with the latest price and gives back the total market value
    public static BigDecimal showHoldings(int collectionId) {
        BigDecimal totalValue = BigDecimal.ZERO;
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT c.symbol, c.shares, p.close, p.price_date, " +
                "(SELECT p2.close FROM Price p2 WHERE p2.symbol = c.symbol AND p2.price_date < p.price_date ORDER BY p2.price_date DESC LIMIT 1) AS prev_close " +
                "FROM Contains c " +
                "LEFT JOIN Price p ON p.symbol = c.symbol AND p.price_date = (SELECT MAX(p3.price_date) FROM Price p3 WHERE p3.symbol = c.symbol) " +
                "WHERE c.cid = ? ORDER BY c.symbol";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setInt(1, collectionId);
            ResultSet rs = ps.executeQuery();
            System.out.printf("%-8s %10s %12s %12s %16s %12s%n", "Symbol", "Shares", "Last close", "Price date", "Market value", "Day change");
            int count = 0;
            while (rs.next()) {
                count++;
                String symbolText = rs.getString("symbol");
                long sharesCount = rs.getLong("shares");
                BigDecimal closePrice = rs.getBigDecimal("close");
                if (closePrice == null) {
                    System.out.printf("%-8s %10d %12s %12s %16s %12s%n", symbolText, sharesCount, "-", "-", "no price data", "-");
                } else {
                    BigDecimal value = closePrice.multiply(new BigDecimal(sharesCount));
                    totalValue = totalValue.add(value);
                    String changeText = "-";
                    BigDecimal prevClose = rs.getBigDecimal("prev_close");
                    if (prevClose != null && prevClose.compareTo(BigDecimal.ZERO) > 0) {
                        double changePercent = (closePrice.doubleValue() - prevClose.doubleValue()) / prevClose.doubleValue() * 100.0;
                        changeText = String.format("%+.2f%%", changePercent);
                    }
                    System.out.printf("%-8s %10d %12s %12s %16s %12s%n", symbolText, sharesCount, closePrice.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        rs.getString("price_date"), value.setScale(2, RoundingMode.HALF_UP).toPlainString(), changeText);
                }
            }
            if (count == 0) {
                System.out.println("(no stocks yet)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
        return totalValue;
    }

    // ---------------------------------------------------------------
    // analysis menu
    // ---------------------------------------------------------------

    public static void analysisMenu(String title, List<String> symbols, List<Long> shares) {
        if (symbols.size() == 0) {
            System.out.println("There are no stocks to analyze in " + title + ".");
            return;
        }
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Analysis of " + title + " (" + symbols.size() + " stocks) ===");
            System.out.println("1. Price history of one stock (table and plot)");
            System.out.println("2. Coefficient of variation and Beta");
            System.out.println("3. Covariance and correlation matrix");
            System.out.println("4. Predict the future value");
            System.out.println("5. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                String chosenSymbol = null;
                if (symbols.size() == 1) {
                    chosenSymbol = symbols.get(0);
                } else {
                    for (int i = 0; i < symbols.size(); i++) {
                        System.out.println((i + 1) + ". " + symbols.get(i));
                    }
                    int number = Main.readInt("Which stock (number)? ");
                    if (number >= 1 && number <= symbols.size()) {
                        chosenSymbol = symbols.get(number - 1);
                    }
                }
                if (chosenSymbol == null) {
                    System.out.println("No stock with that number.");
                } else {
                    showHistory(chosenSymbol);
                }
            } else if (choice == 2) {
                showStats(symbols);
            } else if (choice == 3) {
                showMatrix(symbols);
            } else if (choice == 4) {
                predictFuture(symbols, shares);
            } else if (choice == 5) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 5.");
            }
        }
    }

    // ---------------------------------------------------------------
    // price history and plot
    // ---------------------------------------------------------------

    public static void showHistory(String symbol) {
        System.out.println();
        System.out.println("History of " + symbol + " (counted back from its latest price date)");
        System.out.println("1. Week");
        System.out.println("2. Month");
        System.out.println("3. Quarter");
        System.out.println("4. Year");
        System.out.println("5. Five years");
        int choice = Main.readInt("-> ");
        if (choice < 1 || choice > 5) {
            System.out.println("Please type a number from 1 to 5.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psLatest = conn.prepareStatement("SELECT MAX(price_date) AS latest_date FROM Price WHERE symbol = ?");
            psLatest.setString(1, symbol);
            ResultSet rsLatest = psLatest.executeQuery();
            rsLatest.next();
            if (rsLatest.getDate("latest_date") == null) {
                System.out.println("There is no price data for " + symbol + ".");
                return;
            }
            LocalDate latestDate = rsLatest.getDate("latest_date").toLocalDate();
            LocalDate startDate = latestDate.minusWeeks(1);
            if (choice == 2) {
                startDate = latestDate.minusMonths(1);
            } else if (choice == 3) {
                startDate = latestDate.minusMonths(3);
            } else if (choice == 4) {
                startDate = latestDate.minusYears(1);
            } else if (choice == 5) {
                startDate = latestDate.minusYears(5);
            }

            String sqlString = "SELECT price_date, open, high, low, close, volume FROM Price " +
                "WHERE symbol = ? AND price_date >= ? AND price_date <= ? ORDER BY price_date";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, symbol);
            ps.setDate(2, java.sql.Date.valueOf(startDate));
            ps.setDate(3, java.sql.Date.valueOf(latestDate));
            ResultSet rs = ps.executeQuery();

            List<String> tableLines = new ArrayList<String>();
            List<String> labels = new ArrayList<String>();
            List<Double> closes = new ArrayList<Double>();
            while (rs.next()) {
                String oneLine = String.format("%-12s %10.2f %10.2f %10.2f %10.2f %14d", rs.getString("price_date"), rs.getDouble("open"),
                    rs.getDouble("high"), rs.getDouble("low"), rs.getDouble("close"), rs.getLong("volume"));
                tableLines.add(oneLine);
                labels.add(rs.getString("price_date"));
                closes.add(rs.getDouble("close"));
            }

            System.out.println();
            System.out.println(symbol + " from " + startDate + " to " + latestDate + " (" + tableLines.size() + " trading days)");
            System.out.printf("%-12s %10s %10s %10s %10s %14s%n", "Date", "Open", "High", "Low", "Close", "Volume");
            int step = 1 + tableLines.size() / 70;
            for (int i = 0; i < tableLines.size(); i++) {
                if (i % step == 0 || i == tableLines.size() - 1) {
                    System.out.println(tableLines.get(i));
                }
            }
            if (step > 1) {
                System.out.println("(table shows every " + step + "th day to keep it short)");
            }
            System.out.println();
            System.out.println("Closing price plot:");
            printPlot(labels, closes, 40);
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // prints one line per point with a bar of stars. Groups the points when there are too many.
    public static void printPlot(List<String> labels, List<Double> values, int maxLines) {
        int total = values.size();
        if (total == 0) {
            System.out.println("(nothing to plot)");
            return;
        }
        int groupSize = 1;
        if (total > maxLines) {
            groupSize = (total + maxLines - 1) / maxLines;
        }

        List<String> plotLabels = new ArrayList<String>();
        List<Double> plotValues = new ArrayList<Double>();
        for (int i = 0; i < total; i = i + groupSize) {
            int lastInGroup = i + groupSize - 1;
            if (lastInGroup >= total) {
                lastInGroup = total - 1;
            }
            plotLabels.add(labels.get(lastInGroup));
            plotValues.add(values.get(lastInGroup));
        }

        double minValue = plotValues.get(0);
        double maxValue = plotValues.get(0);
        for (int i = 0; i < plotValues.size(); i++) {
            if (plotValues.get(i) < minValue) {
                minValue = plotValues.get(i);
            }
            if (plotValues.get(i) > maxValue) {
                maxValue = plotValues.get(i);
            }
        }

        for (int i = 0; i < plotValues.size(); i++) {
            int barLength = 25;
            if (maxValue - minValue > 0.000000001) {
                barLength = 1 + (int) Math.round((plotValues.get(i) - minValue) / (maxValue - minValue) * 49.0);
            }
            String bar = "";
            for (int j = 0; j < barLength; j++) {
                bar = bar + "*";
            }
            System.out.printf("%-12s %14.2f  %s%n", plotLabels.get(i), plotValues.get(i), bar);
        }
        if (groupSize > 1) {
            System.out.println("(each line is the value at the end of a group of " + groupSize + " points)");
        }
    }

    // ---------------------------------------------------------------
    // statistics (computed in the database, cached in StockStat / PairStat)
    // ---------------------------------------------------------------

    public static String makeQuestionMarks(int howMany) {
        String marks = "";
        for (int i = 0; i < howMany; i++) {
            if (i > 0) {
                marks = marks + ", ";
            }
            marks = marks + "?";
        }
        return marks;
    }

    public static void printDataRange(Connection conn) throws Exception {
        ResultSet rs = conn.createStatement().executeQuery("SELECT MIN(price_date) AS first_date, MAX(price_date) AS last_date FROM Price");
        rs.next();
        System.out.println("Price data is available from " + rs.getString("first_date") + " to " + rs.getString("last_date") + ".");
    }

    // finds the TimeRange row for these dates, creates it when it does not exist
    public static int getTimeRangeId(Connection conn, LocalDate startDate, LocalDate endDate) throws Exception {
        String sqlInsert = "INSERT INTO TimeRange (start_date, end_date) VALUES (?, ?) ON CONFLICT (start_date, end_date) DO NOTHING";
        PreparedStatement psInsert = conn.prepareStatement(sqlInsert);
        psInsert.setDate(1, java.sql.Date.valueOf(startDate));
        psInsert.setDate(2, java.sql.Date.valueOf(endDate));
        psInsert.executeUpdate();

        PreparedStatement psSelect = conn.prepareStatement("SELECT tr_id FROM TimeRange WHERE start_date = ? AND end_date = ?");
        psSelect.setDate(1, java.sql.Date.valueOf(startDate));
        psSelect.setDate(2, java.sql.Date.valueOf(endDate));
        ResultSet rs = psSelect.executeQuery();
        rs.next();
        return rs.getInt("tr_id");
    }

    public static void showStats(List<String> symbols) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            printDataRange(conn);
            LocalDate startDate = Main.readDate("Start date (yyyy-MM-dd): ");
            LocalDate endDate = Main.readDate("End date (yyyy-MM-dd): ");
            if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
                System.out.println("Please type two valid dates, the start before the end.");
                return;
            }

            long startTime = System.currentTimeMillis();
            int trId = getTimeRangeId(conn, startDate, endDate);

            PreparedStatement psCount = conn.prepareStatement("SELECT COUNT(*) AS how_many FROM StockStat WHERE tr_id = ?");
            psCount.setInt(1, trId);
            ResultSet rsCount = psCount.executeQuery();
            rsCount.next();
            boolean fromCache = true;

            if (rsCount.getInt("how_many") == 0) {
                fromCache = false;
                System.out.println("Not in the cache yet. Computing in the database for all stocks, please wait...");
                // daily return = close / previous close - 1, market return = average return of all stocks that day
                // COV = stddev / mean of the close price, Beta = covar(stock, market) / var(market)
                String sqlCompute = "INSERT INTO StockStat (symbol, tr_id, coef_var, beta) " +
                    "WITH p AS (SELECT symbol, price_date, close, " +
                    "close / LAG(close) OVER (PARTITION BY symbol ORDER BY price_date) - 1 AS ret " +
                    "FROM Price WHERE price_date >= ? AND price_date <= ?), " +
                    "m AS (SELECT price_date, AVG(ret) AS mret FROM p WHERE ret IS NOT NULL GROUP BY price_date) " +
                    "SELECT p.symbol, CAST(? AS INTEGER), " +
                    "CAST(STDDEV_SAMP(p.close) / NULLIF(AVG(p.close), 0) AS DOUBLE PRECISION), " +
                    "CAST(COVAR_SAMP(p.ret, m.mret) / NULLIF(VAR_SAMP(m.mret) FILTER (WHERE p.ret IS NOT NULL), 0) AS DOUBLE PRECISION) " +
                    "FROM p LEFT JOIN m ON m.price_date = p.price_date GROUP BY p.symbol";
                PreparedStatement psCompute = conn.prepareStatement(sqlCompute);
                psCompute.setDate(1, java.sql.Date.valueOf(startDate));
                psCompute.setDate(2, java.sql.Date.valueOf(endDate));
                psCompute.setInt(3, trId);
                psCompute.executeUpdate();
            }

            System.out.println();
            System.out.println("Statistics from " + startDate + " to " + endDate);
            System.out.printf("%-8s %22s %12s%n", "Symbol", "Coef. of variation", "Beta");
            PreparedStatement psRead = conn.prepareStatement("SELECT coef_var, beta FROM StockStat WHERE tr_id = ? AND symbol = ?");
            for (int i = 0; i < symbols.size(); i++) {
                psRead.setInt(1, trId);
                psRead.setString(2, symbols.get(i));
                ResultSet rsRead = psRead.executeQuery();
                String covText = "n/a";
                String betaText = "n/a";
                if (rsRead.next()) {
                    double covValue = rsRead.getDouble("coef_var");
                    if (!rsRead.wasNull()) {
                        covText = String.format("%.4f", covValue);
                    }
                    double betaValue = rsRead.getDouble("beta");
                    if (!rsRead.wasNull()) {
                        betaText = String.format("%.4f", betaValue);
                    }
                }
                System.out.printf("%-8s %22s %12s%n", symbols.get(i), covText, betaText);
            }
            long elapsed = System.currentTimeMillis() - startTime;
            if (fromCache) {
                System.out.println("(read from the cache in " + elapsed + " ms)");
            } else {
                System.out.println("(computed in the database and saved in the cache, " + elapsed + " ms)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void showMatrix(List<String> allSymbols) {
        if (allSymbols.size() < 2) {
            System.out.println("You need at least two stocks for a matrix.");
            return;
        }
        // the matrix is only printed for the first 12 stocks so it fits on the screen
        List<String> symbols = new ArrayList<String>();
        for (int i = 0; i < allSymbols.size() && i < 12; i++) {
            symbols.add(allSymbols.get(i));
        }
        if (allSymbols.size() > 12) {
            System.out.println("Only the first 12 stocks are used so the matrix fits on the screen.");
        }
        int n = symbols.size();

        Connection conn = null;
        try {
            conn = Db.getConnection();
            printDataRange(conn);
            LocalDate startDate = Main.readDate("Start date (yyyy-MM-dd): ");
            LocalDate endDate = Main.readDate("End date (yyyy-MM-dd): ");
            if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
                System.out.println("Please type two valid dates, the start before the end.");
                return;
            }

            long startTime = System.currentTimeMillis();
            int trId = getTimeRangeId(conn, startDate, endDate);
            String marks = makeQuestionMarks(n);

            // how many pairs are already cached
            PreparedStatement psCount = conn.prepareStatement("SELECT COUNT(*) AS how_many FROM PairStat WHERE tr_id = ? " +
                "AND symbol_a IN (" + marks + ") AND symbol_b IN (" + marks + ")");
            psCount.setInt(1, trId);
            for (int i = 0; i < n; i++) {
                psCount.setString(2 + i, symbols.get(i));
                psCount.setString(2 + n + i, symbols.get(i));
            }
            ResultSet rsCount = psCount.executeQuery();
            rsCount.next();
            int cachedPairs = rsCount.getInt("how_many");
            int neededPairs = n * (n - 1) / 2;
            boolean fromCache = true;

            if (cachedPairs < neededPairs) {
                fromCache = false;
                String sqlCompute = "INSERT INTO PairStat (symbol_a, symbol_b, tr_id, covariance, correlation) " +
                    "WITH p AS (SELECT symbol, price_date, " +
                    "close / LAG(close) OVER (PARTITION BY symbol ORDER BY price_date) - 1 AS ret " +
                    "FROM Price WHERE price_date >= ? AND price_date <= ? AND symbol IN (" + marks + ")) " +
                    "SELECT a.symbol, b.symbol, CAST(? AS INTEGER), " +
                    "CAST(COVAR_SAMP(a.ret, b.ret) AS DOUBLE PRECISION), " +
                    "CAST(CASE WHEN CORR(a.ret, b.ret) IS NULL THEN NULL ELSE GREATEST(-1, LEAST(1, CORR(a.ret, b.ret))) END AS DOUBLE PRECISION) " +
                    "FROM p a JOIN p b ON a.price_date = b.price_date AND a.symbol < b.symbol " +
                    "WHERE a.ret IS NOT NULL AND b.ret IS NOT NULL " +
                    "GROUP BY a.symbol, b.symbol ON CONFLICT DO NOTHING";
                PreparedStatement psCompute = conn.prepareStatement(sqlCompute);
                psCompute.setDate(1, java.sql.Date.valueOf(startDate));
                psCompute.setDate(2, java.sql.Date.valueOf(endDate));
                for (int i = 0; i < n; i++) {
                    psCompute.setString(3 + i, symbols.get(i));
                }
                psCompute.setInt(3 + n, trId);
                psCompute.executeUpdate();
            }

            // read all pairs into two maps, the key is "A|B" in both orders
            Map<String, Double> covMap = new HashMap<String, Double>();
            Map<String, Double> corrMap = new HashMap<String, Double>();
            PreparedStatement psRead = conn.prepareStatement("SELECT symbol_a, symbol_b, covariance, correlation FROM PairStat WHERE tr_id = ? " +
                "AND symbol_a IN (" + marks + ") AND symbol_b IN (" + marks + ")");
            psRead.setInt(1, trId);
            for (int i = 0; i < n; i++) {
                psRead.setString(2 + i, symbols.get(i));
                psRead.setString(2 + n + i, symbols.get(i));
            }
            ResultSet rsRead = psRead.executeQuery();
            while (rsRead.next()) {
                String symbolA = rsRead.getString("symbol_a");
                String symbolB = rsRead.getString("symbol_b");
                double covValue = rsRead.getDouble("covariance");
                if (!rsRead.wasNull()) {
                    covMap.put(symbolA + "|" + symbolB, covValue);
                    covMap.put(symbolB + "|" + symbolA, covValue);
                }
                double corrValue = rsRead.getDouble("correlation");
                if (!rsRead.wasNull()) {
                    corrMap.put(symbolA + "|" + symbolB, corrValue);
                    corrMap.put(symbolB + "|" + symbolA, corrValue);
                }
            }

            // the diagonal of the covariance matrix is the variance of the stock itself
            String sqlVar = "WITH p AS (SELECT close / LAG(close) OVER (ORDER BY price_date) - 1 AS ret FROM Price " +
                "WHERE symbol = ? AND price_date >= ? AND price_date <= ?) SELECT VAR_SAMP(ret) AS var_value FROM p";
            PreparedStatement psVar = conn.prepareStatement(sqlVar);
            for (int i = 0; i < n; i++) {
                psVar.setString(1, symbols.get(i));
                psVar.setDate(2, java.sql.Date.valueOf(startDate));
                psVar.setDate(3, java.sql.Date.valueOf(endDate));
                ResultSet rsVar = psVar.executeQuery();
                rsVar.next();
                double varValue = rsVar.getDouble("var_value");
                if (!rsVar.wasNull()) {
                    covMap.put(symbols.get(i) + "|" + symbols.get(i), varValue);
                    corrMap.put(symbols.get(i) + "|" + symbols.get(i), 1.0);
                }
            }

            System.out.println();
            System.out.println("Covariance matrix of daily returns, " + startDate + " to " + endDate);
            System.out.printf("%-8s", "");
            for (int j = 0; j < n; j++) {
                System.out.printf("%12s", symbols.get(j));
            }
            System.out.println();
            for (int i = 0; i < n; i++) {
                System.out.printf("%-8s", symbols.get(i));
                for (int j = 0; j < n; j++) {
                    Double cell = covMap.get(symbols.get(i) + "|" + symbols.get(j));
                    if (cell == null) {
                        System.out.printf("%12s", "n/a");
                    } else {
                        System.out.printf("%12.3e", cell);
                    }
                }
                System.out.println();
            }

            System.out.println();
            System.out.println("Correlation matrix of daily returns");
            System.out.printf("%-8s", "");
            for (int j = 0; j < n; j++) {
                System.out.printf("%10s", symbols.get(j));
            }
            System.out.println();
            for (int i = 0; i < n; i++) {
                System.out.printf("%-8s", symbols.get(i));
                for (int j = 0; j < n; j++) {
                    Double cell = corrMap.get(symbols.get(i) + "|" + symbols.get(j));
                    if (cell == null) {
                        System.out.printf("%10s", "n/a");
                    } else {
                        System.out.printf("%10.4f", cell);
                    }
                }
                System.out.println();
            }

            long elapsed = System.currentTimeMillis() - startTime;
            if (fromCache) {
                System.out.println("(read from the cache in " + elapsed + " ms)");
            } else {
                System.out.println("(computed in the database and saved in the cache, " + elapsed + " ms)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // ---------------------------------------------------------------
    // prediction: straight line through the last 30 days, fitted inside the database
    // ---------------------------------------------------------------

    public static void predictFuture(List<String> symbols, List<Long> shares) {
        int daysAhead = Main.readInt("How many days into the future (1 to 365)? ");
        if (daysAhead < 1 || daysAhead > 365) {
            System.out.println("Please type a number from 1 to 365.");
            return;
        }

        int n = symbols.size();
        boolean[] hasData = new boolean[n];
        LocalDate[] latestDates = new LocalDate[n];
        double[] latestCloses = new double[n];
        LocalDate[] windowStarts = new LocalDate[n];
        double[] slopes = new double[n];
        double[] intercepts = new double[n];

        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psLatest = conn.prepareStatement("SELECT price_date, close FROM Price WHERE symbol = ? ORDER BY price_date DESC LIMIT 1");
            String sqlLine = "SELECT REGR_SLOPE(close, (price_date - CAST(? AS DATE))) AS slope, " +
                "REGR_INTERCEPT(close, (price_date - CAST(? AS DATE))) AS intercept, COUNT(*) AS how_many " +
                "FROM Price WHERE symbol = ? AND price_date >= ? AND price_date <= ?";
            PreparedStatement psLine = conn.prepareStatement(sqlLine);

            LocalDate overallLastDate = null;
            for (int i = 0; i < n; i++) {
                psLatest.setString(1, symbols.get(i));
                ResultSet rsLatest = psLatest.executeQuery();
                if (!rsLatest.next()) {
                    hasData[i] = false;
                    System.out.println("No price data for " + symbols.get(i) + ", it is left out.");
                    continue;
                }
                hasData[i] = true;
                latestDates[i] = rsLatest.getDate("price_date").toLocalDate();
                latestCloses[i] = rsLatest.getDouble("close");
                if (overallLastDate == null || latestDates[i].isAfter(overallLastDate)) {
                    overallLastDate = latestDates[i];
                }

                windowStarts[i] = latestDates[i].minusDays(30);
                psLine.setDate(1, java.sql.Date.valueOf(windowStarts[i]));
                psLine.setDate(2, java.sql.Date.valueOf(windowStarts[i]));
                psLine.setString(3, symbols.get(i));
                psLine.setDate(4, java.sql.Date.valueOf(windowStarts[i]));
                psLine.setDate(5, java.sql.Date.valueOf(latestDates[i]));
                ResultSet rsLine = psLine.executeQuery();
                rsLine.next();
                double slopeValue = rsLine.getDouble("slope");
                boolean slopeIsNull = rsLine.wasNull();
                double interceptValue = rsLine.getDouble("intercept");
                if (slopeIsNull || rsLine.wasNull() || rsLine.getInt("how_many") < 2) {
                    // not enough points for a line, so just repeat the last close
                    slopes[i] = 0;
                    intercepts[i] = latestCloses[i];
                } else {
                    slopes[i] = slopeValue;
                    intercepts[i] = interceptValue;
                }
            }

            if (overallLastDate == null) {
                System.out.println("None of the stocks has price data.");
                return;
            }

            double currentTotal = 0;
            for (int i = 0; i < n; i++) {
                if (hasData[i]) {
                    currentTotal = currentTotal + latestCloses[i] * shares.get(i);
                }
            }

            List<String> labels = new ArrayList<String>();
            List<Double> predictedTotals = new ArrayList<Double>();
            for (int day = 1; day <= daysAhead; day++) {
                LocalDate futureDate = overallLastDate.plusDays(day);
                double dayTotal = 0;
                for (int i = 0; i < n; i++) {
                    if (hasData[i]) {
                        long xValue = ChronoUnit.DAYS.between(windowStarts[i], futureDate);
                        double predictedPrice = intercepts[i] + slopes[i] * xValue;
                        if (predictedPrice < 0) {
                            predictedPrice = 0;
                        }
                        dayTotal = dayTotal + predictedPrice * shares.get(i);
                    }
                }
                labels.add(futureDate.toString());
                predictedTotals.add(dayTotal);
            }

            System.out.println();
            System.out.println("Prediction (straight line fitted on the last 30 days of each stock)");
            System.out.printf("Value at latest prices (%s): %.2f%n", overallLastDate, currentTotal);
            System.out.println("Predicted value for each future day:");
            printPlot(labels, predictedTotals, 30);
            System.out.printf("Predicted value on %s: %.2f%n", labels.get(labels.size() - 1), predictedTotals.get(predictedTotals.size() - 1));
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // ---------------------------------------------------------------
    // new price data
    // ---------------------------------------------------------------

    public static void addNewPrice() {
        String symbolInput = Main.readText("Stock symbol: ").toUpperCase();
        LocalDate dateInput = Main.readDate("Date (yyyy-MM-dd): ");
        if (dateInput == null) {
            System.out.println("That is not a valid date.");
            return;
        }
        BigDecimal openInput = Main.readDecimal("Open price: ", 4);
        BigDecimal highInput = Main.readDecimal("High price: ", 4);
        BigDecimal lowInput = Main.readDecimal("Low price: ", 4);
        BigDecimal closeInput = Main.readDecimal("Close price: ", 4);
        long volumeInput = Main.readLong("Volume: ");

        if (openInput == null || highInput == null || lowInput == null || closeInput == null || volumeInput < 0) {
            System.out.println("Please type valid numbers.");
            return;
        }
        if (openInput.signum() <= 0 || highInput.signum() <= 0 || lowInput.signum() <= 0 || closeInput.signum() <= 0) {
            System.out.println("Prices must be greater than 0.");
            return;
        }
        if (lowInput.compareTo(highInput) > 0 || openInput.compareTo(lowInput) < 0 || openInput.compareTo(highInput) > 0 ||
            closeInput.compareTo(lowInput) < 0 || closeInput.compareTo(highInput) > 0) {
            System.out.println("Open and close must be between low and high.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            PreparedStatement psStock = conn.prepareStatement("SELECT symbol FROM Stock WHERE symbol = ?");
            psStock.setString(1, symbolInput);
            ResultSet rsStock = psStock.executeQuery();
            if (!rsStock.next()) {
                conn.rollback();
                System.out.println("There is no stock with symbol " + symbolInput + ".");
                return;
            }

            // new data wins over old data for the same stock and date
            String sqlInsert = "INSERT INTO NewPrice (symbol, price_date, open, high, low, close, volume) VALUES (?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (symbol, price_date) DO UPDATE SET open = EXCLUDED.open, high = EXCLUDED.high, " +
                "low = EXCLUDED.low, close = EXCLUDED.close, volume = EXCLUDED.volume";
            PreparedStatement psInsert = conn.prepareStatement(sqlInsert);
            psInsert.setString(1, symbolInput);
            psInsert.setDate(2, java.sql.Date.valueOf(dateInput));
            psInsert.setBigDecimal(3, openInput);
            psInsert.setBigDecimal(4, highInput);
            psInsert.setBigDecimal(5, lowInput);
            psInsert.setBigDecimal(6, closeInput);
            psInsert.setLong(7, volumeInput);
            psInsert.executeUpdate();

            // the cached statistics of every range that contains this date are not correct any more
            // (the market return changes too, so all Beta values of that range are deleted)
            String sqlStock = "DELETE FROM StockStat WHERE tr_id IN (SELECT tr_id FROM TimeRange WHERE start_date <= ? AND end_date >= ?)";
            PreparedStatement psStockStat = conn.prepareStatement(sqlStock);
            psStockStat.setDate(1, java.sql.Date.valueOf(dateInput));
            psStockStat.setDate(2, java.sql.Date.valueOf(dateInput));
            int deletedStock = psStockStat.executeUpdate();

            String sqlPair = "DELETE FROM PairStat WHERE (symbol_a = ? OR symbol_b = ?) AND " +
                "tr_id IN (SELECT tr_id FROM TimeRange WHERE start_date <= ? AND end_date >= ?)";
            PreparedStatement psPairStat = conn.prepareStatement(sqlPair);
            psPairStat.setString(1, symbolInput);
            psPairStat.setString(2, symbolInput);
            psPairStat.setDate(3, java.sql.Date.valueOf(dateInput));
            psPairStat.setDate(4, java.sql.Date.valueOf(dateInput));
            int deletedPair = psPairStat.executeUpdate();

            conn.commit();
            System.out.println("New price saved for " + symbolInput + " on " + dateInput + ".");
            System.out.println("Cleared " + deletedStock + " cached stock statistics and " + deletedPair + " cached pair statistics.");
        } catch (Exception e) {
            try {
                if (conn != null) {
                    conn.rollback();
                }
            } catch (Exception e2) {
                System.out.println("Rollback problem: " + e2.getMessage());
            }
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // ---------------------------------------------------------------
    // CSV import. Header of the real file: Timestamp,Open,High,Low,Close,Volume,Code
    // ---------------------------------------------------------------

    public static void importHistoricalCsv() {
        String filePath = Main.readText("Path of the CSV file: ");
        BufferedReader reader = null;
        Connection conn = null;
        try {
            reader = new BufferedReader(new FileReader(filePath));
            String headerLine = reader.readLine();
            if (headerLine == null) {
                System.out.println("The file is empty.");
                return;
            }
            headerLine = headerLine.replace("﻿", "");
            String[] headerParts = headerLine.split(",");

            // find the column of each field by its name in the header
            int dateColumn = -1;
            int openColumn = -1;
            int highColumn = -1;
            int lowColumn = -1;
            int closeColumn = -1;
            int volumeColumn = -1;
            int symbolColumn = -1;
            for (int i = 0; i < headerParts.length; i++) {
                String columnName = headerParts[i].trim().toLowerCase();
                if (columnName.equals("timestamp") || columnName.equals("date")) {
                    dateColumn = i;
                } else if (columnName.equals("open")) {
                    openColumn = i;
                } else if (columnName.equals("high")) {
                    highColumn = i;
                } else if (columnName.equals("low")) {
                    lowColumn = i;
                } else if (columnName.equals("close")) {
                    closeColumn = i;
                } else if (columnName.equals("volume")) {
                    volumeColumn = i;
                } else if (columnName.equals("code") || columnName.equals("symbol")) {
                    symbolColumn = i;
                }
            }
            if (dateColumn < 0 || openColumn < 0 || highColumn < 0 || lowColumn < 0 || closeColumn < 0 || volumeColumn < 0 || symbolColumn < 0) {
                System.out.println("The header must have these columns: Timestamp, Open, High, Low, Close, Volume, Code");
                System.out.println("Header found: " + headerLine);
                return;
            }

            conn = Db.getConnection();
            conn.setAutoCommit(false);

            ResultSet rsBefore = conn.createStatement().executeQuery("SELECT COUNT(*) AS how_many FROM HistoricalPrice");
            rsBefore.next();
            long rowsBefore = rsBefore.getLong("how_many");

            PreparedStatement psStock = conn.prepareStatement("INSERT INTO Stock (symbol) VALUES (?) ON CONFLICT (symbol) DO NOTHING");
            String sqlPrice = "INSERT INTO HistoricalPrice (symbol, price_date, open, high, low, close, volume) VALUES (?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (symbol, price_date) DO NOTHING";
            PreparedStatement psPrice = conn.prepareStatement(sqlPrice);

            HashSet<String> knownSymbols = new HashSet<String>();
            Map<String, Integer> skipReasons = new HashMap<String, Integer>();
            List<String> skipExamples = new ArrayList<String>();
            long linesRead = 0;
            long validRows = 0;
            long skippedRows = 0;
            int inBatch = 0;
            System.out.println("Importing, this can take a minute...");

            String line = reader.readLine();
            while (line != null) {
                linesRead++;
                if (line.trim().length() == 0) {
                    line = reader.readLine();
                    continue;
                }
                String[] parts = line.split(",", -1);
                String reason = null;

                if (parts.length < headerParts.length) {
                    reason = "too few columns";
                }

                String symbolText = "";
                java.sql.Date priceDate = null;
                BigDecimal openValue = null;
                BigDecimal highValue = null;
                BigDecimal lowValue = null;
                BigDecimal closeValue = null;
                long volumeValue = 0;

                if (reason == null) {
                    symbolText = parts[symbolColumn].trim().toUpperCase();
                    String dateText = parts[dateColumn].trim();
                    String openText = parts[openColumn].trim();
                    String highText = parts[highColumn].trim();
                    String lowText = parts[lowColumn].trim();
                    String closeText = parts[closeColumn].trim();
                    String volumeText = parts[volumeColumn].trim();
                    if (symbolText.length() == 0 || dateText.length() == 0 || openText.length() == 0 || highText.length() == 0 ||
                        lowText.length() == 0 || closeText.length() == 0 || volumeText.length() == 0) {
                        reason = "missing value";
                    } else if (symbolText.length() > 10) {
                        reason = "symbol too long";
                    } else {
                        try {
                            if (dateText.length() > 10) {
                                dateText = dateText.substring(0, 10);
                            }
                            priceDate = java.sql.Date.valueOf(dateText);
                            openValue = new BigDecimal(openText);
                            highValue = new BigDecimal(highText);
                            lowValue = new BigDecimal(lowText);
                            closeValue = new BigDecimal(closeText);
                            volumeValue = Long.parseLong(volumeText);
                        } catch (Exception e) {
                            reason = "not a valid date or number";
                        }
                    }
                }

                // same rules as the CHECK constraints of HistoricalPrice
                if (reason == null) {
                    if (openValue.signum() <= 0 || highValue.signum() <= 0 || lowValue.signum() <= 0 || closeValue.signum() <= 0) {
                        reason = "price is 0 or negative";
                    } else if (lowValue.compareTo(highValue) > 0) {
                        reason = "low is bigger than high";
                    } else if (openValue.compareTo(lowValue) < 0 || openValue.compareTo(highValue) > 0 ||
                        closeValue.compareTo(lowValue) < 0 || closeValue.compareTo(highValue) > 0) {
                        reason = "open or close outside low-high";
                    } else if (volumeValue < 0) {
                        reason = "negative volume";
                    }
                }

                if (reason != null) {
                    skippedRows++;
                    if (skipReasons.containsKey(reason)) {
                        skipReasons.put(reason, skipReasons.get(reason) + 1);
                    } else {
                        skipReasons.put(reason, 1);
                    }
                    if (skipExamples.size() < 10) {
                        skipExamples.add("line " + (linesRead + 1) + " (" + reason + "): " + line);
                    }
                } else {
                    validRows++;
                    if (!knownSymbols.contains(symbolText)) {
                        psStock.setString(1, symbolText);
                        psStock.executeUpdate();
                        knownSymbols.add(symbolText);
                    }
                    psPrice.setString(1, symbolText);
                    psPrice.setDate(2, priceDate);
                    psPrice.setBigDecimal(3, openValue);
                    psPrice.setBigDecimal(4, highValue);
                    psPrice.setBigDecimal(5, lowValue);
                    psPrice.setBigDecimal(6, closeValue);
                    psPrice.setLong(7, volumeValue);
                    psPrice.addBatch();
                    inBatch++;
                    if (inBatch >= 5000) {
                        psPrice.executeBatch();
                        inBatch = 0;
                    }
                }

                if (linesRead % 100000 == 0) {
                    System.out.println("  " + linesRead + " lines read...");
                }
                line = reader.readLine();
            }
            if (inBatch > 0) {
                psPrice.executeBatch();
            }

            // old cached statistics are not valid any more
            conn.createStatement().executeUpdate("DELETE FROM PairStat");
            conn.createStatement().executeUpdate("DELETE FROM StockStat");
            conn.commit();

            ResultSet rsAfter = conn.createStatement().executeQuery("SELECT COUNT(*) AS how_many FROM HistoricalPrice");
            rsAfter.next();
            long rowsAfter = rsAfter.getLong("how_many");

            System.out.println();
            System.out.println("Import finished.");
            System.out.println("Data lines read:        " + linesRead);
            System.out.println("Rows inserted:          " + (rowsAfter - rowsBefore));
            System.out.println("Duplicates ignored:     " + (validRows - (rowsAfter - rowsBefore)));
            System.out.println("Rows skipped (dirty):   " + skippedRows);
            System.out.println("Stocks in the file:     " + knownSymbols.size());
            for (String oneReason : skipReasons.keySet()) {
                System.out.println("  skipped because " + oneReason + ": " + skipReasons.get(oneReason));
            }
            for (int i = 0; i < skipExamples.size(); i++) {
                System.out.println("  " + skipExamples.get(i));
            }
        } catch (Exception e) {
            try {
                if (conn != null) {
                    conn.rollback();
                }
            } catch (Exception e2) {
                System.out.println("Rollback problem: " + e2.getMessage());
            }
            System.out.println("Import failed, nothing was saved: " + e.getMessage());
        } finally {
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (Exception e) {
                System.out.println("Could not close the file: " + e.getMessage());
            }
            Db.closeConnection(conn);
        }
    }
}
