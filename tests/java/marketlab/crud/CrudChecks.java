package marketlab.crud;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.execute;
import static marketlab.Checks.message;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import marketlab.db.Db;

/** The shared list and form, with the definitions of the form screens. It expects the sample data. */
public final class CrudChecks {

    private CrudChecks() {
    }

    public static void run(Db db) throws Exception {
        typedValues();
        definitions(db);
        records(db);
        ownRecords(db);
    }

    private static void typedValues() throws Exception {
        FieldDef price = FieldDef.of(FieldType.MONEY, "x", "Price");
        check(price.parse("1299,90").equals(129990) && price.parse(" 1299.9 ").equals(129990), "money accepts a comma or a point");
        check(price.type.format(129990).equals("1299.90") && price.type.format(5).equals("0.05"), "money is shown with two decimals");
        message(() -> price.parse("1,299.90"), "Price: Enter an amount like 1299.90.");
        message(() -> price.parse("1,299"), "Price: Enter an amount");
        message(() -> price.parse("99999999999"), "Price: Enter an amount");
        message(() -> price.parse(" "), "Price is required.");
        FieldDef rate = FieldDef.of(FieldType.DECIMAL, "x", "Rate").between(0, 100);
        check(rate.parse("12,5").equals(new BigDecimal("12.5")), "a decimal comma is accepted");
        message(() -> rate.parse("100.01"), "Rate: Enter a value between 0 and 100.");
        message(() -> rate.parse("-1"), "between 0 and 100");
        message(() -> rate.parse("1e2"), "at most two decimals");
        message(() -> FieldDef.of(FieldType.DATE, "x", "Date").parse("2026-02-30"), "Date: Enter a date like");
        message(() -> FieldDef.of(FieldType.INTEGER, "x", "Points").parse("3000000000"), "Points: Enter a whole number.");
        check(FieldDef.of(FieldType.DATE_TIME, "x", "Time").parse("2026-12-31 14:30").equals(LocalDateTime.of(2026, 12, 31, 14, 30)),
                "date and time");
        check(FieldDef.text("x", "X").optional().parse("") == null, "an optional field can be empty");
    }

    /** Every definition must match the database: names, required fields and references. */
    private static void definitions(Db db) throws Exception {
        CrudService service = new CrudService(db);
        List<TableDef> all = new ArrayList<>();
        for (List<Section> screen : List.of(Definitions.locationsAndTax(), Definitions.products(), Definitions.warehouses(),
                Definitions.sellers(), Definitions.organization())) {
            for (Section section : screen) {
                all.add(section.table());
                if (section.details() != null) {
                    all.addAll(section.details().apply(1));
                }
            }
        }
        all.add(Definitions.addresses(1));
        all.add(Definitions.paymentMethods(1));
        all.add(Definitions.promotions(1));
        all.add(Definitions.coupons(1));
        all.add(Definitions.suppliers(1));
        for (TableDef def : all) {
            int rows = service.list(def).size();
            String owner = def.ownerColumn() == null ? "" : " WHERE " + def.ownerColumn() + " = " + def.ownerId();
            check(rows == count(db, def.table + owner) && rows > 0, def.title + ": " + rows + " records listed");
            service.options(def).forEach((column, list) -> check(!list.isEmpty(), def.title + ": choices for " + column));
            Map<String, Boolean> mustFill = db.read(c -> {
                try (PreparedStatement s = c.prepareStatement("""
                        SELECT column_name, is_nullable = 'NO' AND column_default IS NULL AND is_identity = 'NO'
                               AND is_generated = 'NEVER'
                        FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = ?""")) {
                    s.setString(1, def.table);
                    try (ResultSet r = s.executeQuery()) {
                        Map<String, Boolean> columns = new HashMap<>();
                        while (r.next()) {
                            columns.put(r.getString(1), r.getBoolean(2));
                        }
                        return columns;
                    }
                }
            });
            mustFill.remove(def.ownerColumn());
            for (FieldDef f : def.fields) {
                if (!f.isReadOnly()) {
                    check(f.isRequired() == mustFill.get(f.column) || f.initialValue() != null, def.title + ": " + f.label + " required = " + f.isRequired());
                }
                mustFill.remove(f.column);
            }
            check(def.isEditOnly() || !mustFill.containsValue(true), def.title + ": no required column is missing from the form");
        }
    }

