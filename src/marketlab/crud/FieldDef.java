package marketlab.crud;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import marketlab.db.UserException;

/** One column of a table as it appears in the list and in the form. Required unless optional() is called. */
public final class FieldDef {

    /** The table a foreign key refers to; label is an SQL expression in which r is that table. */
    record Reference(String table, String key, String label) {
    }

    public final String column;
    public final String label;
    public final FieldType type;
    final Reference reference;
    /** For a value that is calculated instead of stored. */
    private String sql;
    private final List<String> choices;
    private boolean required = true;
    private boolean readOnly;
    private boolean fixed;
    private Supplier<Object> initial = () -> null;
    private boolean upperCase;
    private boolean masked;
    private BigDecimal min;
    private BigDecimal max;
    private Pattern pattern;
    private String patternHint;

    private FieldDef(String column, String label, FieldType type, Reference reference, List<String> choices) {
        this.column = column;
        this.label = label;
        this.type = type;
        this.reference = reference;
        this.choices = choices;
    }

    static FieldDef of(FieldType type, String column, String label) {
        return new FieldDef(column, label, type, null, List.of());
    }

    static FieldDef text(String column, String label) {
        return of(FieldType.TEXT, column, label);
    }

    static FieldDef choice(String column, String label, String... choices) {
        return new FieldDef(column, label, FieldType.CHOICE, null, List.of(choices));
    }

    static FieldDef reference(String column, String label, String table, String key, String labelSql) {
        return new FieldDef(column, label, FieldType.REFERENCE, new Reference(table, key, labelSql), List.of());
    }

    /** A calculated value for the list. In the expression, t is the table of the form. */
    static FieldDef computed(FieldType type, String name, String label, String sql) {
        FieldDef field = of(type, name, label).readOnly();
        field.sql = sql;
        return field;
    }

    /** The expression that reads this field in a list. */
    String select() {
        return sql == null ? "t." + column : "(" + sql + ") AS " + column;
    }

    FieldDef optional() {
        required = false;
        return this;
    }

    /** Shown in the list only; the database fills it in. */
    FieldDef readOnly() {
        readOnly = true;
        return this;
    }

    /** Chosen for a new record and not changed later, because that would move what belongs to the record. */
    FieldDef fixed() {
        fixed = true;
        return this;
    }

    /** What the form of a new record starts with. */
    FieldDef startingWith(Supplier<Object> value) {
        initial = value;
        return this;
    }

    FieldDef upperCase() {
        upperCase = true;
        return this;
    }

    /** Keeps only the last four characters, so a full card number is never sent to the database. */
    FieldDef masked() {
        masked = true;
        return matching("(?s).*[0-9A-Za-z]{4}", "Enter at least the last 4 digits.");
    }

    FieldDef between(int lowest, int highest) {
        min = BigDecimal.valueOf(lowest);
        max = BigDecimal.valueOf(highest);
        return this;
    }

    FieldDef matching(String regex, String hint) {
        pattern = Pattern.compile(regex);
        patternHint = hint;
        return this;
    }

    public boolean isRequired() {
        return required;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public boolean isFixed() {
        return fixed;
    }

    /** The value a new record starts with, or null for an empty field. */
    public Object initialValue() {
        return initial.get();
    }

    public List<String> choices() {
        return choices;
    }

    /** Checks typed text and converts it to the value that is stored. */
    public Object parse(String input) {
        String text = input == null ? "" : input.strip();
        if (text.isEmpty()) {
            return checkRequired(null);
        }
        if (upperCase) {
            text = text.toUpperCase(Locale.ROOT);
        }
        if (masked) {
            text = text.replaceAll("[\\s-]", "");
        }
        if (pattern != null && !pattern.matcher(text).matches()) {
            throw new UserException(label + ": " + patternHint);
        }
        if (masked) {
            return "**** " + text.substring(text.length() - 4);
        }
        Object value;
        try {
            value = type.parse(text);
        } catch (UserException e) {
            throw new UserException(label + ": " + e.getMessage());
        }
        if (min != null) {
            BigDecimal number = FieldType.asNumber(value, type);
            if (number.compareTo(min) < 0 || number.compareTo(max) > 0) {
                throw new UserException(label + ": Enter a value between " + min + " and " + max + ".");
            }
        }
        return value;
    }

    /** For values that are chosen rather than typed. */
    public Object checkRequired(Object value) {
        if (value == null && required) {
            throw new UserException(label + " is required.");
        }
        return value;
    }
}
