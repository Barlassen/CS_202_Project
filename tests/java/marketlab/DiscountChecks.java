package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;
import static marketlab.OrderChecks.change;
import static marketlab.OrderChecks.snapshot;
import static marketlab.OrderChecks.text;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.crud.Row;
import marketlab.crud.TableDef;
import marketlab.db.Db;
import marketlab.db.DbErrors;
import marketlab.db.UserException;
import marketlab.service.AccountService;
import marketlab.service.CartService;
import marketlab.service.Checkout;
import marketlab.service.CheckoutService;
import marketlab.service.GiftCard;
import marketlab.service.GiftCardService;
import marketlab.service.NewAccount;
import marketlab.service.Order;
import marketlab.service.OrderService;
import marketlab.service.Role;
import marketlab.service.SellerService;

/** Promotions, coupons and gift cards. Starts with fresh sample data. */
final class DiscountChecks {

    private static final int DENIZ = 1;
    private static final int SELIN = 5;
    private static final int CAN = 6;
    private static final int NOVA = 1;
    private static final int EV = 2;

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        promotions(db);
        giftCards(db);
        prices(db);
        orders(db);
        simultaneous(db);
        OrderChecks.consistent(db);
    }

    private static void promotions(Db db) throws Exception {
        SellerService sellers = new SellerService(db);
        check(sellers.ofStaff(2).size() == 1 && sellers.ofStaff(7).size() == 3 && sellers.ofStaff(DENIZ).isEmpty(), "staff see only their own sellers");

        CrudService records = new CrudService(db);
        TableDef promotions = Definitions.promotions(NOVA);
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> key = records.insert(promotions, Map.of("name", "Flash", "discount_percent", 33,
                "starts_at", now.minusDays(1), "ends_at", now.plusDays(1)));
        Row flash = find(records, promotions, key);
        check(flash.values().get("state").equals("Active"), "a running promotion is active");
        records.update(promotions, flash, Map.of("starts_at", now.plusHours(1)));
        check(find(records, promotions, key).values().get("state").equals("Planned"), "a later promotion is planned");
        message(() -> records.update(promotions, flash, Map.of("ends_at", now.minusDays(2))), "The end has to be after the start.");
        message(() -> records.update(Definitions.promotions(EV), flash, Map.of("name", "Mine")), "no longer exists");
        records.update(promotions, find(records, promotions, key), Map.of("starts_at", now.minusDays(1)));

        TableDef coupons = Definitions.coupons((Integer) key.get("promotion_id"));
        check(coupons.fields.get(0).parse("flash33").equals("FLASH33"), "coupon codes are saved in capitals");
        message(() -> coupons.fields.get(0).parse("ÇOK İYİ"), "Code: Enter 3 to 20 letters");
        records.insert(coupons, Map.of("code", "FLASH33", "max_uses", 5));
        message(() -> records.insert(coupons, Map.of("code", "NOVA10", "max_uses", 5)), "This coupon code is already in use.");
        message(() -> records.delete(promotions, flash), "can't be deleted because it's used in \"coupons\"");
        Row last = records.list(Definitions.coupons(1)).get(0);
        check(last.values().get("code").equals("LASTONE") && last.values().get("used").equals(1), "the number of uses is shown");
        message(() -> records.delete(Definitions.coupons(1), last), "used in \"coupon redemptions\"");
    }

    private static void giftCards(Db db) throws Exception {
        GiftCardService cards = new GiftCardService(db);
        message(() -> cards.buy(CAN, 999), "Choose an amount between 10.00 TRY and 10,000.00 TRY.");
        message(() -> cards.buy(CAN, 1_000_001), "Choose an amount between");
        GiftCard first = cards.buy(CAN, 10_000);
        GiftCard second = cards.buy(CAN, 10_000);
        check(first.code().matches("GIFT(-[2-9A-HJ-NP-Z]{4}){3}") && !first.code().equals(second.code()), "new gift card codes are random");
        check(cards.all(CAN).size() == 2 && cards.all(CAN).get(0).equals(second), "customers see the cards they bought, newest first");
        check(cards.all(DENIZ).get(0).usedCents() == 50_000, "the used amount is shown");
    }

    /** Expected amounts are calculated by hand. */
    private static void prices(Db db) throws Exception {
        CartService cart = new CartService(db);
        CheckoutService checkout = new CheckoutService(db);
        // Deniz (Silver, 5%): a mug of 449.00 from Ev & Yaşam and a headphone of 2,499.00 from Nova Teknoloji.
        cart.add(DENIZ, 1, 1);
        Checkout.Price plain = checkout.prepare(DENIZ).price();
        check(plain.totalCents() == 294_800 && plain.loyaltyCents() == 14_740 && plain.payCents() == 280_060, "loyalty discount: 2948.00 - 147.40 = 2800.60");

        Checkout.Price coupon = checkout.addCoupon(DENIZ, plain, " nova10 ").price();
        // 249900 - 5% = 237405, of which 10% = 23740.5.
        check(coupon.coupons().get(0).cents() == 23_740 && coupon.payCents() == 256_320, "a coupon lowers only its seller's products, after loyalty");
        Checkout.Price card = checkout.addGiftCard(DENIZ, coupon, "gift-1002").price();
        check(card.giftCardCents() == 25_000 && card.payCents() == 231_320 && card.totalCents() == 294_800, "a gift card lowers the payment by its balance");
        Checkout.Price both = checkout.addGiftCard(DENIZ, card, "GIFT-1001").price();
        check(both.giftCardCents() == 75_000 && both.payCents() == 181_320, "several gift cards can be used");
        Checkout.Price less = checkout.remove(DENIZ, both, "NOVA10").price();
        check(less.coupons().isEmpty() && less.giftCards().size() == 2 && less.payCents() == 205_060, "a code can be removed");

        message(() -> checkout.addCoupon(DENIZ, plain, " "), "Enter a code first.");
        message(() -> checkout.addCoupon(DENIZ, plain, "NOPE"), "There's no coupon with the code NOPE.");
        message(() -> checkout.addCoupon(DENIZ, plain, "LASTONE"), "Coupon LASTONE has been used up.");
        message(() -> checkout.addCoupon(DENIZ, plain, "AUTUMN20"), "Coupon AUTUMN20 ended on ");
        message(() -> checkout.addCoupon(DENIZ, plain, "CAMPUS15"), "is for products of Kampüs Kırtasiye. There are none in your cart.");
        message(() -> checkout.addCoupon(DENIZ, coupon, "FLASH33"), "You can use one coupon per seller. NOVA10 is already used for Nova Teknoloji.");
        message(() -> checkout.addCoupon(DENIZ, coupon, "NOVA10"), "You can use one coupon per seller.");
        message(() -> checkout.addGiftCard(DENIZ, card, "GIFT-1002"), "Gift card GIFT-1002 is already added.");
        message(() -> checkout.addGiftCard(DENIZ, plain, "NOPE"), "There's no gift card with the code NOPE.");
        change(db, "INSERT INTO gift_cards(buyer_customer_id, code, initial_cents, balance_cents) VALUES (1, 'EMPTY', 100, 0), (1, 'BIG', 10000000, 10000000)");
        message(() -> checkout.addGiftCard(DENIZ, plain, "EMPTY"), "Gift card EMPTY has no balance left.");
        Checkout.Price free = checkout.addGiftCard(DENIZ, plain, "BIG").price();
        check(free.payCents() == 0 && free.giftCardCents() == 280_060, "a gift card is never used for more than the price");
        message(() -> checkout.addGiftCard(DENIZ, free, "GIFT-1002"), "isn't needed. There's nothing left to pay.");

        // 100% coupons of both sellers: the rounding must not make the price negative.
        change(db, "INSERT INTO promotions(promotion_id, seller_id, name, starts_at, ends_at, discount_percent) VALUES "
                + "(90, 1, 'All', LOCALTIMESTAMP - INTERVAL '1 day', LOCALTIMESTAMP + INTERVAL '1 day', 100),"
                + "(91, 2, 'All', LOCALTIMESTAMP - INTERVAL '1 day', LOCALTIMESTAMP + INTERVAL '1 day', 100),"
                + "(92, 2, 'Later', LOCALTIMESTAMP + INTERVAL '1 day', LOCALTIMESTAMP + INTERVAL '2 days', 10)");
        change(db, "INSERT INTO coupons(promotion_id, code, max_uses) VALUES (90, 'FREE1', 9), (91, 'FREE2', 9), (92, 'LATER', 9)");
        message(() -> checkout.addCoupon(DENIZ, plain, "LATER"), "Coupon LATER can be used from ");
        change(db, "UPDATE listings SET price_cents = price_cents + 10 WHERE listing_id IN (1, 5)");
        Checkout.Price rounded = checkout.addCoupon(DENIZ, checkout.addCoupon(DENIZ, plain, "FREE1").price(), "FREE2").price();
        check(rounded.totalCents() == 294_820 && rounded.payCents() == 0, "two 100% coupons bring the price to exactly zero");
        change(db, "UPDATE listings SET price_cents = price_cents - 10 WHERE listing_id IN (1, 5)");
    }

    private static void orders(Db db) throws Exception {
        CheckoutService checkout = new CheckoutService(db);
        OrderService orders = new OrderService(db);
        Checkout.Price price = checkout.prepare(DENIZ).price();
        price = checkout.addCoupon(DENIZ, price, "NOVA10").price();
        price = checkout.addGiftCard(DENIZ, price, "GIFT-1002").price();
        Checkout.Request request = new Checkout.Request(1, 1, null, 1, price);

        // What was agreed changes before the button is pressed: nothing is saved and the rest is kept.
        String before = snapshot(db);
        change(db, "UPDATE promotions SET discount_percent = 11 WHERE promotion_id = 1");
        message(() -> checkout.place(DENIZ, request), "The price has changed. The new amount is 2,289.46 TRY.");
        change(db, "UPDATE promotions SET discount_percent = 10, ends_at = LOCALTIMESTAMP - INTERVAL '1 minute' WHERE promotion_id = 1");
        message(() -> checkout.place(DENIZ, request), "Coupon NOVA10 ended on ");
        Checkout.Price left = checkout.reload(DENIZ, price).price();
        check(left.coupons().isEmpty() && left.giftCards().size() == 1, "the form keeps the codes that still work");
        change(db, "UPDATE promotions SET ends_at = LOCALTIMESTAMP + INTERVAL '60 days' WHERE promotion_id = 1");
        change(db, "UPDATE gift_cards SET balance_cents = 24999 WHERE code = 'GIFT-1002'");
        message(() -> checkout.place(DENIZ, request), "The price has changed.");
        change(db, "UPDATE gift_cards SET balance_cents = 25000 WHERE code = 'GIFT-1002'");
        check(snapshot(db).equals(before), "a rejected code leaves no trace");

        Checkout.Placed placed = checkout.place(DENIZ, request);
        check(placed.paidCents() == 231_320 && placed.giftCardCents() == 25_000, "an order with a coupon and a gift card");
        check(text(db, "SELECT o.total_cents || ' ' || p.amount_cents || ' ' || t.amount_cents FROM orders o JOIN payments p USING (order_id) JOIN payment_transactions t USING (payment_id) WHERE o.order_id = "
                + placed.orderId()).equals("294800 231320 231320"), "the order total stays the sum of its lines");
        check(text(db, "SELECT balance_cents FROM gift_cards WHERE code = 'GIFT-1002'").equals("0"), "the gift card is empty");
        Order order = orders.order(DENIZ, placed.orderId());
        check(order.coupons().equals("NOVA10") && order.giftCardCents() == 25_000 && order.discountCents() == 14_740 + 23_740, "the order shows its discounts");
        orders.cancel(DENIZ, placed.orderId());
        check(text(db, "SELECT balance_cents FROM gift_cards WHERE code = 'GIFT-1002'").equals("25000")
                && count(db, "coupon_redemptions WHERE coupon_id = 1") == 0, "cancelling gives both back");

        new CartService(db).add(DENIZ, 5, 1);
        Checkout.Price free = checkout.addGiftCard(DENIZ, checkout.prepare(DENIZ).price(), "BIG").price();
        Checkout.Placed paidByCard = checkout.place(DENIZ, new Checkout.Request(1, 1, null, 1, free));
        check(paidByCard.paidCents() == 0 && orders.order(DENIZ, paidByCard.orderId()).giftCardCents() == free.giftCardCents(), "a gift card can pay for the whole order");
        orders.cancel(DENIZ, paidByCard.orderId());
    }

    /** Twelve customers want the last two uses of a coupon and the same two gift cards. */
    private static void simultaneous(Db db) throws Exception {
        change(db, "INSERT INTO coupons(promotion_id, code, max_uses) VALUES (1, 'RACE', 2)");
        change(db, "INSERT INTO gift_cards(buyer_customer_id, code, initial_cents, balance_cents) VALUES (1, 'RACE-A', 30000, 30000), (1, 'RACE-B', 30000, 30000)");
        CartService cart = new CartService(db);
        CheckoutService checkout = new CheckoutService(db);
        AccountService accounts = new AccountService(db);
        change(db, "UPDATE stock_positions SET available_qty = available_qty + 20 WHERE (seller_id, variant_id, warehouse_id) = (1, 1, 1)");
        change(db, "WITH b AS (UPDATE stock_batches SET quantity = quantity + 20 WHERE batch_id = (SELECT MIN(batch_id) FROM stock_batches "
                + "WHERE (seller_id, variant_id, warehouse_id) = (1, 1, 1)) RETURNING batch_id) INSERT INTO stock_movements(batch_id, quantity_delta, reason) SELECT batch_id, 20, 'test' FROM b");
        List<Integer> ids = new ArrayList<>();
        List<Checkout.Request> requests = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            int id = accounts.register(new NewAccount(Role.CUSTOMER, "Race " + i, "race" + i + "@example.test", "", null, "", null)).id();
            change(db, "INSERT INTO addresses(account_id, city_id, label, street, postal_code) VALUES (" + id + ", 1, 'Home', 'Street', '1')");
            change(db, "INSERT INTO payment_methods(customer_id, method_type, masked_number) VALUES (" + id + ", 'wallet', '**** 0000')");
            cart.add(id, 1, 1);
            Checkout form = checkout.prepare(id);
            Checkout.Price price = form.price();
            if (i < 6) {
                price = checkout.addCoupon(id, price, "RACE").price();
            } else {
                // The two cards in opposite order.
                price = checkout.addGiftCard(id, price, i % 2 == 0 ? "RACE-A" : "RACE-B").price();
                price = checkout.addGiftCard(id, price, i % 2 == 0 ? "RACE-B" : "RACE-A").price();
            }
            ids.add(id);
            requests.add(new Checkout.Request(form.addresses().get(0).id(), form.addresses().get(0).id(), null, form.paymentMethods().get(0).id(), price));
        }
        ExecutorService threads = Executors.newFixedThreadPool(12);
        List<String> answers = new ArrayList<>();
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                int id = ids.get(i);
                Checkout.Request request = requests.get(i);
                results.add(threads.submit(() -> {
                    try {
                        checkout.place(id, request);
                        return "placed";
                    } catch (UserException | SQLException e) {
                        return DbErrors.message(e);
                    }
                }));
            }
            for (Future<String> result : results) {
                answers.add(result.get());
            }
        } finally {
            threads.shutdown();
        }
        List<String> coupon = answers.subList(0, 6);
        check(coupon.stream().filter("placed"::equals).count() == 2
                && coupon.stream().filter("Coupon RACE has been used up."::equals).count() == 4, "six simultaneous orders for two coupon uses: two placed");
        List<String> card = answers.subList(6, 12);
        check(card.stream().filter("placed"::equals).count() == 1 && card.stream().filter(a -> a.contains("has no balance left")).count() == 5
                && count(db, "gift_cards WHERE code LIKE 'RACE-%' AND balance_cents = 0") == 2, "six simultaneous orders for the same gift cards: one placed");
    }

    private static Row find(CrudService records, TableDef def, Map<String, Object> key) throws Exception {
        return records.list(def).stream().filter(row -> row.key().equals(key)).findFirst().orElseThrow();
    }
}
