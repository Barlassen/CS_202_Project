package marketlab.db;

import java.sql.Connection;
import java.sql.SQLException;
import org.postgresql.ds.PGSimpleDataSource;

/** Opens connections and runs work in transactions. */
public final class Db {

    private static final int CONNECT_TIMEOUT_SECONDS = 5;

    private final Settings settings;
    private final String password;

    public Db(Settings settings, String password) {
        this.settings = settings;
        this.password = password;
    }

    public Settings settings() {
        return settings;
    }

    Db withDatabase(String name) {
        return new Db(settings.withDatabase(name), password);
    }

    Connection open() throws SQLException {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setServerNames(new String[] {settings.host()});
        source.setPortNumbers(new int[] {settings.port()});
        source.setDatabaseName(settings.database());
        source.setUser(settings.user());
        source.setPassword(password);
        source.setConnectTimeout(CONNECT_TIMEOUT_SECONDS);
        source.setApplicationName("MarketLab");
        // By default the driver ignores setReadOnly() outside a transaction.
        source.setReadOnlyMode("always");
        return source.getConnection();
    }

    /** Runs read-only work; each statement sees the latest committed data. */
    public <T> T read(SqlWork<T> work) throws SQLException {
        try (Connection c = open()) {
            c.setReadOnly(true);
            return work.run(c);
        }
    }

    /**
     * Runs the work in one transaction: everything is saved or nothing is.
     * Order totals and reservations are checked by the database at commit, so commit() can fail too.
     * A serialization failure or deadlock is caused by another user's transaction; the work is
     * then repeated once from the start.
     */
    public <T> T transaction(SqlWork<T> work) throws SQLException {
        try {
            return attempt(work);
        } catch (SQLException e) {
            if (!DbErrors.isRetryable(e)) {
                throw e;
            }
            return attempt(work);
        }
    }

    private <T> T attempt(SqlWork<T> work) throws SQLException {
        try (Connection c = open()) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        }
    }
}
