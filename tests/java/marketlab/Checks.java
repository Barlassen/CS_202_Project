package marketlab;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.Settings;
import marketlab.db.UserException;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * Runs all checks of the application in a temporary database that is dropped afterwards.
 * The server comes from PGHOST, PGPORT, PGUSER and PGPASSWORD. Run from the project folder.
 */
public final class Checks {

    public interface Work {
        void run() throws Exception;
    }

    private Checks() {
    }

    public static void main(String[] args) throws Exception {
        Settings settings = new Settings(env("PGHOST", "localhost"), Integer.parseInt(env("PGPORT", "5432")),
                "marketlab_check_" + UUID.randomUUID().toString().replace("-", ""), env("PGUSER", "postgres"));
        Db db = new Db(settings, env("PGPASSWORD", ""));
        try {
            AccountChecks.run(db);
            marketlab.crud.CrudChecks.run(db);
            ShoppingChecks.run(db);
            OrderChecks.run(db);
            DiscountChecks.run(db);
            ShippingChecks.run(db);
            ReturnChecks.run(db);
            StockChecks.run(db);
            ProcurementChecks.run(db);
            SupportChecks.run(db);
            ReviewChecks.run(db);
            AccountPageChecks.run(db);
            marketlab.crud.FormChecks.run(db);
            ReportChecks.run(db);
            System.out.println("All checks passed.");
        } finally {
            dropDatabase(settings);
        }
    }

    private static void dropDatabase(Settings settings) throws SQLException {
        PGSimpleDataSource server = new PGSimpleDataSource();
        server.setServerNames(new String[] {settings.host()});
        server.setPortNumbers(new int[] {settings.port()});
        server.setDatabaseName("postgres");
        server.setUser(settings.user());
        server.setPassword(env("PGPASSWORD", ""));
        try (Connection c = server.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + settings.database());
        }
    }

    public static Void execute(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
        return null;
    }

    public static int count(Db db, String from) throws SQLException {
        return db.read(c -> {
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT COUNT(*) FROM " + from)) {
                r.next();
                return r.getInt(1);
            }
        });
    }

    public static void message(Work work, String expected) throws Exception {
        try {
            work.run();
        } catch (SQLException | UserException e) {
            check(DbErrors.message(e).contains(expected), "message: " + DbErrors.message(e));
            return;
        }
        throw new AssertionError("No error, expected: " + expected);
    }

    public static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAIL: " + what);
        }
        System.out.println("PASS: " + what);
    }

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }
}
