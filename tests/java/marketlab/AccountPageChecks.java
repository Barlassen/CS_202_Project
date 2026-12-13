package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;

import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.crud.Row;
import marketlab.crud.TableDef;
import marketlab.db.Db;
import marketlab.service.NotificationService;
import marketlab.service.Option;
import marketlab.service.WishlistService;

/** Addresses, payment methods, wishlists and notifications. Starts with fresh sample data. */
final class AccountPageChecks {

    private static final int DENIZ = 1;
    private static final int SELIN = 5;
    private static final int CAN = 6;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        usedRecords(db);
        wishlists(db);
        notifications(db);
    }

    /** Orders and invoices show the address, so it must stay what it was. */
    private static void usedRecords(Db db) throws Exception {
        CrudService records = new CrudService(db);
        TableDef addresses = Definitions.addresses(DENIZ);
        Row home = find(records, addresses, "label", "Home");
        message(() -> records.update(addresses, home, changed(home, "street", "Somewhere else 1")), "This address belongs to an order, so it can't be changed.");
        message(() -> records.delete(addresses, home), "This address can't be deleted because it's used in");
        Map<String, Object> values = changed(home, "label", "New flat");
        values.put("street", "Yeni Sokak 3");
        records.insert(addresses, values);
        Row added = find(records, addresses, "label", "New flat");
        records.update(addresses, added, changed(added, "street", "Yeni Sokak 4"));
        check(find(records, addresses, "label", "New flat").values().get("street").equals("Yeni Sokak 4"), "an address without orders can be changed");
        records.delete(addresses, find(records, addresses, "label", "New flat"));
        check(records.list(addresses).size() == 2, "and deleted");

        TableDef methods = Definitions.paymentMethods(DENIZ);
        String used = OrderChecks.text(db, "SELECT MIN(payment_method_id)::text FROM payments WHERE customer_id = 1");
        Row card = records.list(methods).stream().filter(r -> r.key().get("payment_method_id").toString().equals(used)).findFirst().orElseThrow();
        message(() -> records.update(methods, card, changed(card, "masked_number", "**** 9999")), "An order was paid with this payment method");
    }

    private static void wishlists(Db db) throws Exception {
        WishlistService wishlists = new WishlistService(db);
        check(wishlists.lists(DENIZ).stream().map(Option::label).toList().equals(List.of("Favorites")) && wishlists.items(DENIZ, 1).size() == 2
                && wishlists.items(SELIN, 1).isEmpty(), "customers see only their own wishlists");
        message(() -> wishlists.create(DENIZ, " "), "Enter a name for the wishlist.");
        message(() -> wishlists.create(DENIZ, "favorites"), "You already have a wishlist with this name.");
        int gifts = wishlists.create(DENIZ, " Gifts ");
        message(() -> wishlists.rename(DENIZ, gifts, "Favorites"), "You already have a wishlist with this name.");
        wishlists.rename(DENIZ, gifts, "GIFTS");
        wishlists.save(DENIZ, gifts, "", 12);
        message(() -> wishlists.save(DENIZ, gifts, "", 12), "This offer is already in that wishlist.");
        check(wishlists.items(DENIZ, gifts).get(0).availability().equals("No longer sold"), "an offer that is no longer sold stays in the list");
        wishlists.save(DENIZ, null, "Desk", 4);
        check(wishlists.lists(DENIZ).stream().map(Option::label).toList().equals(List.of("Desk", "Favorites", "GIFTS")), "saving can make a new wishlist");
        message(() -> wishlists.save(DENIZ, null, "Desk", 5), "You already have a wishlist with this name.");
        message(() -> wishlists.save(DENIZ, null, "Broken", 999), "A linked record");
        check(wishlists.lists(DENIZ).size() == 3, "a failed save doesn't leave an empty wishlist");

        message(() -> wishlists.save(SELIN, gifts, "", 4), "This wishlist no longer exists.");
        message(() -> wishlists.rename(SELIN, gifts, "Mine"), "This wishlist no longer exists.");
        message(() -> wishlists.remove(SELIN, gifts, 12), "This wishlist no longer exists.");
        message(() -> wishlists.delete(SELIN, gifts), "This wishlist no longer exists.");
        wishlists.remove(DENIZ, gifts, 12);
        check(wishlists.items(DENIZ, gifts).isEmpty(), "an offer is removed");
        wishlists.delete(DENIZ, 1);
        check(wishlists.lists(DENIZ).size() == 2 && count(db, "wishlist_items WHERE wishlist_id = 1") == 0, "a wishlist is deleted with its offers");

        List<String> answers = ShippingChecks.together(() -> "" + wishlists.create(CAN, "Bike"), () -> "" + wishlists.create(CAN, "bike"),
                () -> "" + wishlists.create(CAN, "BIKE"));
        check(answers.stream().filter("done"::equals).count() == 1 && wishlists.lists(CAN).size() == 1, "the same name three times at once: one wins");
    }

    private static void notifications(Db db) throws Exception {
        NotificationService notifications = new NotificationService(db);
        check(notifications.list(DENIZ).stream().map(n -> n.id() + (n.read() ? " read" : " new")).toList().equals(List.of("2 new", "1 read")),
                "own notifications, newest first");
        notifications.markRead(SELIN, 2);
        check(!notifications.list(DENIZ).get(0).read(), "another customer can't mark them");
        String readAt = OrderChecks.text(db, "SELECT read_at::text FROM customer_notifications WHERE notification_id = 1");
        notifications.markRead(DENIZ, 1);
        notifications.markRead(DENIZ, 2);
        check(notifications.list(DENIZ).stream().allMatch(NotificationService.Notification::read)
                && OrderChecks.text(db, "SELECT read_at::text FROM customer_notifications WHERE notification_id = 1").equals(readAt), "marked as read once");
        db.transaction(c -> {
            try (Statement s = c.createStatement()) {
                return s.executeUpdate("INSERT INTO customer_notifications(customer_id, message) VALUES (1, 'One'), (1, 'Two')");
            }
        });
        notifications.markAllRead(DENIZ);
        check(count(db, "customer_notifications WHERE customer_id = 1 AND read_at IS NULL") == 0
                && count(db, "customer_notifications WHERE customer_id = 6 AND read_at IS NULL") == 1, "marking all touches only the own ones");
    }

    private static Row find(CrudService records, TableDef def, String column, Object value) throws Exception {
        return records.list(def).stream().filter(r -> value.equals(r.values().get(column))).findFirst().orElseThrow();
    }

    private static Map<String, Object> changed(Row row, String column, Object value) {
        Map<String, Object> values = new HashMap<>(row.values());
        values.put(column, value);
        return values;
    }
}
