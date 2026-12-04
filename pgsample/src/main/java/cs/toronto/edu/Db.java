package cs.toronto.edu;

import java.sql.Connection;
import java.sql.DriverManager;

public class Db {

    // gives back a new connection to the database
    public static Connection getConnection() throws Exception {
        Class.forName("org.postgresql.Driver");
        Connection conn = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/mydb", "postgres", "postgres");
        return conn;
    }

    // closing the connection also closes its statements and result sets
    public static void closeConnection(Connection conn) {
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (Exception e) {
            System.out.println("Could not close connection: " + e.getMessage());
        }
    }
}