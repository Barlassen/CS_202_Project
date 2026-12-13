package marketlab.crud;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import marketlab.db.UserException;

/** How the value of a field is read from the database, shown and typed in. */
public enum FieldType {
    TEXT(String.class, null),
    LONG_TEXT(String.class, null),
    INTEGER(Integer.class, "Enter a whole number."),
    DECIMAL(BigDecimal.class, "Enter a number with at most two decimals, like 12.50."),
    /** Stored in cents, shown as 1299.90. */
    MONEY(Integer.class, "Enter an amount like 1299.90."),
    DATE(LocalDate.class, "Enter a date like 2026-12-31."),
    DATE_TIME(LocalDateTime.class, "Enter a date and time like 2026-12-31 14:30."),
    YES_NO(Boolean.class, null),
    /** One value of a fixed list. */
    CHOICE(String.class, null),
    /** A foreign key, shown by the name of the record it refers to. */
    REFERENCE(Object.class, null);

    // "uuuu" with STRICT rejects dates such as 2026-02-30 instead of moving them.
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT);

    final Class<?> javaClass;
    private final String hint;

    FieldType(Class<?> javaClass, String hint) {
        this.javaClass = javaClass;
        this.hint = hint;
    }

    public boolean isNumber() {
        return this == INTEGER || this == DECIMAL || this == MONEY;
    }

    Object read(ResultSet r, String column) throws SQLException {
        return this == REFERENCE ? r.getObject(column) : r.getObject(column, javaClass);
    }

    /** How a date has to be typed, for the label in the form. */
    public String pattern() {
        return switch (this) {
            case DATE -> "yyyy-mm-dd";
            case DATE_TIME -> "yyyy-mm-dd hh:mm";
            default -> "";
        };
    }

    public String format(Object value) {
        if (value == null) {
            return "";
        }
        return switch (this) {
            case MONEY -> BigDecimal.valueOf((Integer) value, 2).toPlainString();
            case DATE -> DATE_FORMAT.format((LocalDate) value);
            case DATE_TIME -> DATE_TIME_FORMAT.format((LocalDateTime) value);
            case YES_NO -> (Boolean) value ? "Yes" : "No";
            case CHOICE -> value.toString().replace('_', ' ');
            default -> value.toString();
        };
    }

    /** Converts typed text that isn't blank. Both 12.5 and 12,5 are accepted. */
    public Object parse(String text) {
        try {
            return switch (this) {
                case INTEGER -> Integer.valueOf(text);
                case DECIMAL -> decimal(text);
                case MONEY -> decimal(text).movePointRight(2).intValueExact();
                case DATE -> LocalDate.parse(text, DATE_FORMAT);
                case DATE_TIME -> LocalDateTime.parse(text, DATE_TIME_FORMAT);
                default -> text;
            };
        } catch (ArithmeticException | NumberFormatException | DateTimeParseException e) {
            throw new UserException(hint);
        }
    }

    private static BigDecimal decimal(String text) {
        if (!text.matches("-?[0-9]{1,12}([.,][0-9]{1,2})?")) {
            throw new NumberFormatException(text);
        }
        return new BigDecimal(text.replace(',', '.'));
    }

    static BigDecimal asNumber(Object value, FieldType type) {
        BigDecimal number = value instanceof BigDecimal d ? d : new BigDecimal(BigInteger.valueOf((Integer) value));
        return type == MONEY ? number.movePointLeft(2) : number;
    }
}
