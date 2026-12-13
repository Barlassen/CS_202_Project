package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;
import static marketlab.OrderChecks.text;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import marketlab.db.Db;
import marketlab.service.AccountService;
import marketlab.service.DeliveryService;
import marketlab.service.GiftCardService;
import marketlab.service.Order;
import marketlab.service.OrderService;
import marketlab.service.Return;
import marketlab.service.ReturnService;
import marketlab.service.ShippingService;

/** Returns, inspections and refunds. Starts with fresh sample data. */
final class ReturnChecks {

    private static final int DENIZ = 1;
    private static final int ECE = 2;
    private static final int ASLI = 4;
    private static final int SELIN = 5;
    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int NOVA = 1;
    private static final int EV = 2;
    private static final int KAMPUS = 3;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        requestsAndDecisions(db);
        giftCard(db);
        roundingAndStock(db);
        severalSellers(db);
        simultaneous(db);
        OrderChecks.consistent(db);
        check(count(db, """
                (SELECT 1 FROM return_lines rl JOIN order_lines ol USING (order_id, line_no) JOIN return_requests r USING (return_id, order_id)
                WHERE r.status <> 'rejected' GROUP BY rl.order_id, rl.line_no, ol.quantity HAVING SUM(rl.quantity) > ol.quantity) x""") == 0,
                "nothing was returned twice");
    }

    private static void requestsAndDecisions(Db db) throws Exception {
        ReturnService returns = new ReturnService(db);
        OrderService orders = new OrderService(db);
        AccountService accounts = new AccountService(db);
        check(numbers(returns, EV).equals(List.of(1)) && numbers(returns, KAMPUS).equals(List.of(2)) && numbers(returns, NOVA).equals(List.of(3)),
                "each seller sees the returns of its products");
        message(() -> returns.ofSeller(ECE, EV), "You no longer work for this seller.");
        Return first = returns.ofSeller(ZEYNEP, EV).get(0);
        check(first.refund().equals(new Return.Refund(123405, 0)) && !first.open() && first.inspected(), "a finished return with its refund");
        check(toDecide(accounts).equals("1"), "the home screen counts the open returns");

        Order two = orders.order(SELIN, 2);
        check(two.canBeReturned() && two.lines().get(0).returnable() == 3 && two.lines().get(1).returnable() == 2 && two.returns().size() == 1,
                "the customer sees what can still be returned");
        check(!orders.order(DENIZ, 4).canBeReturned(), "a shipped order can't be returned yet");
        message(() -> returns.request(DENIZ, 4, Map.of(1, 1), "Late"), "after the whole order has been delivered");
        message(() -> returns.request(DENIZ, 2, Map.of(1, 1), "Not mine"), "This order isn't in your account.");
        message(() -> returns.request(SELIN, 2, Map.of(1, 4), "Too many"), "You can't return more than you received.");
        message(() -> returns.request(SELIN, 2, Map.of(1, 1, 2, 3), "Too many"), "You can't return more than you received.");
        message(() -> returns.request(SELIN, 2, Map.of(9, 1), "No such line"), "You can't return more than you received.");
        message(() -> returns.request(SELIN, 2, Map.of(1, -1, 2, 2), "Negative"), "You can't return more than you received.");
        message(() -> returns.request(SELIN, 2, Map.of(1, 0), "Nothing"), "Choose at least one product to return.");
        message(() -> returns.request(SELIN, 2, Map.of(1, 1), "  "), "Enter why you are returning the products.");
        message(() -> returns.request(SELIN, 2, Map.of(1, 1), "x".repeat(201)), "Use at most 200 characters.");
        check(count(db, "return_requests") == 3, "a rejected request leaves no trace");

        message(() -> returns.refund(ZEYNEP, NOVA, 2), "This return isn't for the products of this seller.");
        message(() -> returns.inspect(ECE, KAMPUS, 2, "Fine"), "You no longer work for this seller.");
        message(() -> returns.inspect(ZEYNEP, KAMPUS, 2, " "), "Describe the condition of the products.");
        message(() -> returns.inspect(ZEYNEP, EV, 1, "Again"), "This return has already been approved.");
        Return.Refund refund = returns.refund(ZEYNEP, KAMPUS, 2);
        check(refund.equals(new Return.Refund(29665, 0)), "349.00 with 15% off is refunded with 296.65");
        message(() -> returns.approve(ZEYNEP, KAMPUS, 2, false, refund), "Inspect the products before you approve the return.");
        returns.inspect(ZEYNEP, KAMPUS, 2, "Unopened");
        message(() -> returns.approve(ZEYNEP, KAMPUS, 2, false, new Return.Refund(34900, 0)), "changed the refund");
        String stock = stock(db);
        returns.approve(ZEYNEP, KAMPUS, 2, false, refund);
        check(stock(db).equals(stock), "without restocking the stock stays the same");
        check(orders.order(SELIN, 2).refundedCents() == 29665 && count(db, "payment_transactions WHERE return_id = 2 AND kind = 'refund' AND amount_cents = 29665") == 1,
                "the customer sees the refund");
        check(count(db, "customer_notifications WHERE customer_id = 5 AND message LIKE 'Your return 2 of order 2 was approved. Refund: 296.65 TRY.'") == 1, "the customer is told");
        message(() -> returns.approve(ZEYNEP, KAMPUS, 2, false, refund), "This return has already been approved.");
        message(() -> returns.reject(ZEYNEP, KAMPUS, 2, "Late"), "This return has already been approved.");
        check(toDecide(accounts).equals("0"), "no open returns are left");

        int again = returns.request(SELIN, 2, Map.of(1, 3), "The rest").get(0);
        check(orders.order(SELIN, 2).lines().get(0).returnable() == 0, "requested products can't be requested again");
        message(() -> returns.reject(ZEYNEP, KAMPUS, again, ""), "Enter why the return is rejected.");
        returns.reject(ZEYNEP, KAMPUS, again, "The products never arrived");
        check(orders.order(SELIN, 2).lines().get(0).returnable() == 3 && orders.order(SELIN, 2).refundedCents() == 29665, "after a rejection they can be requested again");
    }

    private static void giftCard(Db db) throws Exception {
        ReturnService returns = new ReturnService(db);
        OrderService orders = new OrderService(db);
        int id = returns.request(CAN, 3, Map.of(1, 1), "It stopped working").get(0);
        check(new GiftCardService(db).all(CAN).stream().noneMatch(card -> card.code().startsWith("RETURN")), "no gift card before the approval");
        approve(returns, NOVA, id, true);
        Order three = orders.order(CAN, 3);
        check(three.returns().get(0).refund().equals(new Return.Refund(129900, 50000)) && three.refundedCents() == 179900,
                "the payment method and the gift card get their own parts back");
        check(three.giftCardCents() == 50000 && three.discountCents() == 0, "the order still shows how it was paid");
        check(new GiftCardService(db).all(CAN).stream().anyMatch(card -> card.code().startsWith("RETURN" + id + "-") && card.balanceCents() == 50000),
                "the customer gets a new gift card");
        check(!three.canBeReturned(), "nothing is left to return");
    }

    private static void roundingAndStock(Db db) throws Exception {
        ReturnService returns = new ReturnService(db);
        DeliveryService deliveries = new DeliveryService(db);
        for (DeliveryService.Delivery delivery : deliveries.open(ASLI)) {
            deliveries.delivered(ASLI, delivery.shipmentId(), "Deniz", "");
        }
        String before = batches(db);
        long sum = 0;
        for (int i = 1; i <= 5; i++) {
            int id = returns.request(DENIZ, 4, Map.of(1, 1), "One by one").get(0);
            long cents = approve(returns, NOVA, id, true).cardCents();
            check(cents == 384323L * i / 5 - 384323L * (i - 1) / 5, "refund " + i + " of 5: " + cents);
            sum += cents;
        }
        check(sum == 384323, "the refunds of the whole order add up to exactly the payment");
        check(before.equals("3:7 4:6") && batches(db).equals("3:10 4:8"), "the units are back in the batches they came from: " + before + " -> " + batches(db));
        check(count(db, "stock_movements WHERE reason = 'order 4 line 1 returned' AND staff_id = 7") == 5, "the movements name the staff member");
    }

    private static void severalSellers(Db db) throws Exception {
        ReturnService returns = new ReturnService(db);
        ShippingService shipping = new ShippingService(db);
        DeliveryService deliveries = new DeliveryService(db);
        ShippingService.CarrierService standard = new ShippingService.CarrierService(1, "STD");
        shipping.ship(ZEYNEP, KAMPUS, 7, 2, Map.of(1, 2), 500, standard);
        shipping.ship(ZEYNEP, EV, 7, 2, Map.of(2, 1), 500, standard);
        for (DeliveryService.Delivery delivery : deliveries.open(ASLI)) {
            deliveries.delivered(ASLI, delivery.shipmentId(), "Deniz", "");
        }
        List<Integer> ids = returns.request(DENIZ, 7, Map.of(1, 2, 2, 1), "Everything");
        check(ids.size() == 2 && numbers(returns, KAMPUS).get(0).equals(ids.get(0)) && numbers(returns, EV).get(0).equals(ids.get(1)),
                "every seller decides about its own products");
        // 116700 cost 110865. The first return is worth 79800 and the second one 36900.
        check(approve(returns, EV, ids.get(1), false).cardCents() == 35055 && approve(returns, KAMPUS, ids.get(0), false).cardCents() == 75810,
                "each return is refunded with its share");
    }

    private static void simultaneous(Db db) throws Exception {
        ReturnService returns = new ReturnService(db);
        OrderService orders = new OrderService(db);
        List<String> answers = ShippingChecks.together(() -> "" + returns.request(SELIN, 2, Map.of(1, 2), "A"),
                () -> "" + returns.request(SELIN, 2, Map.of(1, 2), "B"), () -> "" + returns.request(SELIN, 2, Map.of(1, 2), "C"));
        check(done(answers) == 1 && orders.order(SELIN, 2).lines().get(0).returnable() == 1, "three requests for the last three units, two each: one wins");

        int id = orders.order(SELIN, 2).returns().get(0).id();
        returns.inspect(ZEYNEP, KAMPUS, id, "Fine");
        Return.Refund refund = returns.refund(ZEYNEP, KAMPUS, id);
        answers = ShippingChecks.together(() -> approve(returns, id, refund), () -> approve(returns, id, refund), () -> {
            returns.reject(ZEYNEP, KAMPUS, id, "No");
            return "";
        });
        String status = text(db, "SELECT status FROM return_requests WHERE return_id = " + id);
        check(done(answers) == 1 && count(db, "payment_transactions WHERE return_id = " + id) == (status.equals("approved") ? 1 : 0),
                "two approvals and a rejection at once: one wins (" + status + ")");
    }

    private static String approve(ReturnService returns, int id, Return.Refund refund) throws SQLException {
        returns.approve(ZEYNEP, KAMPUS, id, true, refund);
        return "";
    }

    private static Return.Refund approve(ReturnService returns, int seller, int id, boolean restock) throws SQLException {
        returns.inspect(ZEYNEP, seller, id, "Like new");
        Return.Refund refund = returns.refund(ZEYNEP, seller, id);
        returns.approve(ZEYNEP, seller, id, restock, refund);
        return refund;
    }

    private static long done(List<String> answers) {
        return answers.stream().filter("done"::equals).count();
    }

    private static List<Integer> numbers(ReturnService returns, int seller) throws SQLException {
        return returns.ofSeller(ZEYNEP, seller).stream().map(Return::id).toList();
    }

    private static String batches(Db db) throws SQLException {
        return text(db, "SELECT string_agg(batch_id || ':' || quantity, ' ' ORDER BY batch_id) FROM stock_batches WHERE batch_id IN (3, 4)");
    }

    private static String stock(Db db) throws SQLException {
        return text(db, "SELECT string_agg(x, '|' ORDER BY x) FROM (SELECT p::text AS x FROM stock_positions p UNION ALL SELECT b::text FROM stock_batches b) y");
    }

    private static String toDecide(AccountService accounts) throws SQLException {
        return accounts.summary(accounts.all().get(ZEYNEP - 1)).get("Returns to decide");
    }
}
