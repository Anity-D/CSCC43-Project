package cs.toronto.edu;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.Scanner;

public class Main {

    // one scanner shared by the whole program
    public static Scanner sc = new Scanner(System.in);

    // print a prompt and read one line
    public static String readText(String prompt) {
        System.out.print(prompt);
        if (!sc.hasNextLine()) {
            System.out.println();
            System.out.println("No more input. Bye.");
            System.exit(0);
        }
        String line = sc.nextLine();
        return line.trim();
    }

    // read a whole number, gives -1 if the user typed something else
    public static int readInt(String prompt) {
        String text = readText(prompt);
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static long readLong(String prompt) {
        String text = readText(prompt);
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // read a decimal number, gives null if it is not a valid number
    public static BigDecimal readDecimal(String prompt, int decimals) {
        String text = readText(prompt);
        try {
            BigDecimal value = new BigDecimal(text);
            if (value.abs().compareTo(new BigDecimal("99999999")) > 0) {
                return null;
            }
            return value.setScale(decimals, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // read a date like 2018-02-07, gives null if it is not valid
    public static LocalDate readDate(String prompt) {
        String text = readText(prompt);
        try {
            return LocalDate.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    public static void main(String[] args) {
        // try the database once at the start
        try {
            Connection testConn = Db.getConnection();
            Db.closeConnection(testConn);
            System.out.println("Opened database successfully");
        } catch (Exception e) {
            System.out.println("Cannot connect to the database: " + e.getMessage());
            return;
        }

        boolean running = true;
        while (running) {
            System.out.println();
            System.out.println("=== Stock Social Network ===");
            System.out.println("1. Login");
            System.out.println("2. Sign up");
            System.out.println("3. Exit");
            int choice = readInt("-> ");

            if (choice == 1) {
                String loggedInUser = UserService.login();
                if (loggedInUser != null) {
                    userMenu(loggedInUser);
                }
            } else if (choice == 2) {
                UserService.register();
            } else if (choice == 3) {
                running = false;
            } else {
                System.out.println("Please type 1, 2 or 3.");
            }
        }
        System.out.println("Bye!");
    }

    // menu after login
    public static void userMenu(String me) {
        boolean loggedIn = true;
        while (loggedIn) {
            System.out.println();
            System.out.println("=== Main menu (logged in as " + me + ") ===");
            System.out.println("1. My portfolios");
            System.out.println("2. My stock lists");
            System.out.println("3. Friends");
            System.out.println("4. Stock data (analysis, new prices, import)");
            System.out.println("5. Log out");
            int choice = readInt("-> ");

            if (choice == 1) {
                PortfolioService.portfoliosMenu(me);
            } else if (choice == 2) {
                StockListService.stockListsMenu(me);
            } else if (choice == 3) {
                UserService.friendsMenu(me);
            } else if (choice == 4) {
                StockService.stockDataMenu(me);
            } else if (choice == 5) {
                loggedIn = false;
                System.out.println("Logged out.");
            } else {
                System.out.println("Please type a number from 1 to 5.");
            }
        }
    }
}