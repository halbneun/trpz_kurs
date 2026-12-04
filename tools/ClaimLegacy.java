import java.nio.file.*;
import java.sql.*;

/** Assigns unowned records from the single-user release to the chosen local owner. */
public class ClaimLegacy {
  public static void main(String[] args) throws Exception {
    if (args.length != 2)
      throw new IllegalArgumentException("Expected the data directory and owner email");
    String pass = Files.readString(Path.of(args[0], "ledger.key")).strip();
    try (Connection c =
        DriverManager.getConnection(System.getenv().getOrDefault("LEDGER_URL",
            "jdbc:postgresql://127.0.0.1:55432/postgres"), "ledger", pass)) {
      c.setAutoCommit(false);
      try {
        long uid, house;
        try (var q =
            c.prepareStatement(
                "select id,household_id from app_users where email=lower(?) and owner for"
                    + " update")) {
          q.setString(1, args[1].strip());
          try (var rs = q.executeQuery()) {
            if (!rs.next()) throw new IllegalArgumentException("Household owner not found");
            uid = rs.getLong(1);
            house = rs.getLong(2);
          }
        }
        try (var q =
            c.prepareStatement(
                "update accounts set owner_id=?,household_id=? where owner_id is null and"
                    + " household_id is null")) {
          q.setLong(1, uid);
          q.setLong(2, house);
          System.out.println("Legacy accounts: " + q.executeUpdate());
        }
        try (var q =
            c.prepareStatement("update goals set household_id=? where household_id is null")) {
          q.setLong(1, house);
          System.out.println("Legacy goals: " + q.executeUpdate());
        }
        c.commit();
      } catch (Exception ex) {
        c.rollback();
        throw ex;
      }
    }
  }
}
