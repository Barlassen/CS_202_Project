package marketlab.crud;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.Option;

/** Lists, adds, changes and deletes the records of any table that has a definition. */
public final class CrudService {

    private final Db db;

    public CrudService(Db db) {
        this.db = db;
    }

    public List<Row> list(TableDef def) throws SQLException {
        List<String> columns = new ArrayList<>();
        for (String key : def.key) {
            columns.add("t." + key + " AS key_" + key);
        }
        for (FieldDef f : def.fields) {
            columns.add(f.select());
            if (f.reference != null) {
                columns.add("(SELECT " + f.reference.label() + " FROM " + f.reference.table() + " r WHERE r."
                        + f.reference.key() + " = t." + f.column + ") AS name_" + f.column);
            }
        }
        String sql = "SELECT " + String.join(", ", columns) + " FROM " + def.table + " t"
                + (def.ownerColumn() == null ? "" : " WHERE t." + def.ownerColumn() + " = ?") + " ORDER BY " + def.order();
        return db.read(c -> {
            try (PreparedStatement s = c.prepareStatement(sql)) {
                bind(s, List.of(), owner(def));
                try (ResultSet r = s.executeQuery()) {
                    List<Row> rows = new ArrayList<>();
                    while (r.next()) {
                        rows.add(row(def, r));
                    }
                    return rows;
                }
            }
        });
    }

    private static Row row(TableDef def, ResultSet r) throws SQLException {
        Map<String, Object> key = new LinkedHashMap<>();
        for (String column : def.key) {
            key.put(column, r.getObject("key_" + column));
        }
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (FieldDef f : def.fields) {
            values.put(f.column, f.type.read(r, f.column));
            if (f.reference != null) {
                names.put(f.column, r.getString("name_" + f.column));
            }
        }
        return new Row(key, values, names);
    }

    /** The records each foreign key in the form can refer to, by column. */
    public Map<String, List<Option<Object>>> options(TableDef def) throws SQLException {
        return db.read(c -> {
            Map<String, List<Option<Object>>> options = new LinkedHashMap<>();
            for (FieldDef f : def.fields) {
                if (f.reference != null && !f.isReadOnly()) {
                    options.put(f.column, options(c, f.reference));
                }
            }
            return options;
        });
    }

    private static List<Option<Object>> options(Connection c, FieldDef.Reference ref) throws SQLException {
        String sql = "SELECT r." + ref.key() + ", " + ref.label() + " FROM " + ref.table() + " r ORDER BY 2, 1";
        try (PreparedStatement s = c.prepareStatement(sql); ResultSet r = s.executeQuery()) {
            List<Option<Object>> options = new ArrayList<>();
            while (r.next()) {
                options.add(new Option<>(r.getObject(1), r.getString(2)));
            }
            return options;
        }
    }

    /** Adds a record and returns its key. Empty fields get the column's default value. */
    public Map<String, Object> insert(TableDef def, Map<String, Object> values) throws SQLException {
        Map<String, Object> filled = new LinkedHashMap<>(values);
        filled.values().removeIf(Objects::isNull);
        if (def.ownerColumn() != null) {
            filled.put(def.ownerColumn(), def.ownerId());
        }
        String sql = "INSERT INTO " + def.table + "(" + String.join(", ", filled.keySet()) + ") VALUES ("
                + String.join(", ", Collections.nCopies(filled.size(), "?")) + ") RETURNING " + String.join(", ", def.key);
        return write(def, () -> db.transaction(c -> {
            lockForRule(c, def);
            Map<String, Object> key = new LinkedHashMap<>();
            try (PreparedStatement s = c.prepareStatement(sql)) {
                bind(s, filled.values(), List.of());
                try (ResultSet r = s.executeQuery()) {
                    r.next();
                    for (String column : def.key) {
                        key.put(column, r.getObject(column));
                    }
                }
            }
            checkRule(c, def, key.values());
            return key;
        }));
    }

