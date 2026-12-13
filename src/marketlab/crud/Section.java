package marketlab.crud;

import java.util.List;
import java.util.function.IntFunction;

/**
 * One tab of a form screen: a table, and the tables whose records belong to the selected record.
 * The details are made from the number of the selected record.
 */
public record Section(TableDef table, IntFunction<List<TableDef>> details) {

    static Section of(TableDef table) {
        return new Section(table, null);
    }

    static Section of(TableDef table, IntFunction<List<TableDef>> details) {
        return new Section(table, details);
    }
}
