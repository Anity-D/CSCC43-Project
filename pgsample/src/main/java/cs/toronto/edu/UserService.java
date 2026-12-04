package cs.toronto.edu;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class UserService {

    // SHA-256 of the password as a hex string
    public static String hashPassword(String plainPassword) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashBytes = digest.digest(plainPassword.getBytes("UTF-8"));
        String hexString = "";
        for (int i = 0; i < hashBytes.length; i++) {
            hexString = hexString + String.format("%02x", hashBytes[i]);
        }
        return hexString;
    }

    public static void register() {
        System.out.println();
        System.out.println("--- Sign up ---");
        String userNameInput = Main.readText("Username: ");
        String emailInput = Main.readText("Email: ");
        String passwordInput = Main.readText("Password: ");

        if (userNameInput.length() == 0 || userNameInput.length() > 50) {
            System.out.println("Username must have 1 to 50 characters.");
            return;
        }
        int atPosition = emailInput.indexOf("@");
        if (atPosition < 1 || atPosition >= emailInput.length() - 1 || emailInput.length() > 255) {
            System.out.println("Please type a valid email address.");
            return;
        }
        if (passwordInput.length() < 4) {
            System.out.println("Password must have at least 4 characters.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "INSERT INTO Users (username, email, password_hash) VALUES (?, ?, ?)";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, userNameInput);
            ps.setString(2, emailInput);
            ps.setString(3, hashPassword(passwordInput));
            ps.executeUpdate();
            System.out.println("Account created. You can log in now.");
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("duplicate key")) {
                System.out.println("That username or email is already used.");
            } else {
                System.out.println("Could not sign up: " + e.getMessage());
            }
        } finally {
            Db.closeConnection(conn);
        }
    }

    // returns the username when login works, otherwise null
    public static String login() {
        System.out.println();
        System.out.println("--- Login ---");
        String userNameInput = Main.readText("Username: ");
        String passwordInput = Main.readText("Password: ");

        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT password_hash FROM Users WHERE username = ?";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, userNameInput);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) {
                System.out.println("Wrong username or password.");
                return null;
            }
            String savedHash = rs.getString("password_hash");
            String typedHash = hashPassword(passwordInput);
            if (savedHash.equals(typedHash)) {
                System.out.println("Welcome, " + userNameInput + "!");
                return userNameInput;
            } else {
                System.out.println("Wrong username or password.");
                return null;
            }
        } catch (Exception e) {
            System.out.println("Login error: " + e.getMessage());
            return null;
        } finally {
            Db.closeConnection(conn);
        }
    }

    // ---------------------------------------------------------------
    // friends
    // ---------------------------------------------------------------

    public static void friendsMenu(String me) {
        boolean keepGoing = true;
        while (keepGoing) {
            System.out.println();
            System.out.println("=== Friends ===");
            System.out.println("1. View my friends");
            System.out.println("2. Send a friend request");
            System.out.println("3. View incoming requests (accept / reject)");
            System.out.println("4. View requests I sent");
            System.out.println("5. Remove a friend");
            System.out.println("6. Back");
            int choice = Main.readInt("-> ");

            if (choice == 1) {
                viewFriends(me);
            } else if (choice == 2) {
                sendFriendRequest(me);
            } else if (choice == 3) {
                viewIncomingRequests(me);
            } else if (choice == 4) {
                viewSentRequests(me);
            } else if (choice == 5) {
                removeFriend(me);
            } else if (choice == 6) {
                keepGoing = false;
            } else {
                System.out.println("Please type a number from 1 to 6.");
            }
        }
    }

    // gives the usernames of all friends of this user
    public static List<String> getFriends(String me) {
        List<String> friendNames = new ArrayList<String>();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT CASE WHEN user1 = ? THEN user2 ELSE user1 END AS friend_name " +
                "FROM FriendsWith WHERE user1 = ? OR user2 = ? ORDER BY friend_name";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, me);
            ps.setString(2, me);
            ps.setString(3, me);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                friendNames.add(rs.getString("friend_name"));
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
        return friendNames;
    }

    public static void viewFriends(String me) {
        List<String> friendNames = getFriends(me);
        System.out.println();
        System.out.println("--- My friends ---");
        if (friendNames.size() == 0) {
            System.out.println("(you have no friends yet)");
        }
        for (int i = 0; i < friendNames.size(); i++) {
            System.out.println((i + 1) + ". " + friendNames.get(i));
        }
    }

    public static void sendFriendRequest(String me) {
        String otherUser = Main.readText("Username of the person you want to add: ");
        if (otherUser.equals(me)) {
            System.out.println("You cannot add yourself.");
            return;
        }

        Connection conn = null;
        try {
            conn = Db.getConnection();

            // does this user exist
            PreparedStatement psExists = conn.prepareStatement("SELECT username FROM Users WHERE username = ?");
            psExists.setString(1, otherUser);
            ResultSet rsExists = psExists.executeQuery();
            if (!rsExists.next()) {
                System.out.println("There is no user with that name.");
                return;
            }

            // already friends?
            String sqlFriends = "SELECT 1 FROM FriendsWith WHERE user1 = LEAST(?, ?) AND user2 = GREATEST(?, ?)";
            PreparedStatement psFriends = conn.prepareStatement(sqlFriends);
            psFriends.setString(1, me);
            psFriends.setString(2, otherUser);
            psFriends.setString(3, me);
            psFriends.setString(4, otherUser);
            ResultSet rsFriends = psFriends.executeQuery();
            if (rsFriends.next()) {
                System.out.println("You are already friends with " + otherUser + ".");
                return;
            }

            // pending request in either direction?
            String sqlPending = "SELECT sender FROM FriendRequest WHERE status = 'pending' AND " +
                "((sender = ? AND receiver = ?) OR (sender = ? AND receiver = ?))";
            PreparedStatement psPending = conn.prepareStatement(sqlPending);
            psPending.setString(1, me);
            psPending.setString(2, otherUser);
            psPending.setString(3, otherUser);
            psPending.setString(4, me);
            ResultSet rsPending = psPending.executeQuery();
            if (rsPending.next()) {
                String whoSent = rsPending.getString("sender");
                if (whoSent.equals(me)) {
                    System.out.println("You already sent a request to " + otherUser + " and it is still pending.");
                } else {
                    System.out.println(otherUser + " already sent you a request. Accept it in the incoming requests menu.");
                }
                return;
            }

            // 5 minute rule for rejected or deleted requests (checks both directions)
            String sqlWait = "SELECT CEIL(EXTRACT(EPOCH FROM (resolved_at + INTERVAL '5 minutes' - LOCALTIMESTAMP))) AS seconds_left " +
                "FROM FriendRequest WHERE status IN ('rejected', 'deleted') " +
                "AND resolved_at > LOCALTIMESTAMP - INTERVAL '5 minutes' " +
                "AND ((sender = ? AND receiver = ?) OR (sender = ? AND receiver = ?)) " +
                "ORDER BY resolved_at DESC LIMIT 1";
            PreparedStatement psWait = conn.prepareStatement(sqlWait);
            psWait.setString(1, me);
            psWait.setString(2, otherUser);
            psWait.setString(3, otherUser);
            psWait.setString(4, me);
            ResultSet rsWait = psWait.executeQuery();
            if (rsWait.next()) {
                int secondsLeft = rsWait.getInt("seconds_left");
                System.out.println("A request between you and " + otherUser + " was rejected or removed recently.");
                System.out.println("Please wait " + secondsLeft + " more seconds before sending a new one.");
                return;
            }

            // if an old row exists for me -> other, reuse it, otherwise insert a new one
            String sqlUpdate = "UPDATE FriendRequest SET status = 'pending', sent_at = CURRENT_TIMESTAMP, resolved_at = NULL " +
                "WHERE sender = ? AND receiver = ?";
            PreparedStatement psUpdate = conn.prepareStatement(sqlUpdate);
            psUpdate.setString(1, me);
            psUpdate.setString(2, otherUser);
            int rowsUpdated = psUpdate.executeUpdate();
            if (rowsUpdated == 0) {
                String sqlInsert = "INSERT INTO FriendRequest (sender, receiver) VALUES (?, ?)";
                PreparedStatement psInsert = conn.prepareStatement(sqlInsert);
                psInsert.setString(1, me);
                psInsert.setString(2, otherUser);
                psInsert.executeUpdate();
            }
            System.out.println("Friend request sent to " + otherUser + ".");
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void viewIncomingRequests(String me) {
        List<String> senderNames = new ArrayList<String>();
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT sender, sent_at FROM FriendRequest WHERE receiver = ? AND status = 'pending' ORDER BY sent_at";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, me);
            ResultSet rs = ps.executeQuery();
            System.out.println();
            System.out.println("--- Incoming friend requests ---");
            while (rs.next()) {
                senderNames.add(rs.getString("sender"));
                System.out.println(senderNames.size() + ". " + rs.getString("sender") + "  (sent " + rs.getString("sent_at") + ")");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            return;
        } finally {
            Db.closeConnection(conn);
        }

        if (senderNames.size() == 0) {
            System.out.println("(no pending requests)");
            return;
        }

        int whichRequest = Main.readInt("Number of the request to answer (0 to go back): ");
        if (whichRequest < 1 || whichRequest > senderNames.size()) {
            return;
        }
        String senderName = senderNames.get(whichRequest - 1);
        System.out.println("1. Accept");
        System.out.println("2. Reject");
        int answer = Main.readInt("-> ");

        if (answer == 1) {
            acceptRequest(me, senderName);
        } else if (answer == 2) {
            rejectRequest(me, senderName);
        } else {
            System.out.println("Nothing changed.");
        }
    }

    public static void acceptRequest(String me, String senderName) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            String sqlUpdate = "UPDATE FriendRequest SET status = 'accepted', resolved_at = CURRENT_TIMESTAMP " +
                "WHERE sender = ? AND receiver = ? AND status = 'pending'";
            PreparedStatement psUpdate = conn.prepareStatement(sqlUpdate);
            psUpdate.setString(1, senderName);
            psUpdate.setString(2, me);
            int rowsUpdated = psUpdate.executeUpdate();
            if (rowsUpdated == 0) {
                conn.rollback();
                System.out.println("That request is not pending any more.");
                return;
            }

            // the pair is stored once, smaller name first
            String sqlInsert = "INSERT INTO FriendsWith (user1, user2) VALUES (LEAST(?, ?), GREATEST(?, ?))";
            PreparedStatement psInsert = conn.prepareStatement(sqlInsert);
            psInsert.setString(1, me);
            psInsert.setString(2, senderName);
            psInsert.setString(3, me);
            psInsert.setString(4, senderName);
            psInsert.executeUpdate();

            conn.commit();
            System.out.println("You are now friends with " + senderName + ".");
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

    public static void rejectRequest(String me, String senderName) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlUpdate = "UPDATE FriendRequest SET status = 'rejected', resolved_at = CURRENT_TIMESTAMP " +
                "WHERE sender = ? AND receiver = ? AND status = 'pending'";
            PreparedStatement ps = conn.prepareStatement(sqlUpdate);
            ps.setString(1, senderName);
            ps.setString(2, me);
            int rowsUpdated = ps.executeUpdate();
            if (rowsUpdated == 0) {
                System.out.println("That request is not pending any more.");
            } else {
                System.out.println("Request from " + senderName + " rejected.");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void viewSentRequests(String me) {
        Connection conn = null;
        try {
            conn = Db.getConnection();
            String sqlString = "SELECT receiver, status, sent_at FROM FriendRequest WHERE sender = ? ORDER BY sent_at DESC";
            PreparedStatement ps = conn.prepareStatement(sqlString);
            ps.setString(1, me);
            ResultSet rs = ps.executeQuery();
            System.out.println();
            System.out.println("--- Requests I sent ---");
            int count = 0;
            while (rs.next()) {
                count++;
                System.out.printf("%-20s %-10s %s%n", rs.getString("receiver"), rs.getString("status"), rs.getString("sent_at"));
            }
            if (count == 0) {
                System.out.println("(none)");
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        } finally {
            Db.closeConnection(conn);
        }
    }

    public static void removeFriend(String me) {
        List<String> friendNames = getFriends(me);
        if (friendNames.size() == 0) {
            System.out.println("You have no friends to remove.");
            return;
        }
        for (int i = 0; i < friendNames.size(); i++) {
            System.out.println((i + 1) + ". " + friendNames.get(i));
        }
        int whichFriend = Main.readInt("Number of the friend to remove (0 to go back): ");
        if (whichFriend < 1 || whichFriend > friendNames.size()) {
            return;
        }
        String friendName = friendNames.get(whichFriend - 1);

        Connection conn = null;
        try {
            conn = Db.getConnection();
            conn.setAutoCommit(false);

            // 1. delete the friendship
            String sqlDelete = "DELETE FROM FriendsWith WHERE user1 = LEAST(?, ?) AND user2 = GREATEST(?, ?)";
            PreparedStatement psDelete = conn.prepareStatement(sqlDelete);
            psDelete.setString(1, me);
            psDelete.setString(2, friendName);
            psDelete.setString(3, me);
            psDelete.setString(4, friendName);
            psDelete.executeUpdate();

            // 2. mark the old accepted request as deleted (starts the 5 minute wait)
            String sqlRequest = "UPDATE FriendRequest SET status = 'deleted', resolved_at = CURRENT_TIMESTAMP " +
                "WHERE status = 'accepted' AND ((sender = ? AND receiver = ?) OR (sender = ? AND receiver = ?))";
            PreparedStatement psRequest = conn.prepareStatement(sqlRequest);
            psRequest.setString(1, me);
            psRequest.setString(2, friendName);
            psRequest.setString(3, friendName);
            psRequest.setString(4, me);
            psRequest.executeUpdate();

            // 3. stop sharing stock lists between the two users (both directions)
            String sqlShares = "DELETE FROM SharedWith WHERE " +
                "(username = ? AND cid IN (SELECT cid FROM Collection WHERE owner = ?)) OR " +
                "(username = ? AND cid IN (SELECT cid FROM Collection WHERE owner = ?))";
            PreparedStatement psShares = conn.prepareStatement(sqlShares);
            psShares.setString(1, me);
            psShares.setString(2, friendName);
            psShares.setString(3, friendName);
            psShares.setString(4, me);
            psShares.executeUpdate();

            conn.commit();
            System.out.println(friendName + " was removed from your friends.");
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
}
