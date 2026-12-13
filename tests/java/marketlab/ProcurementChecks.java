package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;
import static marketlab.OrderChecks.text;

import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.service.ListingService;
import marketlab.service.ProcurementService;
import marketlab.service.PurchaseOrder;
import marketlab.service.PurchaseOrder.Arrival;
import marketlab.service.PurchaseOrder.NewLine;
import marketlab.service.StockService;

/** Purchase orders and deliveries. Starts with fresh sample data. */
final class ProcurementChecks {

    private static final int ECE = 2;
    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int NOVA = 1;
    private static final int EV = 2;
    private static final int KAMPUS = 3;
    private static final int ISTANBUL = 1;
    private static final int ANKARA = 2;
    private static final int ISTANBUL_BIN = 1;
    private static final int ANKARA_BIN = 3;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        receiving(db, ordering(db));
        cancelling(db);
        simultaneous(db);
        OrderChecks.consistent(db);
        check(count(db, """
                (SELECT 1 FROM purchase_order_lines l JOIN goods_receipt_lines g USING (purchase_order_id, line_no)
                 GROUP BY purchase_order_id, line_no, l.quantity HAVING SUM(g.received_qty) > l.quantity) x""") == 0,
                "nothing was received beyond the order");
        check(count(db, """
                (SELECT g.receipt_id FROM goods_receipt_lines g GROUP BY g.receipt_id HAVING SUM(g.received_qty) IS DISTINCT FROM
                 (SELECT SUM(m.quantity_delta) FROM stock_movements m WHERE m.reason = 'receipt ' || g.receipt_id)) x""") == 0,
                "every receipt matches its stock movements");
    }

    /** Returns a new order for 12 mugs and 3 lamps. */
    private static int ordering(Db db) throws Exception {
        ProcurementService service = new ProcurementService(db);
        PurchaseOrder partial = order(service, KAMPUS, 2);
        check(partial.status().equals("partially_received") && partial.ordered() == 20 && partial.received() == 10
                && partial.costCents() == 350000 && partial.canBeReceived() && !partial.canBeCancelled(), "the sample order that is half received");
        message(() -> service.orders(ECE, EV), "You no longer work for this seller.");
        message(() -> service.details(ZEYNEP, EV, 2), "This purchase order isn't from this seller.");

        NewLine mugs = new NewLine(5, "Ceramic Mug (Blue)", 12, 20050);
        NewLine lamps = new NewLine(4, "Desk Lamp (White)", 3, 70000);
        message(() -> service.order(ZEYNEP, EV, null, ANKARA, List.of(mugs)), "Choose a supplier.");
        message(() -> service.order(ZEYNEP, EV, 2, null, List.of(mugs)), "Choose a warehouse.");
        message(() -> service.order(ZEYNEP, EV, 2, ANKARA, List.of()), "Add at least one product to the order.");
        message(() -> service.order(ZEYNEP, EV, 2, ANKARA, List.of(mugs, mugs)), "Ceramic Mug (Blue) is in the order twice.");
        message(() -> service.order(ZEYNEP, EV, 2, ANKARA, List.of(new NewLine(5, "Mug", 0, 100))), "Enter a quantity between 1 and");
        message(() -> service.order(ZEYNEP, EV, 2, ANKARA, List.of(new NewLine(5, "Mug", 1, -1))), "Enter a unit cost between");
        message(() -> service.order(ZEYNEP, EV, 1, ANKARA, List.of(mugs)), "This supplier isn't from this seller.");
        message(() -> service.order(ZEYNEP, EV, 2, ANKARA, List.of(mugs, new NewLine(8, "Keyboard", 1, 100))), "This seller doesn't offer Keyboard.");
        check(count(db, "purchase_orders") == 3, "a rejected order leaves no trace");

        String before = stock(db);
        int id = service.order(ZEYNEP, EV, 2, ANKARA, List.of(mugs, lamps));
        PurchaseOrder placed = order(service, EV, id);
        check(placed.status().equals("ordered") && placed.ordered() == 15 && placed.received() == 0 && placed.costCents() == 12 * 20050 + 3 * 70000,
                "a new order with two products");
        check(stock(db).equals(before), "ordering doesn't change the stock");
        int huge = service.order(ZEYNEP, EV, 2, ANKARA, List.of(new NewLine(5, "Mug", StockService.MAX_UNITS, ListingService.MAX_PRICE_CENTS)));
        check(order(service, EV, huge).costCents() == 10_000_000_000_000L, "a very large cost is added up correctly");
        return id;
    }

    private static void receiving(Db db, int id) throws Exception {
        ProcurementService service = new ProcurementService(db);
        StockService stock = new StockService(db);
        String before = stock(db);
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 0, ANKARA_BIN))), "Enter how many units arrived.");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 13, ANKARA_BIN))), "You can't receive more than what is still missing: 12 x Ceramic Mug (Blue).");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 5, ANKARA_BIN), new Arrival(2, 4, ANKARA_BIN))), "still missing: 3 x Desk Lamp (White).");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 5, ANKARA_BIN), new Arrival(1, 8, ANKARA_BIN))), "already exists");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(3, 1, ANKARA_BIN))), "You can't receive more than what is still missing.");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 5, null))), "Choose a storage bin for Ceramic Mug (Blue).");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 5, ISTANBUL_BIN))), "A linked record");
        message(() -> service.receive(ZEYNEP, KAMPUS, id, List.of(new Arrival(1, 5, ANKARA_BIN))), "This purchase order isn't from this seller.");
        check(stock(db).equals(before) && count(db, "goods_receipts") == 2, "a rejected delivery leaves no trace");

        int mugs = available(stock, EV, 5, ANKARA);
        int lamps = available(stock, EV, 4, ANKARA);
        int receipt = service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 5, ANKARA_BIN), new Arrival(2, 0, null)));
        check(available(stock, EV, 5, ANKARA) == mugs + 5 && available(stock, EV, 4, ANKARA) == lamps && order(service, EV, id).status().equals("partially_received"),
                "a part of the order arrives");
        StockService.Details details = stock.details(ZEYNEP, EV, 5, ANKARA);
        check(details.movements().get(0).reason().equals("receipt " + receipt) && details.movements().get(0).staff().equals("Zeynep Koç")
                && details.batches().stream().anyMatch(b -> b.quantity() == 5 && b.bin().equals("A / A-01")), "the units are a new batch in their bin");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 8, ANKARA_BIN))), "still missing: 7 x");
        service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 7, ANKARA_BIN), new Arrival(2, 3, ANKARA_BIN)));
        check(available(stock, EV, 5, ANKARA) == mugs + 12 && available(stock, EV, 4, ANKARA) == lamps + 3 && order(service, EV, id).status().equals("received"),
                "the order is received with the last unit");
        check(service.details(ZEYNEP, EV, id).receipts().size() == 2
                && service.details(ZEYNEP, EV, id).receipts().get(1).contents().equals("7 x Ceramic Mug (Blue), 3 x Desk Lamp (White)"), "both deliveries are listed");
        message(() -> service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 1, ANKARA_BIN))), "still missing: 0 x");

        int elsewhere = service.order(ZEYNEP, EV, 2, ISTANBUL, List.of(new NewLine(5, "Ceramic Mug (Blue)", 2, 100)));
        service.receive(ZEYNEP, EV, elsewhere, List.of(new Arrival(1, 2, ISTANBUL_BIN)));
        check(available(stock, EV, 5, ISTANBUL) == 2, "a warehouse that didn't keep the product starts to keep it");
    }

    private static void cancelling(Db db) throws Exception {
        ProcurementService service = new ProcurementService(db);
        message(() -> service.cancel(ZEYNEP, KAMPUS, 2), "Goods have already arrived for this purchase order");
        message(() -> service.cancel(ZEYNEP, NOVA, 3), "This purchase order isn't from this seller.");
        service.cancel(ZEYNEP, EV, 3);
        check(order(service, EV, 3).status().equals("cancelled") && !order(service, EV, 3).canBeReceived(), "an order without deliveries can be cancelled");
        message(() -> service.cancel(ZEYNEP, EV, 3), "This purchase order is already cancelled.");
        message(() -> service.receive(ZEYNEP, EV, 3, List.of(new Arrival(1, 1, ANKARA_BIN))), "This purchase order was cancelled.");
    }

    private static void simultaneous(Db db) throws Exception {
        ProcurementService service = new ProcurementService(db);
        StockService stock = new StockService(db);
        int before = available(stock, KAMPUS, 3, ANKARA);
        List<String> answers = ShippingChecks.together(() -> "" + service.receive(ZEYNEP, KAMPUS, 2, List.of(new Arrival(1, 6, ANKARA_BIN))),
                () -> "" + service.receive(ZEYNEP, KAMPUS, 2, List.of(new Arrival(1, 6, ANKARA_BIN))),
                () -> "" + service.receive(ZEYNEP, KAMPUS, 2, List.of(new Arrival(1, 6, ANKARA_BIN))));
        check(answers.stream().filter("done"::equals).count() == 1 && available(stock, KAMPUS, 3, ANKARA) == before + 6,
                "three times 6 of the last 10 units at once: one wins");

        for (int round = 0; round < 5; round++) {
            int id = service.order(ZEYNEP, EV, 2, ANKARA, List.of(new NewLine(5, "Mug", 1, 100), new NewLine(4, "Lamp", 2, 100)));
            answers = ShippingChecks.together(() -> "" + service.receive(ZEYNEP, EV, id, List.of(new Arrival(1, 1, ANKARA_BIN), new Arrival(2, 2, ANKARA_BIN))),
                    () -> "" + ShippingChecks.place(db, CAN, 4, 3), () -> {
                        service.cancel(ZEYNEP, EV, id);
                        return "";
                    });
            String status = order(service, EV, id).status();
            if (!answers.get(1).equals("done") || answers.stream().filter("done"::equals).count() != 2 || !List.of("received", "cancelled").contains(status)) {
                throw new AssertionError(status + " " + answers);
            }
        }
        check(true, "a delivery, its cancellation and a customer's order at once: the customer always succeeds");
    }

    private static PurchaseOrder order(ProcurementService service, int seller, int id) throws SQLException {
        return service.orders(ZEYNEP, seller).stream().filter(o -> o.id() == id).findFirst().orElseThrow();
    }

    private static int available(StockService stock, int seller, int variant, int warehouse) throws SQLException {
        return stock.positions(ZEYNEP, seller).stream().filter(p -> p.variantId() == variant && p.warehouseId() == warehouse)
                .findFirst().orElseThrow().available();
    }

    private static String stock(Db db) throws SQLException {
        return text(db, "SELECT string_agg(x, '|' ORDER BY x) FROM (SELECT p::text AS x FROM stock_positions p UNION ALL SELECT b::text FROM stock_batches b) y");
    }
}