    /** Saves only the fields that were changed, so another user's change to a different field is kept. */
    public void update(TableDef def, Row original, Map<String, Object> values) throws SQLException {
        Map<String, Object> changed = new LinkedHashMap<>(values);
        changed.entrySet().removeIf(e -> Objects.equals(e.getValue(), original.values().get(e.getKey())));
        if (changed.isEmpty()) {
            return;
        }
        String set = changed.keySet().stream().map(column -> column + " = ?").collect(Collectors.joining(", "));
        write(def, () -> {
            change(def, "UPDATE " + def.table + " SET " + set, changed.values(), original, def.fixedWhen());
            return null;
        });
    }

    public void delete(TableDef def, Row row) throws SQLException {
        try {
            change(def, "DELETE FROM " + def.table, List.of(), row, null);
        } catch (SQLException e) {
            if (DbErrors.isForeignKeyViolation(e)) {
                throw new UserException("This " + def.recordName + " can't be deleted because it's used in \""
                        + DbErrors.table(e).replace('_', ' ') + "\".");
            }
            throw e;
        }
    }

    private void change(TableDef def, String sql, Collection<Object> values, Row row, String fixedWhen) throws SQLException {
        List<Object> where = where(def, row.key().values());
        db.transaction(c -> {
            lockForRule(c, def);
            if (fixedWhen != null && isFixed(c, def, fixedWhen, where)) {
                throw new UserException(def.fixedMessage());
            }
            try (PreparedStatement s = c.prepareStatement(sql + whereKey(def))) {
                bind(s, values, where);
                if (s.executeUpdate() == 0) {
                    throw new UserException("This record no longer exists. Someone else may have deleted it.");
                }
            }
            checkRule(c, def, row.key().values());
            return null;
        });
    }

    /** A rule can depend on other records of the table, so two changes at the same moment have to wait for each other. */
    private static void lockForRule(Connection c, TableDef def) throws SQLException {
        if (def.refusedWhen() != null) {
            try (Statement s = c.createStatement()) {
                s.execute("LOCK TABLE " + def.table + " IN SHARE ROW EXCLUSIVE MODE");
            }
        }
    }

    /** Looks at the record after it was written. The exception undoes the change. */
    private static void checkRule(Connection c, TableDef def, Collection<Object> key) throws SQLException {
        if (def.refusedWhen() != null && isTrue(c, "SELECT " + def.refusedWhen() + " FROM " + def.table + " t" + whereKey(def), where(def, key))) {
            throw new UserException(def.refusedMessage());
        }
    }

    /** The lock comes first: it waits for records that start to use this one, so that the condition sees them. */
    private static boolean isFixed(Connection c, TableDef def, String condition, List<Object> key) throws SQLException {
        isTrue(c, "SELECT TRUE FROM " + def.table + whereKey(def) + " FOR UPDATE", key);
        return isTrue(c, "SELECT " + condition + " FROM " + def.table + " t" + whereKey(def), key);
    }

    private static boolean isTrue(Connection c, String sql, List<Object> key) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, List.of(), key);
            try (ResultSet r = s.executeQuery()) {
                return r.next() && r.getBoolean(1);
            }
        }
    }

    private static String whereKey(TableDef def) {
        return def.key.stream().map(column -> column + " = ?").collect(Collectors.joining(" AND ", " WHERE ", ""))
                + (def.ownerColumn() == null ? "" : " AND " + def.ownerColumn() + " = ?");
    }

    /** The values for whereKey. */
    private static List<Object> where(TableDef def, Collection<Object> key) {
        List<Object> values = new ArrayList<>(key);
        values.addAll(owner(def));
        return values;
    }

    private static List<Object> owner(TableDef def) {
        return def.ownerColumn() == null ? List.of() : List.of(def.ownerId());
    }

    private static void bind(PreparedStatement s, Collection<Object> values, Collection<Object> key) throws SQLException {
        int i = 1;
        for (Object value : values) {
            s.setObject(i++, value);
        }
        for (Object value : key) {
            s.setObject(i++, value);
        }
    }

    private interface Write<T> {
        T run() throws SQLException;
    }

    private static <T> T write(TableDef def, Write<T> work) throws SQLException {
        try {
            return work.run();
        } catch (SQLException e) {
            if (DbErrors.isDuplicate(e)) {
                throw new UserException(def.duplicateMessage());
            }
            throw e;
        }
    }
}
