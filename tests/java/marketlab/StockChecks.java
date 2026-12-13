package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;
import static marketlab.OrderChecks.text;

import java.sql.SQLException;
import java.util.List;
import marketlab.db.Db;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.ListingService;
import marketlab.service.OrderService;
import marketlab.service.StockService;

/** Listings, prices and stock corrections. Starts with fresh sample data. */
final class StockChecks {

    private static final int DENIZ = 1;
    private static final int ECE = 2;
    private static final int SELIN = 5;
    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int NOVA = 1;
    private static final int EV = 2;
    private static final int KAMPUS = 3;
    private static final int ISTANBUL = 1;
    private static final int ANKARA = 2;
    private static final int LAMP = 4;
    private static final int LAMP_BATCH = 8;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        prices(db);
        onAndOffSale(db);
        stock(db);
        corrections(db);
        simultaneous(db);
        OrderChecks.consistent(db);
    }

    private static void prices(Db db) throws Exception {
        ListingService listings = new ListingService(db);
        check(listings.ofSeller(ECE, NOVA).stream().map(ListingService.Listing::id).sorted().toList().equals(List.of(1, 2, 7, 8, 12)),
                "a seller sees its own listings, also those not on sale");
        message(() -> listings.ofSeller(ECE, EV), "You no longer work for this seller.");
        message(() -> listings.changePrice(ECE, NOVA, 4, 100), "This seller doesn't have this listing.");
        message(() -> listings.changePrice(ECE, EV, 4, 100), "You no longer work for this seller.");
        message(() -> listings.changePrice(ZEYNEP, EV, LAMP, 129900), "The price is already 1,299.00 TRY.");
        message(() -> listings.changePrice(ZEYNEP, EV, LAMP, 0), "Enter a price between 0.01 TRY and 1,000,000.00 TRY.");
        message(() -> listings.changePrice(ZEYNEP, EV, LAMP, ListingService.MAX_PRICE_CENTS + 1), "Enter a price between");
        check(count(db, "price_history") == 2, "a rejected price leaves no trace");

        new CartService(db).add(DENIZ, LAMP, 1);
        Checkout.Price old = new CheckoutService(db).prepare(DENIZ).price();
        listings.changePrice(ZEYNEP, EV, LAMP, 139950);
        List<ListingService.PriceChange> changes = listings.priceChanges(ZEYNEP, EV, LAMP);
        check(changes.size() == 2 && changes.get(0).oldCents() == 129900 && changes.get(0).newCents() == 139950, "a new price is added to the history");
        check(count(db, "order_lines WHERE listing_id = 4 AND unit_price_cents <> 129900") == 0, "old orders keep their price");
        message(() -> new CheckoutService(db).place(DENIZ, new Checkout.Request(1, 1, null, 1, old)), "The price has changed.");
    }

    private static void onAndOffSale(Db db) throws Exception {
        ListingService listings = new ListingService(db);
        CatalogService catalog = new CatalogService(db);
        listings.setActive(ZEYNEP, EV, LAMP, false);
        check(catalog.search("Desk Lamp", null).isEmpty(), "customers can't find a product that isn't on sale");
        message(() -> new CartService(db).add(CAN, LAMP, 1), "This seller no longer offers the product.");
        message(() -> new CheckoutService(db).place(DENIZ, new Checkout.Request(1, 1, null, 1, new CheckoutService(db).prepare(DENIZ).price())), "is no longer sold");
        listings.setActive(ZEYNEP, EV, LAMP, true);
        check(catalog.search("Desk Lamp", null).size() == 1, "it can be put on sale again");

        check(listings.unlisted(ZEYNEP, EV).stream().map(o -> o.id()).sorted().toList().equals(List.of(1, 2, 6, 7, 8, 10)), "products without a listing can be added");
        message(() -> listings.add(ZEYNEP, EV, null, 100), "Choose a product.");
        message(() -> listings.add(ZEYNEP, EV, 4, 100), "This seller already offers this product.");
        int id = listings.add(ZEYNEP, EV, 6, 31900);
        check(listings.ofSeller(ZEYNEP, EV).stream().anyMatch(l -> l.id() == id && l.active() && l.stock() == 0), "a new listing is on sale without stock");
        check(catalog.product(6).offers().size() == 2, "customers see the new offer");
        message(() -> new CartService(db).add(CAN, id, 1), "This product is out of stock.");
    }

    private static void stock(Db db) throws Exception {
        StockService stock = new StockService(db);
        StockService.Position notebooks = position(stock, KAMPUS, 10, ANKARA);
        check(notebooks.available() == 1 && notebooks.reserved() == 2 && notebooks.low(), "available and reserved units, and a warning");
        check(position(stock, NOVA, 2, ISTANBUL).reserved() == 0 && !position(stock, NOVA, 2, ISTANBUL).low(), "shipped units aren't reserved any more");
        StockService.Details details = stock.details(ZEYNEP, KAMPUS, 10, ANKARA);
        check(details.batches().size() == 1 && details.reservations().get(0).orderId() == 7 && details.reservations().get(0).toShip() == 2
                && details.movements().size() == 2, "batches, reservations and movements of one product in one warehouse");
        message(() -> stock.positions(ECE, EV), "You no longer work for this seller.");
        message(() -> stock.details(ECE, EV, 4, ANKARA), "You no longer work for this seller.");

        check(stock.products(ZEYNEP, EV).stream().anyMatch(o -> o.id() == 6), "a listed product can be added to a warehouse");
        message(() -> stock.addPosition(ZEYNEP, EV, 4, ANKARA, 0), "This seller already keeps this product in this warehouse.");
        message(() -> stock.addPosition(ZEYNEP, EV, 6, null, 0), "Choose a warehouse.");
        message(() -> stock.addPosition(ZEYNEP, EV, 6, ANKARA, -1), "Enter a reorder point between");
        message(() -> stock.addBatch(ZEYNEP, EV, 6, ANKARA, 3, 5, "Found"), "This seller doesn't keep this product in this warehouse.");
        stock.addPosition(ZEYNEP, EV, 6, ANKARA, 2);
        check(position(stock, EV, 6, ANKARA).available() == 0 && position(stock, EV, 6, ANKARA).low(), "it starts without stock");
        int bin = stock.bins(ANKARA).get(0).id();
        message(() -> stock.addBatch(ZEYNEP, EV, 6, ANKARA, null, 5, "Found"), "Choose a storage bin.");
        message(() -> stock.addBatch(ZEYNEP, EV, 6, ANKARA, bin, 0, "Found"), "Enter a quantity between 1 and");
        message(() -> stock.addBatch(ZEYNEP, EV, 6, ANKARA, bin, 5, ""), "Enter where the units come from.");
        message(() -> stock.addBatch(ZEYNEP, EV, 6, ANKARA, stock.bins(ISTANBUL).get(0).id(), 5, "Found"), "A linked record");
        stock.addBatch(ZEYNEP, EV, 6, ANKARA, bin, 5, "Found during the inspection");
        check(position(stock, EV, 6, ANKARA).available() == 5 && !position(stock, EV, 6, ANKARA).low(), "added units can be sold");
        stock.changeReorderPoint(ZEYNEP, EV, 6, ANKARA, 5);
        check(position(stock, EV, 6, ANKARA).low(), "the reorder point includes its own number");
    }

    private static void corrections(Db db) throws Exception {
        StockService stock = new StockService(db);
        OrderService orders = new OrderService(db);
        int before = position(stock, EV, 4, ANKARA).available();
        int units = Integer.parseInt(text(db, "SELECT quantity FROM stock_batches WHERE batch_id = 8"));
        check(before == units, "one batch holds all lamps");
        message(() -> stock.correct(ZEYNEP, EV, LAMP_BATCH, units, units, "Nothing"), "The batch already has " + units + " units.");
        message(() -> stock.correct(ZEYNEP, EV, LAMP_BATCH, units, -1, "Less"), "Enter a quantity between 0 and");
        message(() -> stock.correct(ZEYNEP, EV, LAMP_BATCH, units, 1, " "), "Enter why the quantity is different.");
        message(() -> stock.correct(ZEYNEP, NOVA, LAMP_BATCH, units, 1, "Wrong seller"), "This batch isn't from this seller.");
        message(() -> stock.correct(ZEYNEP, EV, LAMP_BATCH, units + 1, 1, "Old screen"), "The batch now has " + units + " units");
        stock.correct(ZEYNEP, EV, LAMP_BATCH, units, units - 2, "Broken");
        StockService.Movement last = stock.details(ZEYNEP, EV, 4, ANKARA).movements().get(0);
        check(position(stock, EV, 4, ANKARA).available() == before - 2 && last.change() == -2 && last.reason().equals("correction: Broken")
                && last.staff().equals("Zeynep Koç"), "a correction changes the batch, the stock and the movements");

        // A reason that looks like an order line must not confuse the cancellation of that order.
        int mugs = Integer.parseInt(text(db, "SELECT quantity FROM stock_batches WHERE batch_id = 9"));
        stock.correct(ZEYNEP, EV, 9, mugs, mugs - 1, "order 5 line 1");
        orders.cancel(SELIN, 5);
        check(position(stock, EV, 5, ANKARA).available() == mugs - 1 + 2, "a correction isn't mistaken for an order");
        stock.correct(ZEYNEP, EV, LAMP_BATCH, units - 2, 0, "All broken");
        message(() -> new CartService(db).add(CAN, LAMP, 1), "This product is out of stock.");
        stock.correct(ZEYNEP, EV, LAMP_BATCH, 0, 40, "Found again");
    }

    private static void simultaneous(Db db) throws Exception {
        StockService stock = new StockService(db);
        ListingService listings = new ListingService(db);
        for (int round = 0; round < 8; round++) {
            int units = Integer.parseInt(text(db, "SELECT quantity FROM stock_batches WHERE batch_id = 8"));
            int orders = count(db, "orders WHERE customer_id = 6");
            List<String> answers = ShippingChecks.together(() -> "" + ShippingChecks.place(db, CAN, 4, 3), () -> {
                stock.correct(ZEYNEP, EV, LAMP_BATCH, units, units - 1, "Count A");
                return "";
            }, () -> {
                stock.correct(ZEYNEP, EV, LAMP_BATCH, units, units - 2, "Count B");
                return "";
            });
            long counts = answers.subList(1, 3).stream().filter("done"::equals).count();
            if (!answers.get(0).equals("done") || counts > 1 || count(db, "orders WHERE customer_id = 6") != orders + 1) {
                throw new AssertionError(answers);
            }
        }
        check(true, "two counts and an order at once: at most one count is saved and the order never fails");

        List<String> answers = ShippingChecks.together(() -> price(listings, 150000), () -> price(listings, 160000), () -> price(listings, 170000));
        check(answers.stream().allMatch("done"::equals) && count(db, """
                (SELECT old_price_cents, LAG(new_price_cents) OVER (ORDER BY price_history_id) AS before FROM price_history
                 WHERE listing_id = 4) x WHERE before IS NOT NULL AND before <> old_price_cents""") == 0
                && text(db, "SELECT new_price_cents FROM price_history WHERE listing_id = 4 ORDER BY price_history_id DESC LIMIT 1")
                        .equals(text(db, "SELECT price_cents FROM listings WHERE listing_id = 4")), "three price changes at once leave an unbroken history");
    }

    private static String price(ListingService listings, int cents) throws SQLException {
        listings.changePrice(ZEYNEP, EV, LAMP, cents);
        return "";
    }

    private static StockService.Position position(StockService stock, int seller, int variant, int warehouse) throws SQLException {
        return stock.positions(ZEYNEP, seller).stream().filter(p -> p.variantId() == variant && p.warehouseId() == warehouse)
                .findFirst().orElseThrow();
    }
}
