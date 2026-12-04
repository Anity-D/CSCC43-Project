package cs.toronto.edu;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class PortfolioService {

    public static void portfoliosMenu(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            List<Integer> portfolioIds = new ArrayList<Integer>();
            List<String> portfolioNames = new ArrayList<String>();

            System.out.println();
            System.out.println("=== My portfolios ===");
            Connection conn = null;
            try {
                conn = Db.getConnection();
                String sqlString = "SELECT c.cid, c.name, p.cash_balance FROM Collection c " +
                    "JOIN Portfolio p ON p.cid = c.cid WHERE c.owner = ? ORDER BY c.cid";
                PreparedStatement ps = conn.prepareStatement(sqlString);
                ps.setString(1, me);
                ResultSet rs = ps.executeQuery();
                System.out.printf("%-4s %-30s %15s%n", "#", "Name", "Cash");
                while (rs.next()) {
                    portfolioIds.add(rs.getInt("cid"));
                    portfolioNames.add(rs.getString("name"));
                    System.out.printf("%-4d %-30s %15s%n", portfolioIds.size(), rs.getString("name"), rs.getBigDecimal("cash_balance").toPlainString());
                }
                if (portfolioIds.size() == 0) {
                    System.out.println("(you have no portfolios yet)");
                }
            } catch (Exception e) {
                System.out.println("Error: " + e.getMessage());
            } finally {
                Db.closeConnection(conn);
            }

            System.out.println();
            System.out.println("1. Open a portfolio");
            System.out.println("2. Create a portfolio");
            System.out.println("3. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                if (portfolioIds.size() == 0) {
                    System.out.println("Create a portfolio first.");
                } else {
                    int number = Main.readInt("Portfolio number: ");
                    if (number < 1 || number > portfolioIds.size()) {
                        System.out.println("No portfolio with that number.");
                    } else {
                        portfolioMenu(me, portfolioIds.get(number - 1), portfolioNames.get(number - 1));
                    }
                }
            } else if (choice == 2) {
                createPortfolio(me);
            } else if (choice == 3) {
                keepGoing = false;
            } else {
                System.out.println("Please type 1, 2 or 3.");
            }
        }
    }

    public static void createPortfolio(String me) {
        String portfolioName = Main.readText("Name of the new portfolio: ");
        if (portfolioName.length() == 0 || portfolioName.length() > 100) {
            System.out.println("The name must have 1 to 100 characters.");
            return;
        }
        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            // first the general Collection row, then the Portfolio row with the same cid
            String sqlCollection = "INSERT INTO Collection (name, owner) VALUES (?, ?) RETURNING cid";
            PreparedStatement psCollection = conn.prepareStatement(sqlCollection);
            psCollection.setString(1, portfolioName);
            psCollection.setString(2, me);
            ResultSet rs = psCollection.executeQuery();
            rs.next();
            int newCid = rs.getInt("cid");

            PreparedStatement psPortfolio = conn.prepareStatement("INSERT INTO Portfolio (cid) VALUES (?)");
            psPortfolio.setInt(1, newCid);
            psPortfolio.executeUpdate();

            conn.commit();
            System.out.println("Portfolio created (cash balance starts at 0.00).");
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

    public static void portfolioMenu(String me, int portfolioId, String portfolioName) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Portfolio: " + portfolioName + " ===");
            System.out.println("1. View holdings, value and performance");
            System.out.println("2. Deposit cash");
            System.out.println("3. Withdraw cash");
            System.out.println("4. Buy stock");
            System.out.println("5. Sell stock");
            System.out.println("6. Transfer cash to another of my portfolios");
            System.out.println("7. Transaction history");
            System.out.println("8. Analyze (history, statistics, prediction)");
            System.out.println("9. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                viewPortfolio(portfolioId, portfolioName);
            } else if (choice == 2) {
                changeCash(portfolioId, true);
            } else if (choice == 3) {
                changeCash(portfolioId, false);
            } else if (choice == 4) {
                buyStock(portfolioId);
            } else if (choice == 5) {
                sellStock(portfolioId);
            } else if (choice == 6) {
                transferCash(me, portfolioId);
            } else if (choice == 7) {
                showTransactions(portfolioId);
            } else if (choice == 8) {
                List<String> symbols = new ArrayList<String>();
                List<Long> shares = new ArrayList<Long>();
                StockService.loadHoldings(portfolioId, symbols, shares);
                StockService.analysisMenu("portfolio " + portfolioName, symbols, shares);
            } else if (choice == 9) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 9.");
            }
        }
    }

    // next transaction number for this portfolio (the portfolio row must be locked already)
    public static int getNextTxnNo(Connection conn, int portfolioId) throws Exception {
        PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(txn_no), 0) + 1 AS next_no FROM Transaction WHERE cid = ?");
        ps.setInt(1, portfolioId);
        ResultSet rs = ps.executeQuery();
        rs.next();
        return rs.getInt("next_no");
    }

    public static void viewPortfolio(int portfolioId, String portfolioName) {
        System.out.println();
        System.out.println("--- Holdings of " + portfolioName + " ---");
        BigDecimal stocksValue = StockService.showHoldings(portfolioId);

        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psCash = conn.prepareStatement("SELECT cash_balance FROM Portfolio WHERE cid = ?");
            psCash.setInt(1, portfolioId);
            ResultSet rsCash = psCash.executeQuery();
            rsCash.next();
            BigDecimal cash = rsCash.getBigDecimal("cash_balance");

            // money put in = deposits - withdrawals (transfers count too)
            String sqlNet = "SELECT COALESCE(SUM(CASE WHEN txn_type = 'deposit' THEN amount " +
                "WHEN txn_type = 'withdraw' THEN -amount ELSE 0 END), 0) AS net_in FROM Transaction WHERE cid = ?";
            PreparedStatement psNet = conn.prepareStatement(sqlNet);
            psNet.setInt(1, portfolioId);
            ResultSet rsNet = psNet.executeQuery();
            rsNet.next();
            BigDecimal netIn = rsNet.getBigDecimal("net_in");

            BigDecimal totalValue = cash.add(stocksValue);
            System.out.println();
            System.out.println("Cash balance:           " + cash.toPlainString());
            System.out.println("Stocks market value:    " + stocksValue.setScale(2, RoundingMode.HALF_UP).toPlainString());
            System.out.println("Total portfolio value:  " + totalValue.setScale(2, RoundingMode.HALF_UP).toPlainString());
            System.out.println("Net cash put in:        " + netIn.toPlainString());
            BigDecimal gain = totalValue.subtract(netIn);
            if (netIn.compareTo(BigDecimal.ZERO) > 0) {
                double gainPercent = gain.doubleValue() / netIn.doubleValue() * 100.0;
                System.out.printf("Gain / loss:            %s (%+.2f%%)%n", gain.setScale(2, RoundingMode.HALF_UP).toPlainString(), gainPercent);
            } else {
                System.out.println("Gain / loss:            " + gain.setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // deposit = true adds cash, deposit = false takes cash out
    public static void changeCash(int portfolioId, boolean deposit) {
        String word = "Withdraw";
        if (deposit) {
            word = "Deposit";
        }
        BigDecimal amount = Main.readDecimal(word + " amount: ", 2);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            System.out.println("Please type a positive amount.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            // lock the portfolio row so nobody else changes it at the same time
            PreparedStatement psLock = conn.prepareStatement("SELECT cash_balance FROM Portfolio WHERE cid = ? FOR UPDATE");
            psLock.setInt(1, portfolioId);
            ResultSet rsLock = psLock.executeQuery();
            rsLock.next();
            BigDecimal cash = rsLock.getBigDecimal("cash_balance");

            if (!deposit && cash.compareTo(amount) < 0) {
                conn.rollback();
                System.out.println("Not enough cash. Balance is " + cash.toPlainString() + ".");
                return;
            }

            BigDecimal newCash = cash.add(amount);
            String txnType = "deposit";
            if (!deposit) {
                newCash = cash.subtract(amount);
                txnType = "withdraw";
            }

            PreparedStatement psUpdate = conn.prepareStatement("UPDATE Portfolio SET cash_balance = ? WHERE cid = ?");
            psUpdate.setBigDecimal(1, newCash);
            psUpdate.setInt(2, portfolioId);
            psUpdate.executeUpdate();

            int txnNo = getNextTxnNo(conn, portfolioId);
            String sqlInsert = "INSERT INTO Transaction (cid, txn_no, txn_type, amount) VALUES (?, ?, ?, ?)";
            PreparedStatement psInsert = conn.prepareStatement(sqlInsert);
            psInsert.setInt(1, portfolioId);
            psInsert.setInt(2, txnNo);
            psInsert.setString(3, txnType);
            psInsert.setBigDecimal(4, amount);
            psInsert.executeUpdate();

            conn.commit();
            System.out.println(word + " done. New cash balance: " + newCash.toPlainString());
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

    public static void buyStock(int portfolioId) {
        String symbolInput = Main.readText("Stock symbol to buy: ").toUpperCase();
        long sharesToBuy = Main.readLong("Number of shares: ");
        if (symbolInput.length() == 0 || sharesToBuy <= 0) {
            System.out.println("Please type a symbol and a positive number of shares.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            PreparedStatement psLock = conn.prepareStatement("SELECT cash_balance FROM Portfolio WHERE cid = ? FOR UPDATE");
            psLock.setInt(1, portfolioId);
            ResultSet rsLock = psLock.executeQuery();
            rsLock.next();
            BigDecimal cash = rsLock.getBigDecimal("cash_balance");

            // the price is the latest close (old data + new data together)
            String sqlPrice = "SELECT close, price_date FROM Price WHERE symbol = ? ORDER BY price_date DESC LIMIT 1";
            PreparedStatement psPrice = conn.prepareStatement(sqlPrice);
            psPrice.setString(1, symbolInput);
            ResultSet rsPrice = psPrice.executeQuery();
            if (!rsPrice.next()) {
                conn.rollback();
                System.out.println("There is no price data for " + symbolInput + ".");
                return;
            }
            BigDecimal price = rsPrice.getBigDecimal("close");
            String priceDate = rsPrice.getString("price_date");

            BigDecimal amount = price.multiply(new BigDecimal(sharesToBuy)).setScale(2, RoundingMode.HALF_UP);
            if (amount.compareTo(BigDecimal.ZERO) <= 0 || amount.compareTo(new BigDecimal("9999999999999")) > 0) {
                conn.rollback();
                System.out.println("That amount is not allowed.");
                return;
            }
            if (cash.compareTo(amount) < 0) {
                conn.rollback();
                System.out.println("Not enough cash. You need " + amount.toPlainString() + " but have " + cash.toPlainString() + ".");
                return;
            }

            // take the cash
            PreparedStatement psCash = conn.prepareStatement("UPDATE Portfolio SET cash_balance = cash_balance - ? WHERE cid = ?");
            psCash.setBigDecimal(1, amount);
            psCash.setInt(2, portfolioId);
            psCash.executeUpdate();

            // add the shares
            PreparedStatement psHave = conn.prepareStatement("SELECT shares FROM Contains WHERE cid = ? AND symbol = ?");
            psHave.setInt(1, portfolioId);
            psHave.setString(2, symbolInput);
            ResultSet rsHave = psHave.executeQuery();
            if (rsHave.next()) {
                long oldShares = rsHave.getLong("shares");
                PreparedStatement psUpdate = conn.prepareStatement("UPDATE Contains SET shares = ? WHERE cid = ? AND symbol = ?");
                psUpdate.setLong(1, oldShares + sharesToBuy);
                psUpdate.setInt(2, portfolioId);
                psUpdate.setString(3, symbolInput);
                psUpdate.executeUpdate();
            } else {
                PreparedStatement psInsertShares = conn.prepareStatement("INSERT INTO Contains (cid, symbol, shares) VALUES (?, ?, ?)");
                psInsertShares.setInt(1, portfolioId);
                psInsertShares.setString(2, symbolInput);
                psInsertShares.setLong(3, sharesToBuy);
                psInsertShares.executeUpdate();
            }

            // write the transaction
            int txnNo = getNextTxnNo(conn, portfolioId);
            String sqlTxn = "INSERT INTO Transaction (cid, txn_no, txn_type, amount, shares, price, symbol) VALUES (?, ?, 'buy', ?, ?, ?, ?)";
            PreparedStatement psTxn = conn.prepareStatement(sqlTxn);
            psTxn.setInt(1, portfolioId);
            psTxn.setInt(2, txnNo);
            psTxn.setBigDecimal(3, amount);
            psTxn.setLong(4, sharesToBuy);
            psTxn.setBigDecimal(5, price);
            psTxn.setString(6, symbolInput);
            psTxn.executeUpdate();

            conn.commit();
            System.out.println("Bought " + sharesToBuy + " shares of " + symbolInput + " at " + price.toPlainString() +
                " (close of " + priceDate + "). Total cost: " + amount.toPlainString());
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

    public static void sellStock(int portfolioId) {
        String symbolInput = Main.readText("Stock symbol to sell: ").toUpperCase();
        long sharesToSell = Main.readLong("Number of shares: ");
        if (symbolInput.length() == 0 || sharesToSell <= 0) {
            System.out.println("Please type a symbol and a positive number of shares.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            PreparedStatement psLock = conn.prepareStatement("SELECT cash_balance FROM Portfolio WHERE cid = ? FOR UPDATE");
            psLock.setInt(1, portfolioId);
            psLock.executeQuery();

            PreparedStatement psHave = conn.prepareStatement("SELECT shares FROM Contains WHERE cid = ? AND symbol = ?");
            psHave.setInt(1, portfolioId);
            psHave.setString(2, symbolInput);
            ResultSet rsHave = psHave.executeQuery();
            if (!rsHave.next()) {
                conn.rollback();
                System.out.println("You do not own " + symbolInput + " in this portfolio.");
                return;
            }
            long oldShares = rsHave.getLong("shares");
            if (oldShares < sharesToSell) {
                conn.rollback();
                System.out.println("You only have " + oldShares + " shares of " + symbolInput + ".");
                return;
            }

            String sqlPrice = "SELECT close, price_date FROM Price WHERE symbol = ? ORDER BY price_date DESC LIMIT 1";
            PreparedStatement psPrice = conn.prepareStatement(sqlPrice);
            psPrice.setString(1, symbolInput);
            ResultSet rsPrice = psPrice.executeQuery();
            if (!rsPrice.next()) {
                conn.rollback();
                System.out.println("There is no price data for " + symbolInput + ".");
                return;
            }
            BigDecimal price = rsPrice.getBigDecimal("close");
            String priceDate = rsPrice.getString("price_date");
            BigDecimal amount = price.multiply(new BigDecimal(sharesToSell)).setScale(2, RoundingMode.HALF_UP);
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                conn.rollback();
                System.out.println("That amount is too small to sell.");
                return;
            }

            // remove the shares (the row must go away when it reaches 0)
            if (oldShares == sharesToSell) {
                PreparedStatement psDelete = conn.prepareStatement("DELETE FROM Contains WHERE cid = ? AND symbol = ?");
                psDelete.setInt(1, portfolioId);
                psDelete.setString(2, symbolInput);
                psDelete.executeUpdate();
            } else {
                PreparedStatement psUpdate = conn.prepareStatement("UPDATE Contains SET shares = ? WHERE cid = ? AND symbol = ?");
                psUpdate.setLong(1, oldShares - sharesToSell);
                psUpdate.setInt(2, portfolioId);
                psUpdate.setString(3, symbolInput);
                psUpdate.executeUpdate();
            }

            // add the cash
            PreparedStatement psCash = conn.prepareStatement("UPDATE Portfolio SET cash_balance = cash_balance + ? WHERE cid = ?");
            psCash.setBigDecimal(1, amount);
            psCash.setInt(2, portfolioId);
            psCash.executeUpdate();

            int txnNo = getNextTxnNo(conn, portfolioId);
            String sqlTxn = "INSERT INTO Transaction (cid, txn_no, txn_type, amount, shares, price, symbol) VALUES (?, ?, 'sell', ?, ?, ?, ?)";
            PreparedStatement psTxn = conn.prepareStatement(sqlTxn);
            psTxn.setInt(1, portfolioId);
            psTxn.setInt(2, txnNo);
            psTxn.setBigDecimal(3, amount);
            psTxn.setLong(4, sharesToSell);
            psTxn.setBigDecimal(5, price);
            psTxn.setString(6, symbolInput);
            psTxn.executeUpdate();

            conn.commit();
            System.out.println("Sold " + sharesToSell + " shares of " + symbolInput + " at " + price.toPlainString() +
                " (close of " + priceDate + "). Cash received: " + amount.toPlainString());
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

    public static void transferCash(String me, int fromPortfolioId) {
        // list my other portfolios
        List<Integer> otherIds = new ArrayList<Integer>();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlList = "SELECT c.cid, c.name, p.cash_balance FROM Collection c JOIN Portfolio p ON p.cid = c.cid " +
                "WHERE c.owner = ? AND c.cid <> ? ORDER BY c.cid";
            PreparedStatement psList = conn.prepareStatement(sqlList);
            psList.setString(1, me);
            psList.setInt(2, fromPortfolioId);
            ResultSet rsList = psList.executeQuery();
            while (rsList.next()) {
                otherIds.add(rsList.getInt("cid"));
                System.out.println(otherIds.size() + ". " + rsList.getString("name") + "  (cash " + rsList.getBigDecimal("cash_balance").toPlainString() + ")");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            return;
        } finally {
            Db.closeConnection(conn);
        }
        if (otherIds.size() == 0) {
            System.out.println("You have no other portfolio to transfer to.");
            return;
        }

        int number = Main.readInt("Transfer to which portfolio (number, 0 to cancel): ");
        if (number < 1 || number > otherIds.size()) {
            return;
        }
        int toPortfolioId = otherIds.get(number - 1);
        BigDecimal amount = Main.readDecimal("Amount to transfer: ", 2);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            System.out.println("Please type a positive amount.");
            return;
        }

        conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            // lock both portfolios, always the smaller cid first so two transfers cannot block each other
            PreparedStatement psLock = conn.prepareStatement("SELECT cid, cash_balance FROM Portfolio WHERE cid IN (?, ?) ORDER BY cid FOR UPDATE");
            psLock.setInt(1, fromPortfolioId);
            psLock.setInt(2, toPortfolioId);
            ResultSet rsLock = psLock.executeQuery();
            BigDecimal fromCash = BigDecimal.ZERO;
            while (rsLock.next()) {
                if (rsLock.getInt("cid") == fromPortfolioId) {
                    fromCash = rsLock.getBigDecimal("cash_balance");
                }
            }
            if (fromCash.compareTo(amount) < 0) {
                conn.rollback();
                System.out.println("Not enough cash. Balance is " + fromCash.toPlainString() + ".");
                return;
            }

            PreparedStatement psTake = conn.prepareStatement("UPDATE Portfolio SET cash_balance = cash_balance - ? WHERE cid = ?");
            psTake.setBigDecimal(1, amount);
            psTake.setInt(2, fromPortfolioId);
            psTake.executeUpdate();

            PreparedStatement psGive = conn.prepareStatement("UPDATE Portfolio SET cash_balance = cash_balance + ? WHERE cid = ?");
            psGive.setBigDecimal(1, amount);
            psGive.setInt(2, toPortfolioId);
            psGive.executeUpdate();

            // two rows: a withdraw in the first portfolio and a deposit in the second
            String sqlTxn = "INSERT INTO Transaction (cid, txn_no, txn_type, amount, counterpart_cid) VALUES (?, ?, ?, ?, ?)";
            int fromTxnNo = getNextTxnNo(conn, fromPortfolioId);
            PreparedStatement psOut = conn.prepareStatement(sqlTxn);
            psOut.setInt(1, fromPortfolioId);
            psOut.setInt(2, fromTxnNo);
            psOut.setString(3, "withdraw");
            psOut.setBigDecimal(4, amount);
            psOut.setInt(5, toPortfolioId);
            psOut.executeUpdate();

            int toTxnNo = getNextTxnNo(conn, toPortfolioId);
            PreparedStatement psIn = conn.prepareStatement(sqlTxn);
            psIn.setInt(1, toPortfolioId);
            psIn.setInt(2, toTxnNo);
            psIn.setString(3, "deposit");
            psIn.setBigDecimal(4, amount);
            psIn.setInt(5, fromPortfolioId);
            psIn.executeUpdate();

            conn.commit();
            System.out.println("Transferred " + amount.toPlainString() + " successfully.");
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

    public static void showTransactions(int portfolioId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT txn_no, txn_type, amount, symbol, shares, price, counterpart_cid, executed_at " +
                "FROM Transaction WHERE cid = ? ORDER BY txn_no DESC LIMIT 50";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setInt(1, portfolioId);
            ResultSet rs = ps.executeQuery();
            System.out.println();
            System.out.println("--- Transactions (latest 50) ---");
            System.out.printf("%-5s %-9s %14s %-8s %8s %10s %-10s %s%n", "No", "Type", "Amount", "Symbol", "Shares", "Price", "Other pf", "Time");
            int count = 0;
            while (rs.next()) {
                count++;
                String symbolText = rs.getString("symbol");
                if (symbolText == null) {
                    symbolText = "-";
                }
                String sharesText = rs.getString("shares");
                if (sharesText == null) {
                    sharesText = "-";
                }
                String priceText = rs.getString("price");
                if (priceText == null) {
                    priceText = "-";
                }
                String otherText = rs.getString("counterpart_cid");
                if (otherText == null) {
                    otherText = "-";
                }
                System.out.printf("%-5d %-9s %14s %-8s %8s %10s %-10s %s%n", rs.getInt("txn_no"), rs.getString("txn_type"),
                    rs.getBigDecimal("amount").toPlainString(), symbolText, sharesText, priceText, otherText,
                    rs.getString("executed_at"));
            }
            if (count == 0) {
                System.out.println("(no transactions yet)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }
}
