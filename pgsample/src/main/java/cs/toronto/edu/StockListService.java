package cs.toronto.edu;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class StockListService {

    public static void stockListsMenu(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Stock lists ===");
            System.out.println("1. My stock lists");
            System.out.println("2. Lists I can see (shared with me or public)");
            System.out.println("3. Create a stock list");
            System.out.println("4. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                myListsScreen(me);
            } else if (choice == 2) {
                visibleListsScreen(me);
            } else if (choice == 3) {
                createStockList(me);
            } else if (choice == 4) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 4.");
            }
        }
    }

    public static void createStockList(String me) {
        String listName = Main.readText("Name of the new stock list: ");
        if (listName.length() == 0 || listName.length() > 100) {
            System.out.println("The name must have 1 to 100 characters.");
            return;
        }
        String publicAnswer = Main.readText("Make it public? (y/n, default n): ");
        boolean makePublic = publicAnswer.equalsIgnoreCase("y");

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            String sqlCollection = "INSERT INTO Collection (name, owner) VALUES (?, ?) RETURNING cid";
            PreparedStatement psCollection = conn.prepareStatement(sqlCollection);
            psCollection.setString(1, listName);
            psCollection.setString(2, me);
            ResultSet rs = psCollection.executeQuery();
            rs.next();
            int newCid = rs.getInt("cid");

            PreparedStatement psList = conn.prepareStatement("INSERT INTO StockList (cid, is_public) VALUES (?, ?)");
            psList.setInt(1, newCid);
            psList.setBoolean(2, makePublic);
            psList.executeUpdate();

            conn.commit();
            System.out.println("Stock list created.");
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
    // lists I own
    // ---------------------------------------------------------------

    public static void myListsScreen(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            List<Integer> listIds = new ArrayList<Integer>();
            List<String> listNames = new ArrayList<String>();

            System.out.println();
            System.out.println("--- My stock lists ---");
            Connection conn = null;
            try {
                conn = Db.getConnection();
                String sqlString = "SELECT c.cid, c.name, l.is_public, " +
                    "(SELECT COUNT(*) FROM SharedWith s WHERE s.cid = c.cid) AS shared_count " +
                    "FROM Collection c JOIN StockList l ON l.cid = c.cid WHERE c.owner = ? ORDER BY c.cid";
                PreparedStatement ps = conn.prepareStatement(sqlString);
                ps.setString(1, me);
                ResultSet rs = ps.executeQuery();
                System.out.printf("%-4s %-30s %s%n", "#", "Name", "Visibility");
                while (rs.next()) {
                    listIds.add(rs.getInt("cid"));
                    listNames.add(rs.getString("name"));
                    String tag = "PRIVATE";
                    if (rs.getBoolean("is_public")) {
                        tag = "PUBLIC";
                    } else if (rs.getInt("shared_count") > 0) {
                        tag = "SHARED with " + rs.getInt("shared_count") + " friend(s)";
                    }
                    System.out.printf("%-4d %-30s %s%n", listIds.size(), rs.getString("name"), tag);
                }
                if (listIds.size() == 0) {
                    System.out.println("(you have no stock lists yet)");
                }
            } catch (Exception e) {
                System.out.println("Error: " + e.getMessage());
            } finally {
                Db.closeConnection(conn);
            }

            if (listIds.size() == 0) {
                return;
            }
            int number = Main.readInt("Open list number (0 to go back): ");
            if (number < 1 || number > listIds.size()) {
                keepGoing = false;
            } else {
                ownerListMenu(me, listIds.get(number - 1), listNames.get(number - 1));
            }
        }
    }

    public static void ownerListMenu(String me, int listId, String listName) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Stock list: " + listName + " (" + getVisibilityText(listId) + ") ===");
            System.out.println("1. View stocks");
            System.out.println("2. Add a stock or change its shares");
            System.out.println("3. Remove a stock");
            System.out.println("4. Share with a friend");
            System.out.println("5. Stop sharing with a friend");
            System.out.println("6. Make public / make private");
            System.out.println("7. View reviews");
            System.out.println("8. Delete a review");
            System.out.println("9. Analyze (history, statistics, prediction)");
            System.out.println("10. Delete this list");
            System.out.println("11. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                viewListStocks(listId);
            } else if (choice == 2) {
                addStockToList(listId);
            } else if (choice == 3) {
                removeStockFromList(listId);
            } else if (choice == 4) {
                shareList(me, listId);
            } else if (choice == 5) {
                unshareList(listId);
            } else if (choice == 6) {
                togglePublic(listId);
            } else if (choice == 7) {
                showReviews(me, listId);
            } else if (choice == 8) {
                deleteReviewAsOwner(listId);
            } else if (choice == 9) {
                analyzeList(listName, listId);
            } else if (choice == 10) {
                boolean deleted = deleteList(me, listId);
                if (deleted) {
                    keepGoing = false;
                }
            } else if (choice == 11) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 11.");
            }
        }
    }

    public static String getVisibilityText(int listId) {
        String tag = "PRIVATE";
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT l.is_public, (SELECT COUNT(*) FROM SharedWith s WHERE s.cid = l.cid) AS shared_count " +
                "FROM StockList l WHERE l.cid = ?";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setInt(1, listId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                if (rs.getBoolean("is_public")) {
                    tag = "PUBLIC";
                } else if (rs.getInt("shared_count") > 0) {
                    tag = "SHARED";
                }
            }
        } catch (Exception e) {
            tag = "unknown";
        } finally {
            Db.closeConnection(conn);
        }
        return tag;
    }

    public static void viewListStocks(int listId) {
        System.out.println();
        System.out.println("--- Stocks in this list ---");
        BigDecimal totalValue = StockService.showHoldings(listId);
        System.out.println("Total value at latest prices: " + totalValue.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
    }

    public static void analyzeList(String listName, int listId) {
        List<String> symbols = new ArrayList<String>();
        List<Long> shares = new ArrayList<Long>();
        StockService.loadHoldings(listId, symbols, shares);
        StockService.analysisMenu("stock list " + listName, symbols, shares);
    }

    public static void addStockToList(int listId) {
        String symbolInput = Main.readText("Stock symbol: ").toUpperCase();
        long sharesInput = Main.readLong("Number of shares: ");
        if (symbolInput.length() == 0 || sharesInput <= 0) {
            System.out.println("Please type a symbol and a positive number of shares.");
            return;
        }
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psStock = conn.prepareStatement("SELECT symbol FROM Stock WHERE symbol = ?");
            psStock.setString(1, symbolInput);
            ResultSet rsStock = psStock.executeQuery();
            if (!rsStock.next()) {
                System.out.println("There is no stock with symbol " + symbolInput + ".");
                return;
            }

            PreparedStatement psHave = conn.prepareStatement("SELECT shares FROM Contains WHERE cid = ? AND symbol = ?");
            psHave.setInt(1, listId);
            psHave.setString(2, symbolInput);
            ResultSet rsHave = psHave.executeQuery();
            if (rsHave.next()) {
                PreparedStatement psUpdate = conn.prepareStatement("UPDATE Contains SET shares = ? WHERE cid = ? AND symbol = ?");
                psUpdate.setLong(1, sharesInput);
                psUpdate.setInt(2, listId);
                psUpdate.setString(3, symbolInput);
                psUpdate.executeUpdate();
                System.out.println("Shares of " + symbolInput + " changed to " + sharesInput + ".");
            } else {
                PreparedStatement psInsert = conn.prepareStatement("INSERT INTO Contains (cid, symbol, shares) VALUES (?, ?, ?)");
                psInsert.setInt(1, listId);
                psInsert.setString(2, symbolInput);
                psInsert.setLong(3, sharesInput);
                psInsert.executeUpdate();
                System.out.println(symbolInput + " added to the list.");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void removeStockFromList(int listId) {
        String symbolInput = Main.readText("Stock symbol to remove: ").toUpperCase();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement ps = conn.prepareStatement("DELETE FROM Contains WHERE cid = ? AND symbol = ?");
            ps.setInt(1, listId);
            ps.setString(2, symbolInput);
            int rowsDeleted = ps.executeUpdate();
            if (rowsDeleted == 0) {
                System.out.println(symbolInput + " is not in this list.");
            } else {
                System.out.println(symbolInput + " removed from the list.");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void shareList(String me, int listId) {
        List<String> friendNames = UserService.getFriends(me);
        if (friendNames.size() == 0) {
            System.out.println("You have no friends to share with.");
            return;
        }
        for (int i = 0; i < friendNames.size(); i++) {
            System.out.println((i + 1) + ". " + friendNames.get(i));
        }
        int number = Main.readInt("Share with which friend (number, 0 to cancel): ");
        if (number < 1 || number > friendNames.size()) {
            return;
        }
        String friendName = friendNames.get(number - 1);

        Connection conn = null;
        try {
            conn = Db.getConnection();
            // double check that they are still friends
            String sqlFriends = "SELECT 1 FROM FriendsWith WHERE user1 = LEAST(?, ?) AND user2 = GREATEST(?, ?)";
            PreparedStatement psFriends = conn.prepareStatement(sqlFriends);
            psFriends.setString(1, me);
            psFriends.setString(2, friendName);
            psFriends.setString(3, me);
            psFriends.setString(4, friendName);
            ResultSet rsFriends = psFriends.executeQuery();
            if (!rsFriends.next()) {
                System.out.println("You can only share with current friends.");
                return;
            }

            PreparedStatement psHave = conn.prepareStatement("SELECT 1 FROM SharedWith WHERE cid = ? AND username = ?");
            psHave.setInt(1, listId);
            psHave.setString(2, friendName);
            ResultSet rsHave = psHave.executeQuery();
            if (rsHave.next()) {
                System.out.println("This list is already shared with " + friendName + ".");
                return;
            }

            PreparedStatement psInsert = conn.prepareStatement("INSERT INTO SharedWith (cid, username) VALUES (?, ?)");
            psInsert.setInt(1, listId);
            psInsert.setString(2, friendName);
            psInsert.executeUpdate();
            System.out.println("List shared with " + friendName + ".");
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void unshareList(int listId) {
        List<String> sharedNames = new ArrayList<String>();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psList = conn.prepareStatement("SELECT username FROM SharedWith WHERE cid = ? ORDER BY username");
            psList.setInt(1, listId);
            ResultSet rsList = psList.executeQuery();
            while (rsList.next()) {
                sharedNames.add(rsList.getString("username"));
                System.out.println(sharedNames.size() + ". " + rsList.getString("username"));
            }
            if (sharedNames.size() == 0) {
                System.out.println("This list is not shared with anyone.");
                return;
            }
            int number = Main.readInt("Stop sharing with which friend (number, 0 to cancel): ");
            if (number < 1 || number > sharedNames.size()) {
                return;
            }
            PreparedStatement psDelete = conn.prepareStatement("DELETE FROM SharedWith WHERE cid = ? AND username = ?");
            psDelete.setInt(1, listId);
            psDelete.setString(2, sharedNames.get(number - 1));
            psDelete.executeUpdate();
            System.out.println("No longer shared with " + sharedNames.get(number - 1) + ".");
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void togglePublic(int listId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement ps = conn.prepareStatement("UPDATE StockList SET is_public = NOT is_public WHERE cid = ? RETURNING is_public");
            ps.setInt(1, listId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                if (rs.getBoolean("is_public")) {
                    System.out.println("The list is now PUBLIC. Everybody can see it and its reviews.");
                } else {
                    System.out.println("The list is now not public.");
                }
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // the creator can remove any review on the list
    public static void deleteReviewAsOwner(int listId) {
        List<String> reviewers = new ArrayList<String>();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psList = conn.prepareStatement("SELECT username FROM Reviews WHERE cid = ? ORDER BY username");
            psList.setInt(1, listId);
            ResultSet rsList = psList.executeQuery();
            while (rsList.next()) {
                reviewers.add(rsList.getString("username"));
                System.out.println(reviewers.size() + ". review by " + rsList.getString("username"));
            }
            if (reviewers.size() == 0) {
                System.out.println("There are no reviews on this list.");
                return;
            }
            int number = Main.readInt("Delete which review (number, 0 to cancel): ");
            if (number < 1 || number > reviewers.size()) {
                return;
            }
            PreparedStatement psDelete = conn.prepareStatement("DELETE FROM Reviews WHERE cid = ? AND username = ?");
            psDelete.setInt(1, listId);
            psDelete.setString(2, reviewers.get(number - 1));
            psDelete.executeUpdate();
            System.out.println("Review deleted.");
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    // returns true when the list was deleted
    public static boolean deleteList(String me, int listId) {
        String answer = Main.readText("This deletes the list and all its reviews. Type yes to confirm: ");
        if (!answer.equalsIgnoreCase("yes")) {
            System.out.println("Nothing deleted.");
            return false;
        }
        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            PreparedStatement psReviews = conn.prepareStatement("DELETE FROM Reviews WHERE cid = ?");
            psReviews.setInt(1, listId);
            psReviews.executeUpdate();

            PreparedStatement psShared = conn.prepareStatement("DELETE FROM SharedWith WHERE cid = ?");
            psShared.setInt(1, listId);
            psShared.executeUpdate();

            PreparedStatement psContains = conn.prepareStatement("DELETE FROM Contains WHERE cid = ?");
            psContains.setInt(1, listId);
            psContains.executeUpdate();

            PreparedStatement psList = conn.prepareStatement("DELETE FROM StockList WHERE cid = ?");
            psList.setInt(1, listId);
            psList.executeUpdate();

            // only the creator can delete, so the owner is checked here
            PreparedStatement psCollection = conn.prepareStatement("DELETE FROM Collection WHERE cid = ? AND owner = ?");
            psCollection.setInt(1, listId);
            psCollection.setString(2, me);
            int rowsDeleted = psCollection.executeUpdate();
            if (rowsDeleted == 0) {
                conn.rollback();
                System.out.println("Only the creator can delete a list.");
                return false;
            }

            conn.commit();
            System.out.println("Stock list deleted.");
            return true;
        } catch (Exception e) {
            try {
                if (conn != null) {
                    conn.rollback();
                }
            } catch (Exception e2) {
                System.out.println("Rollback problem: " + e2.getMessage());
            }
            System.out.println("Error: " + e.getMessage());
            return false;
        } finally {
            Db.closeConnection(conn);
        }
    }

    // ---------------------------------------------------------------
    // lists of other people that I can see
    // ---------------------------------------------------------------

    public static void visibleListsScreen(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            List<Integer> listIds = new ArrayList<Integer>();
            List<String> listNames = new ArrayList<String>();
            List<String> listOwners = new ArrayList<String>();

            System.out.println();
            System.out.println("--- Lists shared with me or public ---");
            Connection conn = null;
            try {
                conn = Db.getConnection();
                String sqlString = "SELECT c.cid, c.name, c.owner, l.is_public FROM Collection c " +
                    "JOIN StockList l ON l.cid = c.cid " +
                    "WHERE c.owner <> ? AND (l.is_public OR EXISTS (SELECT 1 FROM SharedWith s WHERE s.cid = c.cid AND s.username = ?)) " +
                    "ORDER BY c.owner, c.cid";
                PreparedStatement ps = conn.prepareStatement(sqlString);
                ps.setString(1, me);
                ps.setString(2, me);
                ResultSet rs = ps.executeQuery();
                System.out.printf("%-4s %-30s %-15s %s%n", "#", "Name", "Creator", "Visibility");
                while (rs.next()) {
                    listIds.add(rs.getInt("cid"));
                    listNames.add(rs.getString("name"));
                    listOwners.add(rs.getString("owner"));
                    String tag = "SHARED with you";
                    if (rs.getBoolean("is_public")) {
                        tag = "PUBLIC";
                    }
                    System.out.printf("%-4d %-30s %-15s %s%n", listIds.size(), rs.getString("name"), rs.getString("owner"), tag);
                }
                if (listIds.size() == 0) {
                    System.out.println("(nothing here yet)");
                }
            } catch (Exception e) {
                System.out.println("Error: " + e.getMessage());
            } finally {
                Db.closeConnection(conn);
            }

            if (listIds.size() == 0) {
                return;
            }
            int number = Main.readInt("Open list number (0 to go back): ");
            if (number < 1 || number > listIds.size()) {
                keepGoing = false;
            } else {
                viewerListMenu(me, listIds.get(number - 1), listNames.get(number - 1), listOwners.get(number - 1));
            }
        }
    }

    // true when the user is the creator, the list is public, or it is shared with the user
    public static boolean canSeeList(String me, int listId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT c.owner, l.is_public, " +
                "EXISTS (SELECT 1 FROM SharedWith s WHERE s.cid = c.cid AND s.username = ?) AS is_shared " +
                "FROM Collection c JOIN StockList l ON l.cid = c.cid WHERE c.cid = ?";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, me);
            ps.setInt(2, listId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) {
                return false;
            }
            if (rs.getString("owner").equals(me) || rs.getBoolean("is_public") || rs.getBoolean("is_shared")) {
                return true;
            }
            return false;
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            return false;
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void viewerListMenu(String me, int listId, String listName, String ownerName) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== " + listName + " (by " + ownerName + ") ===");
            System.out.println("1. View stocks");
            System.out.println("2. View reviews");
            System.out.println("3. Write or edit my review");
            System.out.println("4. Delete my review");
            System.out.println("5. Analyze (history, statistics, prediction)");
            System.out.println("6. Back");
            int choice = Main.readInt("-> ");

            if (choice >= 1 && choice <= 5 && !canSeeList(me, listId)) {
                System.out.println("You can not see this list any more.");
                return;
            }

            if (choice == 1) {
                viewListStocks(listId);
            } else if (choice == 2) {
                showReviews(me, listId);
            } else if (choice == 3) {
                writeReview(me, listId);
            } else if (choice == 4) {
                deleteMyReview(me, listId);
            } else if (choice == 5) {
                analyzeList(listName, listId);
            } else if (choice == 6) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 6.");
            }
        }
    }

    // public list or creator: all reviews. Otherwise only my own review.
    public static void showReviews(String me, int listId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psInfo = conn.prepareStatement("SELECT c.owner, l.is_public FROM Collection c JOIN StockList l ON l.cid = c.cid WHERE c.cid = ?");
            psInfo.setInt(1, listId);
            ResultSet rsInfo = psInfo.executeQuery();
            if (!rsInfo.next()) {
                System.out.println("List not found.");
                return;
            }
            boolean seeAll = rsInfo.getBoolean("is_public") || rsInfo.getString("owner").equals(me);

            String sqlReviews = "SELECT username, review_text, created_at, updated_at FROM Reviews WHERE cid = ?";
            if (!seeAll) {
                sqlReviews = sqlReviews + " AND username = ?";
            }
            sqlReviews = sqlReviews + " ORDER BY updated_at DESC";
            PreparedStatement psReviews = conn.prepareStatement(sqlReviews);
            psReviews.setInt(1, listId);
            if (!seeAll) {
                psReviews.setString(2, me);
            }
            ResultSet rs = psReviews.executeQuery();
            System.out.println();
            if (seeAll) {
                System.out.println("--- Reviews ---");
            } else {
                System.out.println("--- Your review (others are private on this list) ---");
            }
            int count = 0;
            while (rs.next()) {
                count++;
                System.out.println("By " + rs.getString("username") + " (written " + rs.getString("created_at") +
                    ", last edit " + rs.getString("updated_at") + "):");
                System.out.println("  " + rs.getString("review_text"));
                System.out.println();
            }
            if (count == 0) {
                System.out.println("(no reviews to show)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void writeReview(String me, int listId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement psOwner = conn.prepareStatement("SELECT owner FROM Collection WHERE cid = ?");
            psOwner.setInt(1, listId);
            ResultSet rsOwner = psOwner.executeQuery();
            if (!rsOwner.next()) {
                System.out.println("List not found.");
                return;
            }
            if (rsOwner.getString("owner").equals(me)) {
                System.out.println("You cannot review your own list.");
                return;
            }

            PreparedStatement psHave = conn.prepareStatement("SELECT review_text FROM Reviews WHERE cid = ? AND username = ?");
            psHave.setInt(1, listId);
            psHave.setString(2, me);
            ResultSet rsHave = psHave.executeQuery();
            boolean alreadyReviewed = rsHave.next();
            if (alreadyReviewed) {
                System.out.println("Your current review: " + rsHave.getString("review_text"));
            }

            String reviewText = Main.readText("Review text (max 4000 characters): ");
            if (reviewText.length() == 0) {
                System.out.println("The review cannot be empty.");
                return;
            }
            if (reviewText.length() > 4000) {
                System.out.println("The review is too long (" + reviewText.length() + " characters).");
                return;
            }

            if (alreadyReviewed) {
                String sqlUpdate = "UPDATE Reviews SET review_text = ?, updated_at = CURRENT_TIMESTAMP WHERE cid = ? AND username = ?";
                PreparedStatement psUpdate = conn.prepareStatement(sqlUpdate);
                psUpdate.setString(1, reviewText);
                psUpdate.setInt(2, listId);
                psUpdate.setString(3, me);
                psUpdate.executeUpdate();
                System.out.println("Review updated.");
            } else {
                PreparedStatement psInsert = conn.prepareStatement("INSERT INTO Reviews (username, cid, review_text) VALUES (?, ?, ?)");
                psInsert.setString(1, me);
                psInsert.setInt(2, listId);
                psInsert.setString(3, reviewText);
                psInsert.executeUpdate();
                System.out.println("Review saved.");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void deleteMyReview(String me, int listId) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            PreparedStatement ps = conn.prepareStatement("DELETE FROM Reviews WHERE cid = ? AND username = ?");
            ps.setInt(1, listId);
            ps.setString(2, me);
            int rowsDeleted = ps.executeUpdate();
            if (rowsDeleted == 0) {
                System.out.println("You have no review on this list.");
            } else {
                System.out.println("Your review was deleted.");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }
}
