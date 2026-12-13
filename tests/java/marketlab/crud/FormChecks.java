package marketlab.crud;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.execute;
import static marketlab.Checks.message;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.Installer;
import marketlab.service.SellerService;

/** The form screens for products, warehouses, sellers and the organization. Starts with fresh sample data. */
public final class FormChecks {

    private FormChecks() {
    }

    public static void run(Db db) throws Exception {
        new Installer(db, Path.of("")).install();
        everyTable(db);
        products(db);
        categories(db);
        warehouses(db);
        sellers(db);
        organization(db);
    }

    /** The application must use every table of the schema, not only the sample data. */
    private static void everyTable(Db db) throws Exception {
        String source = read(Path.of("src"));
        List<String> unused = Pattern.compile("CREATE TABLE (\\w+)").matcher(Files.readString(Path.of("marketlab_postgres.sql"))).results()
                .map(m -> m.group(1)).filter(table -> !Pattern.compile("\\b" + table + "\\b").matcher(source).find()).toList();
        check(unused.isEmpty(), "every table is used by the application " + unused);
        check(count(db, "information_schema.tables WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'") == 79, "there are 79 tables");
    }

    private static String read(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            StringBuilder text = new StringBuilder();
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                text.append(Files.readString(file));
            }
            return text.toString();
        }
    }

    private static void products(Db db) throws Exception {
        CrudService service = new CrudService(db);
        Section products = Definitions.products().get(0);
        Object product = service.insert(products.table(), Map.of("name", "Tea Pot", "category_id", 2, "brand_id", 3, "description", "Glass."))
                .get("product_id");
        TableDef variants = products.details().apply((Integer) product).get(0);
        TableDef pictures = products.details().apply((Integer) product).get(1);
        Map<String, Object> variant = service.insert(variants, Map.of("variant_name", "Small", "sku", "POT-S"));
        message(() -> service.insert(variants, Map.of("variant_name", "Large", "sku", "POT-S")), "Another variant already has this SKU.");
        check(service.list(variants).size() == 1 && service.list(products.details().apply(1).get(0)).size() == 2, "a variant belongs to its product");
        message(() -> service.delete(products.table(), find(service, products.table(), Map.of("product_id", product))),
                "This product can't be deleted because it's used in \"variants\".");

        TableDef values = Definitions.products().get(1).table();
        Map<String, Object> value = Map.of("variant_id", variant.get("variant_id"), "attribute_id", 2, "value", "0.5 l");
        Map<String, Object> key = service.insert(values, value);
        message(() -> service.insert(values, value), "This variant already has a value for that attribute.");
        Row saved = find(service, values, key);
        check(saved.text(values.fields.get(0)).equals("Tea Pot (Small)") && saved.text(values.fields.get(1)).equals("Size"), "a value is shown with its product");
        check(values.isFixed(values.fields.get(0)) && !values.isFixed(values.fields.get(2)), "the variant of a value can't be changed");

        check(pictures.fields.get(2).initialValue().equals(0), "the first picture starts at position 0");
        message(() -> pictures.fields.get(1).parse("C:\\pot.jpg"), "Link: Enter a link that starts with https://.");
        check(variants.fields.get(1).parse("pot-m").equals("POT-M"), "a SKU is stored in capitals");
        service.delete(values, saved);
        service.delete(variants, service.list(variants).get(0));
        service.delete(products.table(), find(service, products.table(), Map.of("product_id", product)));
        check(count(db, "products") == 8, "an unused product can be deleted");
    }

    private static void categories(Db db) throws Exception {
        CrudService service = new CrudService(db);
        TableDef categories = Definitions.products().get(2).table();
        Row electronics = find(service, categories, Map.of("category_id", 1));
        String refused = "A category can't be a part of itself or of one of its own subcategories.";
        message(() -> service.update(categories, electronics, Map.of("parent_id", 1)), refused);
        message(() -> service.update(categories, electronics, Map.of("parent_id", 4)), refused);
        Object speakers = service.insert(categories, Map.of("name", "Speakers", "parent_id", 4)).get("category_id");
        message(() -> service.update(categories, electronics, Map.of("parent_id", speakers)), refused);
        check(find(service, categories, Map.of("category_id", 1)).values().get("parent_id") == null, "a refused change is undone");
        service.update(categories, electronics, Map.of("parent_id", 2));
        check(find(service, categories, Map.of("category_id", 1)).text(categories.fields.get(1)).equals("Home"), "a category can move with its subcategories");
        Map<String, Object> top = new HashMap<>();
        top.put("parent_id", null);
        service.update(categories, find(service, categories, Map.of("category_id", 1)), top);
        service.delete(categories, find(service, categories, Map.of("category_id", speakers)));

        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                Row one = find(service, categories, Map.of("category_id", 1));
                Row two = find(service, categories, Map.of("category_id", 2));
                Future<String> first = threads.submit(() -> result(() -> service.update(categories, one, Map.of("parent_id", 2))));
                Future<String> second = threads.submit(() -> result(() -> service.update(categories, two, Map.of("parent_id", 1))));
                if (first.get().equals("done") == second.get().equals("done") || !(first.get() + second.get()).contains(refused)) {
                    throw new AssertionError(first.get() + " " + second.get());
                }
                db.transaction(c -> execute(c, "UPDATE categories SET parent_id = NULL WHERE category_id IN (1, 2)"));
            }
        } finally {
            threads.shutdown();
        }
        check(true, "two categories can't be moved into each other at the same moment");
    }

    private static void warehouses(Db db) throws Exception {
        CrudService service = new CrudService(db);
        Section warehouses = Definitions.warehouses().get(0);
        TableDef bins = warehouses.details().apply(1).get(0);
        TableDef inspections = warehouses.details().apply(1).get(1);
        check(service.list(bins).stream().mapToInt(r -> (Integer) r.values().get("units")).sum()
                == count(db, "stock_batches b, generate_series(1, b.quantity) WHERE b.warehouse_id = 1"), "bins show how many units they hold");
        message(() -> service.insert(bins, Map.of("zone_code", "A", "code", "A-01")), "This zone already has a bin with that code.");
        message(() -> service.delete(bins, service.list(bins).get(0)), "This storage bin can't be deleted because it's used in \"stock batches\".");
        LocalDateTime now = (LocalDateTime) inspections.fields.get(2).initialValue();
        check(now.isAfter(LocalDateTime.now().minusMinutes(2)), "an inspection starts with the current time");
        service.insert(inspections, Map.of("staff_id", 7, "result", "Passed", "inspected_at", now));
        check(service.list(inspections).size() == 2 && service.list(inspections).get(0).text(inspections.fields.get(0)).equals("Zeynep Koç"), "newest inspection first");
    }

    private static void sellers(Db db) throws Exception {
        CrudService service = new CrudService(db);
        Section sellers = Definitions.sellers().get(0);
        Object seller = service.insert(sellers.table(), Map.of("name", "Bahçe Dünyası", "owner_account_id", 2, "plan_id", 1)).get("seller_id");
        check(find(service, sellers.table(), Map.of("seller_id", seller)).values().get("verification").equals("none")
                && new SellerService(db).ofStaff(2).size() == 2, "a new seller without a verification, which its owner can manage");
        List<TableDef> details = sellers.details().apply((Integer) seller);

        TableDef staff = details.get(0);
        service.insert(staff, Map.of("staff_account_id", 3));
        message(() -> service.insert(staff, Map.of("staff_account_id", 3)), "This person already works for the seller.");
        check(new SellerService(db).ofStaff(3).size() == 2 && !staff.canEdit(), "an assigned staff member can work for the seller");
        service.delete(staff, service.list(staff).get(0));
        check(new SellerService(db).ofStaff(3).size() == 1, "and no longer after being removed");

        TableDef verifications = details.get(1);
        String rule = "An approved or rejected verification needs who checked it and when.";
        LocalDateTime now = LocalDateTime.now();
        message(() -> service.insert(verifications, Map.of("status", "approved")), rule);
        message(() -> service.insert(verifications, Map.of("status", "rejected", "checked_by", 3)), rule);
        message(() -> service.insert(verifications, Map.of("status", "pending", "checked_by", 3, "checked_at", now)), rule);
        service.insert(verifications, Map.of("status", "pending"));
        message(() -> service.update(verifications, service.list(verifications).get(0), Map.of("status", "approved")), rule);
        service.update(verifications, service.list(verifications).get(0), Map.of("status", "approved", "checked_by", 3, "checked_at", now));
        check(find(service, sellers.table(), Map.of("seller_id", seller)).values().get("verification").equals("approved"), "the verification is shown with the seller");

        TableDef accounts = details.get(3);
        check(accounts.fields.get(0).parse("TR33 0006 1005 1978 6457 8413 26").equals("**** 1326") && accounts.isFixed(accounts.fields.get(0)),
                "only the end of an IBAN is kept, and it can't be changed later");
        Object account = service.insert(accounts, Map.of("masked_iban", "**** 1326", "status", "pending")).get("payout_account_id");
        TableDef payouts = Definitions.sellers().get(1).table();
        Map<String, Object> payout = new HashMap<>(Map.of("payout_account_id", account, "period_start", LocalDate.of(2026, 12, 1),
                "period_end", LocalDate.of(2026, 11, 30), "amount_cents", 5000, "status", "scheduled"));
        message(() -> service.insert(payouts, payout), "The period can't end before it starts.");
        payout.put("period_end", LocalDate.of(2026, 12, 31));
        payout.put("paid_at", now);
        message(() -> service.insert(payouts, payout), "Enter when the payout was paid if its status is paid");
        payout.remove("paid_at");
        Map<String, Object> key = service.insert(payouts, payout);
        message(() -> service.update(payouts, find(service, payouts, key), Map.of("status", "paid")), "Enter when the payout was paid if its status is paid");
        service.update(payouts, find(service, payouts, key), Map.of("status", "paid", "paid_at", now));
        check(find(service, payouts, key).text(payouts.fields.get(0)).equals("Bahçe Dünyası (1326)"), "a payout shows the seller and the account");
        message(() -> service.delete(Definitions.sellers().get(2).table(), service.list(Definitions.sellers().get(2).table()).get(0)),
                "This commission plan can't be deleted because it's used in \"seller organizations\".");
    }

    private static void organization(Db db) throws Exception {
        CrudService service = new CrudService(db);
        List<Section> sections = Definitions.organization();
        TableDef staff = sections.get(1).table();
        TableDef couriers = sections.get(2).table();
        TableDef zones = sections.get(3).table();
        check(staff.isEditOnly() && couriers.isEditOnly(), "staff and couriers can't be added without an account");
        service.update(staff, find(service, staff, Map.of("account_id", 9)), Map.of("department_id", 3, "title", "Support agent"));
        check(find(service, staff, Map.of("account_id", 9)).text(staff.fields.get(2)).equals("Customer Support"), "a staff member changes departments");
        message(() -> service.update(couriers, find(service, couriers, Map.of("account_id", 4)), Map.of("vehicle_id", 2)),
                "Another courier already has this licence number or vehicle.");
        service.update(couriers, find(service, couriers, Map.of("account_id", 4)), Map.of("vehicle_id", 3));
        message(() -> service.insert(zones, Map.of("courier_id", 4, "delivery_zone_id", 1)), "This courier already works in that delivery zone.");
        service.insert(zones, Map.of("courier_id", 4, "delivery_zone_id", 4));
        check(service.list(zones).size() == 5 && !zones.canEdit(), "a courier gets another zone");
        TableDef services = sections.get(5).details().apply(2).get(0);
        service.insert(services, Map.of("service_code", "EXP", "name", "Fast", "max_delivery_days", 2));
        message(() -> service.insert(services, Map.of("service_code", "EXP", "name", "Faster", "max_delivery_days", 1)), "This carrier already has a service with that code.");
        check(service.list(services).size() == 2 && service.list(services).get(0).values().get("name").equals("Fast"), "a service belongs to its carrier");
        message(() -> service.delete(sections.get(0).table(), service.list(sections.get(0).table()).get(0)), "This department can't be deleted because it's used in \"staff\".");
    }

    private interface Change {
        void run() throws Exception;
    }

    private static String result(Change change) {
        try {
            change.run();
            return "done";
        } catch (Exception e) {
            return DbErrors.message(e);
        }
    }

    private static Row find(CrudService service, TableDef def, Map<String, Object> key) throws Exception {
        return service.list(def).stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
    }
}
