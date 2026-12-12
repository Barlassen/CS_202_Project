package marketlab;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.Installer;
import marketlab.db.Settings;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.NewAccount;
import marketlab.service.Role;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * Checks installation, sign-up and transactions in a temporary database that is dropped afterwards.
 * The server comes from PGHOST, PGPORT, PGUSER and PGPASSWORD. Run from the project folder.
 */
public final class AccountChecks {

    private interface Work {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        Settings settings = new Settings(env("PGHOST", "localhost"), Integer.parseInt(env("PGPORT", "5432")),
                "marketlab_check_" + UUID.randomUUID().toString().replace("-", ""), env("PGUSER", "postgres"));
        Db db = new Db(settings, env("PGPASSWORD", ""));
        try {
            installation(db);
            accounts(db);
            transactions(db);
        } finally {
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
    }

    private static void installation(Db db) throws Exception {
        Installer installer = new Installer(db, Path.of(""));
        check(installer.status() == Installer.Status.NO_DATABASE, "a missing database is recognised");
        message(() -> new AccountService(db).all(), "The database doesn't exist yet");
        message(() -> new Installer(db, Path.of("docs")).install(), "marketlab_postgres.sql is missing");
        check(installer.status() == Installer.Status.NO_DATABASE, "a missing file is found before anything is created");
        installer.install();
        check(installer.status() == Installer.Status.READY, "installation creates the database and tables");
        installer.install();
        check(count(db, "accounts") == 9, "a second installation restores the sample data");
    }

    private static void accounts(Db db) throws Exception {
        AccountService service = new AccountService(db);
        List<Account> accounts = service.all();
        check(accounts.get(0).fullName().equals("Deniz Yılmaz"), "Turkish characters are read correctly");
        for (Account a : accounts) {
            check(!service.summary(a).isEmpty(), "home screen of " + a.fullName() + " " + service.summary(a));
        }

        Account customer = service.register(new NewAccount(Role.CUSTOMER, " Yeni Müşteri ", "Yeni@Example.test", "", null, "", null));
        check(customer.email().equals("yeni@example.test") && customer.fullName().equals("Yeni Müşteri"), "sign-up cleans the input");
        check(service.summary(customer).get("Loyalty tier").startsWith("Bronze"), "a new customer starts in Bronze");
        check(count(db, "carts WHERE customer_id = " + customer.id()) == 1, "a new customer has a cart");
        service.register(new NewAccount(Role.STAFF, "Yeni Çalışan", "staff@example.test", "Analyst", 1, "", null));
        int freeVehicle = service.freeVehicles().get(0).id();
        service.register(new NewAccount(Role.COURIER, "Yeni Kurye", "courier@example.test", "", null, "TR-01", freeVehicle));
        service.register(new NewAccount(Role.COURIER, "Araçsız Kurye", "courier2@example.test", "", null, "TR-02", null));
        check(service.freeVehicles().isEmpty(), "a used vehicle is no longer offered");
        check(count(db, "accounts") == 13, "each role can sign up");

        message(() -> service.register(new NewAccount(Role.CUSTOMER, "X", "YENI@example.test", "", null, "", null)), "already in use");
        message(() -> service.register(new NewAccount(Role.CUSTOMER, " ", "a@b.co", "", null, "", null)), "Enter a full name");
        message(() -> service.register(new NewAccount(Role.CUSTOMER, "X", "wrong", "", null, "", null)), "like name@example.com");
        message(() -> service.register(new NewAccount(Role.STAFF, "X", "a@b.co", "", 1, "", null)), "Enter a job title");
        message(() -> service.register(new NewAccount(Role.STAFF, "X", "a@b.co", "T", null, "", null)), "Choose a department");
        message(() -> service.register(new NewAccount(Role.COURIER, "X", "a@b.co", "", null, "TR-01", null)), "licence number is already in use");
        message(() -> service.register(new NewAccount(Role.COURIER, "X", "a@b.co", "", null, "TR-03", freeVehicle)), "Another courier already uses");
        check(count(db, "accounts") == 13, "a failed sign-up leaves no account without a subtype");
    }

    private static void transactions(Db db) throws Exception {
        message(() -> db.transaction(c -> execute(c, "UPDATE orders SET total_cents = 1 WHERE order_id = 1")), "total");
        check(count(db, "orders WHERE total_cents = 1") == 0, "an error at commit cancels the change");
        message(() -> db.transaction(c -> execute(c, "UPDATE stock_positions SET available_qty = -1")), "There isn't enough stock");
        message(() -> db.read(c -> execute(c, "DELETE FROM carts")), "read-only");

        AtomicInteger tries = new AtomicInteger();
        db.transaction(c -> {
            if (tries.incrementAndGet() == 1) {
                throw new SQLException("simulated", "40001");
            }
            return null;
        });
        check(tries.get() == 2, "a serialization failure is retried once");
        tries.set(0);
        message(() -> db.transaction(c -> {
            tries.incrementAndGet();
            throw new SQLException("simulated", "40P01");
        }), "Someone else changed");
        check(tries.get() == 2, "a second failure is reported");

        // Every constraint with its own message must exist under that name.
        Set<String> names = new HashSet<>(db.read(c -> {
            List<String> found = new ArrayList<>();
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT conname FROM pg_constraint")) {
                while (r.next()) {
                    found.add(r.getString(1));
                }
            }
            return found;
        }));
        check(names.containsAll(DbErrors.namedConstraints()), "constraint names used in messages exist");
    }

    private static Void execute(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
        return null;
    }

    private static int count(Db db, String from) throws SQLException {
        return db.read(c -> {
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT COUNT(*) FROM " + from)) {
                r.next();
                return r.getInt(1);
            }
        });
    }

    private static void message(Work work, String expected) throws Exception {
        try {
            work.run();
        } catch (SQLException | UserException e) {
            check(DbErrors.message(e).contains(expected), "message: " + DbErrors.message(e));
            return;
        }
        throw new AssertionError("No error, expected: " + expected);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAIL: " + what);
        }
        System.out.println("PASS: " + what);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }
}
