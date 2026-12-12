package marketlab.db;

import java.sql.Connection;
import java.sql.SQLException;

/** Database work that uses one connection and returns a result. */
@FunctionalInterface
public interface SqlWork<T> {
    T run(Connection connection) throws SQLException;
}
