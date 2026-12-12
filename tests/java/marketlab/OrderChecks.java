package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.execute;
import static marketlab.Checks.message;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.CartService;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.NewAccount;
import marketlab.service.Role;

/** Placing orders. Starts with fresh sample data. */
final class OrderChecks {

    private static final int DENIZ = 1;
    private static final int SELIN = 5;
    private static final int CAN = 6;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        success(db);
        failures(db);
        simultaneous(db);
        consistent(db);
    }

    private static void success(Db db) throws Exception {
        CartService cart = new CartService(db);
        CheckoutService checkout = new CheckoutService(db);

        // Deniz: one mug in the cart, plus 18 of 22 headphones, which no single warehouse has.
        int istanbul = stock(db, 1, 1, 1);
        int ankara = stock(db, 1, 1, 2);
        int wanted = istanbul + 2;
        cart.add(DENIZ, 1, wanted);
        Checkout form = checkout.prepare(DENIZ);
        long total = 44900 + 249900L * wanted;
        check(form.lines().size() == 2 && form.price().totalCents() == total && form.price().payCents() == total - total * 5 / 100,
                "the form shows the total and the 5% loyalty discount");
        check(form.addresses().size() == 2 && form.pickupPoints().size() == 2 && form.paymentMethods().size() == 2,
                "the form offers the customer's own addresses and payment methods");
        Checkout.Placed placed = checkout.place(DENIZ, new Checkout.Request(1, 2, null, 4, form.price().payCents()));
        int id = placed.orderId();
        check(id == 9 && placed.paidCents() == form.price().payCents(), "the order gets the next number: " + id);
        check(text(db, "SELECT address_id || ' ' || shipping_address_id || ' ' || status || ' ' || total_cents FROM orders WHERE order_id = " + id)
                .equals("1 2 placed " + total), "order with separate billing and delivery addresses");
        check(text(db, "SELECT string_agg(warehouse_id || ':' || quantity, ' ' ORDER BY warehouse_id) FROM stock_reservations WHERE order_id = "
                + id + " AND seller_id = 1").equals("1:" + istanbul + " 2:2"), "a line is split across two warehouses");
        check(stock(db, 1, 1, 1) == 0 && stock(db, 1, 1, 2) == ankara - 2, "stock is reduced exactly once");
        check(text(db, "SELECT p.status || ' ' || p.amount_cents || ' ' || t.kind || ' ' || t.amount_cents FROM payments p JOIN payment_transactions t USING (payment_id) WHERE p.order_id = "
                + id).equals("paid " + placed.paidCents() + " capture " + placed.paidCents()), "payment and capture");
        check(text(db, "SELECT i.total_cents || ' ' || SUM(l.amount_cents) || ' ' || MIN(t.name) FROM invoices i JOIN invoice_lines l USING (invoice_id) JOIN tax_rates t USING (tax_rate_id) WHERE i.order_id = "
                + id + " GROUP BY i.total_cents").equals(total + " " + total + " Standard VAT"), "invoice with the VAT rate of the billing country");
        check(count(db, "order_status_events WHERE order_id = " + id + " AND status = 'placed'") == 1, "status history");
        check(cart.lines(DENIZ).isEmpty(), "the cart is empty after the order");
        AccountService accounts = new AccountService(db);
        check(accounts.summary(accounts.all().get(0)).get("Open orders").equals("3"), "the home screen counts the new order");

        // Selin has two batches of notebooks in Ankara: the older one is used first.
        form = checkout.prepare(SELIN);
        int older = quantity(db, 12);
        cart.changeQuantity(SELIN, 3, older + 1);
        form = checkout.prepare(SELIN);
        placed = checkout.place(SELIN, new Checkout.Request(3, null, 2, 2, form.price().payCents()));
        check(quantity(db, 12) == 0 && quantity(db, 13) == 9, "the oldest batch is used first");
        check(placed.paidCents() == 34900L * (older + 1), "no discount in Bronze");
        check(count(db, "orders WHERE order_id = " + placed.orderId() + " AND pickup_point_id = 2 AND shipping_address_id IS NULL") == 1,
                "order for a pickup point");

        // A new customer starts without an address and a payment method.
        Account yeni = new AccountService(db).register(new NewAccount(Role.CUSTOMER, "Yeni", "yeni@example.test", "", null, "", null));
        cart.add(yeni.id(), 5, 1);
        check(checkout.prepare(yeni.id()).addresses().isEmpty(), "a new customer can open the form");
        message(() -> checkout.place(yeni.id(), new Checkout.Request(null, null, 1, null, 44900)), "Choose a billing address.");
    }

    private static void failures(Db db) throws Exception {
        CartService cart = new CartService(db);
        CheckoutService checkout = new CheckoutService(db);
        cart.add(CAN, 6, 2);
        cart.add(CAN, 4, 7);
        long price = 2 * 29900 + 7 * 129900;
        Checkout.Request good = new Checkout.Request(4, 4, null, 3, price);
        String before = snapshot(db);

        message(() -> checkout.place(CAN, new Checkout.Request(4, null, null, 3, price)), "Choose a delivery address or a pickup point.");
        message(() -> checkout.place(CAN, new Checkout.Request(4, 4, 1, 3, price)), "Choose a delivery address or a pickup point.");
        message(() -> checkout.place(CAN, new Checkout.Request(4, 4, null, null, price)), "Choose a payment method.");
        message(() -> checkout.place(CAN, new Checkout.Request(1, 4, null, 3, price)), "address is no longer in your account");
        message(() -> checkout.place(CAN, new Checkout.Request(4, 1, null, 3, price)), "address is no longer in your account");
        message(() -> checkout.place(CAN, new Checkout.Request(4, 4, null, 1, price)), "payment method is no longer in your account");
        message(() -> checkout.place(CAN, new Checkout.Request(4, null, 99, 3, price)), "linked record no longer exists");
        message(() -> checkout.place(CAN, new Checkout.Request(4, 4, null, 3, price - 1)), "The price has changed.");

        // The first line could be reserved, the second can't: nothing may be left behind.
        change(db, "UPDATE stock_positions SET available_qty = 6 WHERE seller_id = 2 AND variant_id = 4");
        message(() -> checkout.place(CAN, good), "Only 6 of Desk Lamp (White) left in stock.");
        change(db, "UPDATE stock_positions SET available_qty = 0 WHERE seller_id = 2 AND variant_id = 4");
        message(() -> checkout.place(CAN, good), "Desk Lamp (White) is out of stock.");
        change(db, "UPDATE stock_positions SET available_qty = 7 WHERE seller_id = 2 AND variant_id = 4");
        change(db, "UPDATE stock_batches SET quantity = 6 WHERE batch_id = 8");
        message(() -> checkout.place(CAN, good), "stock records of Desk Lamp (White) don't match");
        change(db, "UPDATE stock_batches SET quantity = 7 WHERE batch_id = 8");
        change(db, "UPDATE listings SET active = FALSE WHERE listing_id = 6");
        message(() -> checkout.place(CAN, good), "Pen Set (Five pack) is no longer sold.");
        change(db, "UPDATE listings SET active = TRUE WHERE listing_id = 6");
        change(db, "UPDATE payment_methods SET expires_on = CURRENT_DATE - 1 WHERE payment_method_id = 3");
        message(() -> checkout.place(CAN, good), "This payment method has expired.");
        change(db, "UPDATE payment_methods SET expires_on = NULL WHERE payment_method_id = 3");
        check(snapshot(db).equals(before), "a failed order leaves no record and no stock change");

        checkout.place(CAN, good);
        check(stock(db, 2, 4, 2) == 0, "the last items can be ordered");
        message(() -> checkout.place(CAN, good), "Your cart is empty.");
    }

    /** More customers than stock, with the same two products in opposite order. */
    private static void simultaneous(Db db) throws Exception {
        CartService cart = new CartService(db);
        CheckoutService checkout = new CheckoutService(db);
        AccountService accounts = new AccountService(db);
        int backpacks = stock(db, 2, 9, 1);
        int customers = 16;
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < customers; i++) {
            int id = accounts.register(new NewAccount(Role.CUSTOMER, "Customer " + i, "c" + i + "@example.test", "", null, "", null)).id();
            change(db, "INSERT INTO addresses(account_id, city_id, label, street, postal_code) VALUES (" + id + ", 1, 'Home', 'Street', '1')");
            change(db, "INSERT INTO payment_methods(customer_id, method_type, masked_number) VALUES (" + id + ", 'wallet', '**** 0000')");
            cart.add(id, i % 2 == 0 ? 9 : 6, 1);
            cart.add(id, i % 2 == 0 ? 6 : 9, 1);
            ids.add(id);
        }
        // Each customer also presses the button twice.
        ExecutorService threads = Executors.newFixedThreadPool(customers * 2);
        int placed = 0;
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int id : ids) {
                Checkout form = checkout.prepare(id);
                Checkout.Request request = new Checkout.Request(form.addresses().get(0).id(), form.addresses().get(0).id(), null,
                        form.paymentMethods().get(0).id(), form.price().payCents());
                for (int i = 0; i < 2; i++) {
                    results.add(threads.submit(() -> {
                        try {
                            checkout.place(id, request);
                            return "placed";
                        } catch (UserException | SQLException e) {
                            return DbErrors.message(e);
                        }
                    }));
                }
            }
            for (Future<String> result : results) {
                String answer = result.get();
                placed += answer.equals("placed") ? 1 : 0;
                if (!answer.equals("placed") && !answer.contains("out of stock") && !answer.equals("Your cart is empty.")) {
                    throw new AssertionError(answer);
                }
            }
        } finally {
            threads.shutdown();
        }
        check(placed == backpacks && stock(db, 2, 9, 1) == 0, "32 simultaneous orders for " + backpacks + " backpacks: " + placed + " placed");
        check(text(db, "SELECT COALESCE(MAX(n), 0) FROM (SELECT COUNT(*) AS n FROM orders WHERE customer_id >= "
                + ids.get(0) + " GROUP BY customer_id) x").equals("1"), "pressing the button twice places one order");
    }

    /** The rules that must hold for all orders, old and new. */
    private static void consistent(Db db) throws Exception {
        check(count(db, """
                (SELECT 1 FROM stock_positions p LEFT JOIN stock_batches b USING (seller_id, variant_id, warehouse_id)
                 GROUP BY p.seller_id, p.variant_id, p.warehouse_id HAVING p.available_qty <> COALESCE(SUM(b.quantity), 0)) x""") == 0,
                "available stock equals the sum of its batches");
        check(count(db, """
                (SELECT 1 FROM stock_batches b LEFT JOIN stock_movements m USING (batch_id)
                 GROUP BY b.batch_id HAVING b.quantity <> COALESCE(SUM(m.quantity_delta), 0)) x""") == 0,
                "every batch equals the sum of its movements");
        check(count(db, """
                orders o WHERE status <> 'cancelled' AND (total_cents <> (SELECT SUM(quantity * unit_price_cents) FROM order_lines l WHERE l.order_id = o.order_id)
                OR (SELECT SUM(quantity) FROM order_lines l WHERE l.order_id = o.order_id)
                   <> (SELECT SUM(quantity) FROM stock_reservations r WHERE r.order_id = o.order_id))""") == 0,
                "totals and reservations match the order lines");
    }

    private static void change(Db db, String sql) throws SQLException {
        db.transaction(c -> execute(c, sql));
    }

    private static int stock(Db db, int seller, int variant, int warehouse) throws SQLException {
        return Integer.parseInt(text(db, "SELECT available_qty FROM stock_positions WHERE seller_id = " + seller
                + " AND variant_id = " + variant + " AND warehouse_id = " + warehouse));
    }

    private static int quantity(Db db, int batch) throws SQLException {
        return Integer.parseInt(text(db, "SELECT quantity FROM stock_batches WHERE batch_id = " + batch));
    }

    /** The contents of everything an order writes to. */
    private static String snapshot(Db db) throws SQLException {
        StringBuilder all = new StringBuilder();
        for (String table : List.of("orders", "order_lines", "stock_reservations", "stock_positions", "stock_batches", "stock_movements",
                "order_status_events", "payments", "payment_transactions", "invoices", "invoice_lines", "cart_lines")) {
            all.append(table).append(text(db, "SELECT md5(string_agg(x, '|' ORDER BY x)) FROM (SELECT t::text AS x FROM " + table + " t) y"));
        }
        return all.toString();
    }

    private static String text(Db db, String sql) throws SQLException {
        return db.read(c -> {
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
                r.next();
                return r.getString(1);
            }
        });
    }
}
