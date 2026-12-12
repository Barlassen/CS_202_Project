package marketlab.crud;

import java.util.Map;

/** One record: the stored values by column, and the names of the records its foreign keys refer to. */
public record Row(Map<String, Object> key, Map<String, Object> values, Map<String, String> names) {

    public Object value(FieldDef field) {
        return values.get(field.column);
    }

    public String text(FieldDef field) {
        if (field.type == FieldType.REFERENCE) {
            String name = names.get(field.column);
            return name == null ? "" : name;
        }
        return field.type.format(value(field));
    }
}
