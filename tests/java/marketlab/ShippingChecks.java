package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;
import static marketlab.OrderChecks.change;
import static marketlab.OrderChecks.text;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.AccountService;
import marketlab.service.CartService;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.DeliveryService;
import marketlab.service.OrderService;
import marketlab.service.ShippingService;

/** Shipping by staff and delivery by couriers. Starts with fresh sample data. */
final class ShippingChecks {

    private static final int DENIZ = 1;
    private static final int ECE = 2;
    private static final int ASLI = 4;
    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int BURAK = 8;
    private static final int NOVA = 1;
    private static final int EV = 2;
    private static final int KAMPUS = 3;
    private static final int ISTANBUL = 1;
    private static final int ANKARA = 2;
    private static final ShippingService.CarrierService STANDARD = new ShippingService.CarrierService(1, "STD");

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        shipping(db);
        couriers(db);
        pickupPoint(db);
        simultaneous(db);
        OrderChecks.consistent(db);
        check(count(db, """
                orders o WHERE status = 'delivered' AND (EXISTS (SELECT 1 FROM shipments s JOIN packages p USING (package_id)
                  JOIN fulfillments f USING (fulfillment_id) WHERE f.order_id = o.order_id AND s.status <> 'delivered')
                OR (SELECT SUM(quantity) FROM order_lines l WHERE l.order_id = o.order_id)
                   <> (SELECT SUM(quantity) FROM fulfillment_lines l WHERE l.order_id = o.order_id))""") == 0,
                "everything in a delivered order was shipped and has arrived");
        check(count(db, """
                orders o WHERE status <> (SELECT status FROM order_status_events e WHERE e.order_id = o.order_id
                  ORDER BY event_at DESC, event_id DESC LIMIT 1)""") == 0, "the history ends with the status of the order");
    }

    private static void shipping(Db db) throws Exception {
        ShippingService shipping = new ShippingService(db);
        OrderService orders = new OrderService(db);
        AccountService accounts = new AccountService(db);
        check(shipping.waiting(ZEYNEP, EV).size() == 3 && shipping.waiting(ZEYNEP, KAMPUS).size() == 1 && shipping.waiting(ZEYNEP, NOVA).isEmpty(),
                "each seller sees what is left to ship, by order and warehouse");
        check(toShip(accounts).equals("2"), "the home screen counts the orders to ship");
        check(shipping.carrierServices().size() == 3, "three carrier services");
        message(() -> shipping.waiting(ECE, EV), "You no longer work for this seller.");
        message(() -> shipping.ship(ECE, KAMPUS, 7, ANKARA, Map.of(1, 1), 500, STANDARD), "You no longer work for this seller.");
        message(() -> shipping.sent(DENIZ, NOVA), "You no longer work for this seller.");

        check(orders.order(DENIZ, 7).summary().canBeCancelled(), "an order can be cancelled before the first package");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 0), 500, STANDARD), "Put at least one product into the package.");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 1), 0, STANDARD), "Enter a weight between");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 1), 500, null), "Choose a carrier.");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 3), 500, STANDARD), "already packed a part of this order");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 1, 2, 1), 500, STANDARD), "already packed a part of this order");
        message(() -> shipping.ship(ZEYNEP, KAMPUS, 7, ISTANBUL, Map.of(1, 1), 500, STANDARD), "already packed a part of this order");
        message(() -> shipping.ship(ZEYNEP, NOVA, 6, ISTANBUL, Map.of(1, 1), 500, STANDARD), "This order was cancelled.");
        check(count(db, "fulfillments WHERE order_id IN (6, 7)") == 0, "a rejected package leaves no trace");

        String stock = text(db, "SELECT string_agg(p::text, '|' ORDER BY p) FROM stock_positions p");
        String code = shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 1), 400, STANDARD);
        check(code.equals("ML-00000008"), "the tracking code: " + code);
        check(status(db, 7).equals("placed") && shipping.lines(ZEYNEP, KAMPUS, 7, ANKARA).get(0).quantity() == 1, "half of a line can be shipped first");
        check(!orders.order(DENIZ, 7).summary().canBeCancelled(), "after the first package the order can't be cancelled");
        message(() -> orders.cancel(DENIZ, 7), "already started shipping");
        shipping.ship(ZEYNEP, KAMPUS, 7, ANKARA, Map.of(1, 1), 400, STANDARD);
        check(status(db, 7).equals("placed") && shipping.waiting(ZEYNEP, KAMPUS).isEmpty() && toShip(accounts).equals("2"), "the order waits for the other seller");
        shipping.ship(ZEYNEP, EV, 7, ANKARA, Map.of(2, 1), 300, STANDARD);
        check(status(db, 7).equals("shipped") && count(db, "order_status_events WHERE order_id = 7 AND status = 'shipped'") == 1
                && toShip(accounts).equals("1"), "placed -> shipped after the last package");
        check(text(db, "SELECT string_agg(p::text, '|' ORDER BY p) FROM stock_positions p").equals(stock), "shipping doesn't change the stock a second time");
        check(count(db, "customer_notifications WHERE customer_id = 1 AND message LIKE 'A package of order 7 is on its way.%'") == 3, "the customer is notified");
        check(orders.order(DENIZ, 7).shipments().size() == 3 && orders.order(DENIZ, 7).shipments().get(0).contents().startsWith("1 x "), "the customer sees the packages");
        ShippingService.Sent last = shipping.sent(ZEYNEP, EV).get(0);
        check(last.orderId() == 7 && last.warning().isEmpty() && shipping.tracking(ZEYNEP, EV, last.id()).events().size() == 1, "staff see the package and its tracking");

        change(db, "DELETE FROM courier_zones WHERE courier_id = 8 AND delivery_zone_id = 4");
        check(shipping.sent(ZEYNEP, EV).stream().filter(s -> s.orderId() == 8).findFirst().orElseThrow().warning().equals("No courier in Izmir"),
                "a city without a courier is pointed out");
        change(db, "INSERT INTO courier_zones(courier_id, delivery_zone_id) VALUES (8, 4)");
    }

    private static void couriers(Db db) throws Exception {
        DeliveryService deliveries = new DeliveryService(db);
        OrderService orders = new OrderService(db);
        List<DeliveryService.Delivery> open = deliveries.open(ASLI);
        check(open.stream().map(DeliveryService.Delivery::orderId).sorted().toList().equals(List.of(4, 4, 7, 7, 7)), "a courier sees the packages in the cities of the zones");
        check(deliveries.open(BURAK).size() == 1 && deliveries.open(BURAK).get(0).failedAttempts() == 1, "another courier has other packages");
        List<Integer> seven = open.stream().filter(d -> d.orderId() == 7).map(DeliveryService.Delivery::shipmentId).toList();

        message(() -> deliveries.delivered(BURAK, seven.get(0), "Deniz", ""), "This package isn't in your delivery zones.");
        message(() -> deliveries.delivered(ASLI, seven.get(0), "  ", ""), "Enter who received the package.");
        message(() -> deliveries.delivered(ASLI, seven.get(0), "Deniz", "photo.jpg"), "has to start with https://");
        message(() -> deliveries.failed(ASLI, seven.get(0), " "), "Enter why the package couldn't be delivered.");
        message(() -> deliveries.delivered(ASLI, 999, "Deniz", ""), "This package no longer exists.");

        deliveries.failed(ASLI, seven.get(0), "Nobody at the address");
        check(status(db, 7).equals("shipped") && deliveries.open(ASLI).size() == 5, "a failed delivery stays in the list");
        deliveries.delivered(ASLI, seven.get(0), "Deniz Yılmaz", "https://example.test/photo.jpg");
        deliveries.delivered(ASLI, seven.get(1), "Deniz Yılmaz", "");
        check(status(db, 7).equals("shipped"), "the order isn't delivered before the last package");
        deliveries.delivered(ASLI, seven.get(2), "Komşu", "");
        check(status(db, 7).equals("delivered") && count(db, "order_status_events WHERE order_id = 7 AND status = 'delivered'") == 1, "shipped -> delivered with the last package");
        message(() -> deliveries.delivered(ASLI, seven.get(2), "Deniz", ""), "This package has already been delivered.");
        message(() -> deliveries.failed(ASLI, seven.get(2), "Late"), "This package has already been delivered.");
        check(deliveries.attempts(ASLI).size() == 6 && deliveries.attempts(ASLI).get(0).detail().equals("Received by Komşu"), "the courier's attempts are listed");
        check(orders.order(DENIZ, 7).shipments().get(0).events().size() == 3, "the customer sees the failed delivery and the arrival");
        check(count(db, "customer_notifications WHERE customer_id = 1 AND message LIKE '%order 7%'") == 7, "the customer is told about every attempt");

        deliveries.delivered(BURAK, deliveries.open(BURAK).get(0).shipmentId(), "Can Arslan", "");
        check(status(db, 8).equals("delivered"), "an order can be delivered after a failed attempt");
    }

    private static void pickupPoint(Db db) throws Exception {
        ShippingService shipping = new ShippingService(db);
        DeliveryService deliveries = new DeliveryService(db);
        shipping.ship(ZEYNEP, EV, 5, ANKARA, Map.of(1, 2), 800, new ShippingService.CarrierService(1, "EXP"));
        shipping.ship(ZEYNEP, EV, 5, ISTANBUL, Map.of(2, 1), 800, STANDARD);
        check(status(db, 5).equals("shipped") && deliveries.open(BURAK).isEmpty(), "a package for a pickup point has no courier");
        List<ShippingService.Sent> packages = shipping.sent(ZEYNEP, EV).stream().filter(s -> s.orderId() == 5).toList();
        check(packages.size() == 2 && packages.stream().allMatch(ShippingService.Sent::canBeCollected), "staff can finish it");
        message(() -> deliveries.delivered(BURAK, packages.get(0).id(), "Selin", ""), "isn't in your delivery zones");
        ShippingService.Sent courier = shipping.sent(ZEYNEP, NOVA).stream().filter(s -> s.orderId() == 4).findFirst().orElseThrow();
        check(!courier.canBeCollected(), "a package for an address can't be collected");
        message(() -> shipping.collected(ZEYNEP, NOVA, courier.id()), "Only a package for a pickup point");
        message(() -> shipping.collected(ZEYNEP, NOVA, packages.get(0).id()), "Only a package for a pickup point");
        shipping.collected(ZEYNEP, EV, packages.get(0).id());
        check(status(db, 5).equals("shipped"), "one of two packages was collected");
        shipping.collected(ZEYNEP, EV, packages.get(1).id());
        check(status(db, 5).equals("delivered") && count(db, "delivery_attempts JOIN shipments USING (shipment_id) JOIN packages USING (package_id) JOIN fulfillments USING (fulfillment_id) WHERE order_id = 5") == 0,
                "the order is delivered without a delivery attempt");
        message(() -> shipping.collected(ZEYNEP, EV, packages.get(1).id()), "already been delivered");
    }

    private static void simultaneous(Db db) throws Exception {
        ShippingService shipping = new ShippingService(db);
        DeliveryService deliveries = new DeliveryService(db);
        OrderService orders = new OrderService(db);
        int cancelled = 0;
        for (int round = 0; round < 8; round++) {
            int order = place(db, CAN, 4, 3);
            List<String> answers = together(() -> shipping.ship(ZEYNEP, EV, order, ANKARA, Map.of(1, 1), 500, STANDARD),
                    () -> shipping.ship(ZEYNEP, EV, order, ANKARA, Map.of(1, 1), 500, STANDARD), () -> {
                        orders.cancel(CAN, order);
                        return "";
                    });
            boolean isCancelled = status(db, order).equals("cancelled");
            cancelled += isCancelled ? 1 : 0;
            if (answers.stream().filter("done"::equals).count() != 1 || count(db, "fulfillments WHERE order_id = " + order) != (isCancelled ? 0 : 1)) {
                throw new AssertionError(status(db, order) + " " + answers);
            }
        }
        check(true, "two staff members and a cancelling customer at once: exactly one wins (" + cancelled + " of 8 cancelled)");

        List<Integer> four = deliveries.open(ASLI).stream().filter(d -> d.orderId() == 4).map(DeliveryService.Delivery::shipmentId).toList();
        List<String> answers = together(() -> deliver(deliveries, four.get(0)), () -> deliver(deliveries, four.get(1)), () -> deliver(deliveries, four.get(0)));
        check(answers.stream().filter("done"::equals).count() == 2 && status(db, 4).equals("delivered")
                && count(db, "order_status_events WHERE order_id = 4 AND status = 'delivered'") == 1
                && count(db, "delivery_attempts WHERE shipment_id = " + four.get(0)) == 1, "the last two packages at once: the order is delivered once");
    }

    private static String deliver(DeliveryService deliveries, int shipment) throws SQLException {
        deliveries.delivered(ASLI, shipment, "Deniz", "");
        return "";
    }

    private interface Work {
        String run() throws SQLException;
    }

    /** Starts everything at the same moment and returns "done" or the error message of each. */
    private static List<String> together(Work... works) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(works.length);
        CyclicBarrier start = new CyclicBarrier(works.length);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (Work work : works) {
                results.add(threads.submit(() -> {
                    start.await();
                    try {
                        work.run();
                        return "done";
                    } catch (UserException | SQLException e) {
                        return DbErrors.message(e);
                    }
                }));
            }
            List<String> answers = new ArrayList<>();
            for (Future<String> result : results) {
                answers.add(result.get());
            }
            return answers;
        } finally {
            threads.shutdown();
        }
    }

    /** One desk lamp, which Ev & Yaşam keeps only in Ankara. */
    private static int place(Db db, int customer, int address, int method) throws SQLException {
        new CartService(db).add(customer, 4, 1);
        CheckoutService checkout = new CheckoutService(db);
        return checkout.place(customer, new Checkout.Request(address, address, null, method, checkout.prepare(customer).price())).orderId();
    }

    private static String status(Db db, int order) throws SQLException {
        return text(db, "SELECT status FROM orders WHERE order_id = " + order);
    }

    private static String toShip(AccountService accounts) throws SQLException {
        return accounts.summary(accounts.all().get(ZEYNEP - 1)).get("Orders to ship");
    }
}
