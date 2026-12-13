package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.execute;
import static marketlab.Checks.message;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import marketlab.db.Db;
import marketlab.service.CartLine;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.Money;
import marketlab.service.Option;
import marketlab.service.Product;

/** Catalog and cart. They expect the sample data. */
final class ShoppingChecks {

    private static final int DENIZ = 1;
    private static final int CAN = 6;

    static void run(Db db) throws Exception {
        catalog(db);
        cart(db);
    }

    private static void catalog(Db db) throws Exception {
        CatalogService catalog = new CatalogService(db);
        check(Money.format(129990).equals("1,299.90 TRY") && Money.format(5).equals("0.05 TRY"), "money format");

        List<String> labels = catalog.categories().stream().map(Option::label).toList();
        check(labels.equals(List.of("Electronics", "    Audio", "    Computer Accessories", "Home", "Stationery")),
                "subcategories are listed below their parent");
        check(catalog.search("", null).size() == count(db, "products"), "an empty search shows every product");
        check(names(catalog, "", 1).equals(List.of("Mechanical Keyboard", "USB-C Hub", "Wireless Headphones")),
                "a category includes its subcategories");
        check(names(catalog, "HEADPHONES", null).equals(List.of("Wireless Headphones")), "search ignores case");
        check(names(catalog, "turkish q", null).equals(List.of("Mechanical Keyboard")), "search includes variants");
        check(names(catalog, " kampus kirtasiye ", null).equals(List.of("Notebook Set", "Pen Set")), "search includes sellers and ignores accents");
        check(names(catalog, "%", null).isEmpty() && names(catalog, "_", null).isEmpty() && names(catalog, "'", null).isEmpty(),
                "special characters are ordinary text");
        check(names(catalog, "lamp", 1).isEmpty(), "text and category are combined");

        for (Product.Summary s : catalog.search("", null)) {
            Product p = catalog.product(s.id());
            check(s.stock() == p.offers().stream().mapToInt(Product.Offer::stock).sum()
                            && s.lowestPriceCents() == p.offers().stream().mapToInt(Product.Offer::priceCents).min().orElseThrow()
                            && s.sellers() == p.offers().stream().map(Product.Offer::seller).distinct().count(),
                    s.name() + ": the list and the product page agree on stock, price and sellers");
        }
        Product headphones = catalog.product(1);
        check(headphones.images().size() == 2 && headphones.documents().size() == 1 && headphones.reviews().get(0).pictures().size() == 1
                && headphones.rating().intValue() == 5, "pictures, documents and reviews");
        check(headphones.offers().stream().anyMatch(o -> o.attributes().equals("Color: Black")), "attributes of a variant");
        check(catalog.product(2).questions().get(0).answers().equals(List.of("Ece Demir: Yes, up to 85 W through the USB-C port.")),
                "answers belong to their question");
        check(catalog.product(8).offers().stream().noneMatch(o -> o.listingId() == 12), "an inactive listing isn't offered");
        message(() -> catalog.product(999), "This product no longer exists.");
    }

    private static List<String> names(CatalogService catalog, String text, Integer category) throws SQLException {
        return catalog.search(text, category).stream().map(Product.Summary::name).toList();
    }

    private static void cart(Db db) throws Exception {
        CartService cart = new CartService(db);
        int deniz = cart.lines(DENIZ).size();
        check(cart.add(CAN, 10, 1) == 1, "the first item goes into the cart");
        message(() -> cart.add(CAN, 10, 1), "Only 1 left in stock. Your cart already has 1.");
        check(cart.add(CAN, 2, 4) == 4 && cart.add(CAN, 2, 3) == 7, "adding the same listing raises its quantity");
        List<CartLine> lines = new CartService(db).lines(CAN);
        check(lines.size() == 2 && lines.stream().mapToLong(CartLine::totalCents).sum() == 39900 + 7L * 89900,
                "the cart is saved in the database");
        check(cart.lines(DENIZ).size() == deniz, "customers have separate carts");

        message(() -> cart.add(CAN, 2, 0), "Enter a quantity of 1 or more.");
        message(() -> cart.add(CAN, 2, Integer.MAX_VALUE), "left in stock");
        message(() -> cart.add(CAN, 12, 1), "no longer offers");
        message(() -> cart.add(CAN, 999, 1), "no longer offers");
        message(() -> cart.changeQuantity(CAN, 2, 100), "Only 13 left in stock.");
        message(() -> cart.changeQuantity(CAN, 1, 1), "no longer in your cart");
        cart.changeQuantity(CAN, 2, 13);
        check(line(cart, 2).problem().isEmpty(), "the whole stock of both warehouses can be in the cart");
        int stock = count(db, "stock_positions WHERE seller_id = 1 AND variant_id = 2 AND available_qty > 0");
        check(stock == 2, "a cart doesn't hold stock");

        // Things that change after a product was put into the cart.
        db.transaction(c -> execute(c, "UPDATE stock_positions SET available_qty = 2 WHERE seller_id = 1 AND variant_id = 2"));
        check(line(cart, 2).problem().equals("Only 4 left"), "less stock is shown in the cart");
        db.transaction(c -> execute(c, "UPDATE stock_positions SET available_qty = 0 WHERE seller_id = 1 AND variant_id = 2"));
        check(line(cart, 2).problem().equals("Out of stock"), "no stock is shown in the cart");
        message(() -> cart.add(CAN, 2, 1), "out of stock");
        db.transaction(c -> execute(c, "UPDATE listings SET active = FALSE WHERE listing_id = 2"));
        check(line(cart, 2).problem().equals("No longer sold"), "a withdrawn listing is shown in the cart");
        cart.remove(CAN, 2);
        cart.remove(CAN, 2);
        check(cart.lines(CAN).size() == 1, "a line can be removed");
        cart.remove(CAN, 10);

        // Two windows of one customer add at the same moment.
        ExecutorService threads = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                results.add(threads.submit(() -> {
                    try {
                        cart.add(CAN, 6, 1);
                        return true;
                    } catch (marketlab.db.UserException e) {
                        return false;
                    }
                }));
            }
            int added = 0;
            for (Future<Boolean> result : results) {
                added += result.get() ? 1 : 0;
            }
            int available = catalogStock(db);
            check(added == available && line(cart, 6).quantity() == available, "simultaneous additions stay within stock: " + added);
        } finally {
            threads.shutdown();
        }
    }

    private static int catalogStock(Db db) throws SQLException {
        return new CatalogService(db).product(6).offers().get(0).stock();
    }

    private static CartLine line(CartService cart, int listingId) throws SQLException {
        return cart.lines(CAN).stream().filter(l -> l.listingId() == listingId).findFirst().orElseThrow();
    }
}