    private static void records(Db db) throws Exception {
        CrudService service = new CrudService(db);
        List<TableDef> defs = Definitions.locationsAndTax().stream().map(Section::table).toList();
        TableDef countries = defs.get(0);
        TableDef cities = defs.get(1);
        TableDef rates = defs.get(4);

        Map<String, Object> country = service.insert(countries, Map.of("country_code", "FR", "name", "France"));
        Map<String, Object> city = service.insert(cities, Map.of("country_code", "FR", "name", "Paris"));
        Row paris = find(service, cities, city);
        check(paris.text(cities.fields.get(0)).equals("France"), "a foreign key is shown by name");
        message(() -> service.insert(cities, Map.of("country_code", "FR", "name", "Paris")), "This country already has a city");
        message(() -> service.insert(countries, Map.of("country_code", "FX", "name", "France")), "code or name already exists");
        message(() -> service.delete(countries, find(service, countries, country)), "This country can't be deleted because it's used in \"cities\".");

        // Two people edit the same record: each change is kept.
        service.update(cities, paris, Map.of("country_code", "FR", "name", "Lyon"));
        service.update(cities, paris, Map.of("country_code", "DE", "name", "Paris"));
        Row both = find(service, cities, city);
        check(both.values().get("name").equals("Lyon") && both.values().get("country_code").equals("DE"), "changes to different fields are both kept");
        service.update(cities, both, both.values());
        service.delete(cities, both);
        message(() -> service.delete(cities, both), "no longer exists");
        message(() -> service.update(cities, both, Map.of("name", "Nice")), "no longer exists");
        service.delete(countries, find(service, countries, country));
        check(count(db, "countries") == 2, "unused records can be deleted");

        String hostile = "x'); DROP TABLE tax_rates; --";
        Map<String, Object> rate = service.insert(rates, Map.of("country_code", "TR", "name", hostile, "rate_percent", new BigDecimal("1.5")));
        Row saved = find(service, rates, rate);
        check(saved.values().get("name").equals(hostile) && saved.text(rates.fields.get(2)).equals("1.50"), "typed text is never run as SQL");
        service.delete(rates, saved);
        db.transaction(c -> execute(c, "INSERT INTO countries VALUES ('ZZ', 'Temporary')"));
        Row temporary = find(service, countries, Map.of("country_code", "ZZ"));
        db.transaction(c -> execute(c, "DELETE FROM countries WHERE country_code = 'ZZ'"));
        message(() -> service.insert(cities, Map.of("country_code", "ZZ", "name", "X")), "A linked record no longer exists");
        message(() -> service.delete(countries, temporary), "no longer exists");
    }

    private static void ownRecords(Db db) throws Exception {
        CrudService service = new CrudService(db);
        TableDef deniz = Definitions.paymentMethods(1);
        TableDef can = Definitions.paymentMethods(6);
        FieldDef number = deniz.fields.get(1);
        check(number.parse("4111 1111-1111 1234").equals("**** 1234"), "a full card number is reduced to its last four digits");
        message(() -> number.parse("123"), "at least the last 4 digits");
        Map<String, Object> key = service.insert(deniz, Map.of("method_type", "card", "masked_number", "**** 1234"));
        Row mine = find(service, deniz, key);
        check(count(db, "payment_methods WHERE customer_id = 1 AND masked_number = '**** 1234'") == 1, "a new record belongs to its owner");
        message(() -> service.update(can, mine, Map.of("method_type", "wallet")), "no longer exists");
        message(() -> service.delete(can, mine), "no longer exists");
        service.delete(deniz, mine);
        check(count(db, "payment_methods") == 4, "only the owner can delete a record");
    }

    private static Row find(CrudService service, TableDef def, Map<String, Object> key) throws Exception {
        return service.list(def).stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
    }
}
