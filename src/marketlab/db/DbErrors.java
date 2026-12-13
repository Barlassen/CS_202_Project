package marketlab.db;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

/** Turns database errors into messages a user can act on. */
public final class DbErrors {

    /** Messages for the constraints a user can run into by typing or clicking something. */
    private static final Map<String, String> CONSTRAINTS = Map.of(
            "accounts_email_key", "That email address is already in use.",
            "couriers_license_no_key", "That licence number is already in use.",
            "couriers_vehicle_id_key", "Another courier already uses that vehicle.",
            "stock_positions_available_qty_check", "There isn't enough stock.",
            "gift_cards_balance_cents_check", "The balance of this gift card is too low.",
            "promotions_check", "The end has to be after the start.",
            "seller_payouts_check", "The period can't end before it starts.");

    private DbErrors() {
    }

    public static Set<String> namedConstraints() {
        return CONSTRAINTS.keySet();
    }

    public static boolean isRetryable(SQLException e) {
        return "40001".equals(e.getSQLState()) || "40P01".equals(e.getSQLState());
    }

    public static boolean isMissingDatabase(Throwable e) {
        return e instanceof SQLException s && "3D000".equals(s.getSQLState());
    }

    public static boolean isDuplicate(SQLException e) {
        return "23505".equals(e.getSQLState());
    }

    public static boolean isForeignKeyViolation(SQLException e) {
        return "23503".equals(e.getSQLState());
    }

    /** The table whose constraint failed. For a foreign key that is the table with the reference. */
    public static String table(SQLException e) {
        ServerErrorMessage server = e instanceof PSQLException p ? p.getServerErrorMessage() : null;
        return server == null || server.getTable() == null ? "other records" : server.getTable();
    }

    public static String message(Throwable error) {
        Throwable e = error instanceof ExecutionException && error.getCause() != null ? error.getCause() : error;
        if (e instanceof UserException) {
            return e.getMessage();
        }
        if (e instanceof SQLException s) {
            return sqlMessage(s);
        }
        if (e instanceof IOException) {
            return "A file couldn't be read: " + e.getMessage();
        }
        return "Something unexpected went wrong: " + e;
    }

    private static String sqlMessage(SQLException e) {
        ServerErrorMessage server = e instanceof PSQLException p ? p.getServerErrorMessage() : null;
        String constraint = server == null ? null : server.getConstraint();
        if (constraint != null && CONSTRAINTS.containsKey(constraint)) {
            return CONSTRAINTS.get(constraint);
        }
        String state = e.getSQLState() == null ? "" : e.getSQLState();
        String detail = server == null ? e.getMessage() : server.getMessage();
        return switch (state) {
            case "28P01", "28000" -> "PostgreSQL rejected the user name or password.";
            case "08004" -> "PostgreSQL refused the connection. Check the user name and password.";
            case "3D000" -> "The database doesn't exist yet. Choose \"Set up database\" to create it.";
            case "42P01" -> "MarketLab's tables are missing. Choose \"Set up database\" on the start screen.";
            case "42501" -> "This PostgreSQL user doesn't have permission to do that.";
            case "40001", "40P01" -> "Someone else changed the same records. Try again.";
            case "23505" -> "A record with the same value already exists.";
            case "23503" -> "A linked record no longer exists or is still in use, so the change isn't possible.";
            case "23502" -> "A required value is missing.";
            // Our own triggers explain the problem in their message; a plain CHECK only has a name.
            case "23514" -> constraint == null ? detail : "That value isn't allowed (" + constraint + ").";
            default -> state.startsWith("08")
                    ? "Can't reach PostgreSQL. Check that the server is running and that the server name and port are right."
                    : "The database reported an error: " + detail;
        };
    }
}
