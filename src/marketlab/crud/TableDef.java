package marketlab.crud;

import java.util.List;

/**
 * Describes one table for the shared list and form. A new form screen needs only a definition.
 * Names and labels come from the code, never from the user, so they are safe to put into SQL.
 */
public final class TableDef {

    final String table;
    public final String title;
    /** What one record is called, as in "New city". */
    public final String recordName;
    final List<String> key;
    public final List<FieldDef> fields;
    private String orderBy;
    private String ownerColumn;
    private Object ownerId;
    private String refusedWhen;
    private String refusedMessage;
    private boolean editOnly;
    private String fixedWhen;
    private String fixedMessage;
    private String duplicateMessage = "A record with the same value already exists.";

    private TableDef(String table, String title, String recordName, List<String> key, List<FieldDef> fields) {
        this.table = table;
        this.title = title;
        this.recordName = recordName;
        this.key = key;
        this.fields = fields;
        this.orderBy = String.join(", ", key);
    }

    static TableDef of(String table, String title, String recordName, List<String> key, FieldDef... fields) {
        return new TableDef(table, title, recordName, key, List.of(fields));
    }

    /** Output columns, as in "country_code, name". The default is the key. */
    TableDef orderBy(String columns) {
        orderBy = columns;
        return this;
    }

    TableDef duplicate(String message) {
        duplicateMessage = message;
        return this;
    }

    /** Limits the list and every change to the records of one owner, who is filled in automatically. */
    TableDef ownedBy(String column, Object id) {
        ownerColumn = column;
        ownerId = id;
        return this;
    }

    /** Refuses to save a record for which the condition is true. In the condition, t is the table of the form. */
    TableDef refusedWhen(String condition, String message) {
        refusedWhen = condition;
        refusedMessage = message;
        return this;
    }

    String refusedWhen() {
        return refusedWhen;
    }

    String refusedMessage() {
        return refusedMessage;
    }

    /** For records that are made elsewhere in the application. */
    TableDef editOnly() {
        editOnly = true;
        return this;
    }

    public boolean isEditOnly() {
        return editOnly;
    }

    /** Whether a saved record has anything that can be changed. */
    public boolean canEdit() {
        return fields.stream().anyMatch(f -> !f.isReadOnly() && !isFixed(f));
    }

    /** A key or a fixed field can be chosen for a new record but not changed later. */
    public boolean isFixed(FieldDef field) {
        return key.contains(field.column) || field.isFixed();
    }

    /** Refuses to change a record while the condition is true. In the condition, t is the table of the form. */
    TableDef fixedWhen(String condition, String message) {
        fixedWhen = condition;
        fixedMessage = message;
        return this;
    }

    String fixedWhen() {
        return fixedWhen;
    }

    String fixedMessage() {
        return fixedMessage;
    }

    String ownerColumn() {
        return ownerColumn;
    }

    Object ownerId() {
        return ownerId;
    }

    String order() {
        return orderBy;
    }

    String duplicateMessage() {
        return duplicateMessage;
    }
}
