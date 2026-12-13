package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.execute;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import marketlab.db.Db;
import marketlab.db.Installer;
import marketlab.service.ReportService;
import marketlab.service.ReportService.LowStock;
import marketlab.service.ReportService.ProductReturns;
import marketlab.service.ReportService.ProductSales;
import marketlab.service.ReportService.Refunds;
import marketlab.service.ReportService.SellerSales;
import marketlab.service.Return;
import marketlab.service.ReturnService;

/** The reports against figures that were worked out by hand from the sample data, and against simple SQL. */
final class ReportChecks {

    private static final int CAN = 6;
    private static final int ZEYNEP = 7;
    private static final int NOVA = 1;
    private static final int KAMPUS = 3;

    private ReportChecks() {
    }

    static void run(Db db) throws Exception {
        new Installer(db, Path.of("")).install();
        sales(db);
        lowStock(db);
        returns(db);
        changes(db);
    }

    private static void sales(Db db) throws Exception {
        ReportService reports = new ReportService(db);
        List<SellerSales> all = List.of(
                new SellerSales(1, "Nova Teknoloji", 3, 7, 879300, 0, 109913),
                new SellerSales(2, "Ev & Yaşam", 4, 6, 486400, 129900, 32085),
                new SellerSales(3, "Kampüs Kırtasiye", 2, 8, 279200, 0, 34900));
        equal(all, reports.sellers(null), "sales by seller");
        equal(all, reports.sellers(365), "sales of the last year");
        check(all.get(1).netCents() == 356500 && all.get(1).earnedCents() == 324415, "a seller earns the net sales without the commission");
        equal(List.of(new SellerSales(1, "Nova Teknoloji", 2, 6, 629400, 0, 78675), new SellerSales(2, "Ev & Yaşam", 3, 5, 356500, 0, 32085),
                all.get(2)), reports.sellers(30), "sales of the last 30 days");
        equal(List.of(new SellerSales(2, "Ev & Yaşam", 2, 4, 226600, 0, 20394), new SellerSales(3, "Kampüs Kırtasiye", 1, 2, 79800, 0, 9975),
                new SellerSales(1, "Nova Teknoloji", 0, 0, 0, 0, 0)), reports.sellers(2), "a seller without a sale is shown last");

        equal(List.of(
                new ProductSales(3, "Notebook Set", "Stationery", 7, 0, 256300),
                new ProductSales(2, "USB-C Hub", "Computer Accessories", 5, 0, 449500),
                new ProductSales(5, "Ceramic Mug", "Home", 2, 0, 89800),
                new ProductSales(6, "Pen Set", "Stationery", 2, 0, 59800),
                new ProductSales(1, "Wireless Headphones", "Audio", 1, 0, 249900),
                new ProductSales(7, "Mechanical Keyboard", "Computer Accessories", 1, 0, 179900),
                new ProductSales(4, "Desk Lamp", "Home", 2, 1, 129900),
                new ProductSales(8, "Canvas Backpack", "Home", 1, 0, 99900)), reports.products(null), "best sellers");
        totals(db, "the sample data");
    }

    /** All reports add up to the totals stored in the orders. */
    private static void totals(Db db, String when) throws Exception {
        ReportService reports = new ReportService(db);
        long sold = reports.sellers(null).stream().mapToLong(SellerSales::soldCents).sum();
        long net = reports.sellers(null).stream().mapToLong(SellerSales::netCents).sum();
        check(count(db, "(SELECT SUM(total_cents) AS t FROM orders WHERE status <> 'cancelled') x WHERE t = " + sold) == 1, "sales are the order totals, " + when);
        check(reports.products(null).stream().mapToLong(ProductSales::netCents).sum() == net, "both sales reports agree, " + when);
    }

    private static void lowStock(Db db) throws Exception {
        ReportService reports = new ReportService(db);
        LowStock notebook = new LowStock("Notebook Set (A4)", "Kampüs Kırtasiye", "Ankara Fulfillment Center", 1, 3, 0);
        LowStock keyboard = new LowStock("Mechanical Keyboard (Turkish Q)", "Nova Teknoloji", "Istanbul Fulfillment Center", 4, 5, 0);
        equal(List.of(notebook, keyboard), reports.lowStock(), "low stock, the largest shortage first");
        db.transaction(c -> execute(c, """
                UPDATE stock_positions SET reorder_point = available_qty
                WHERE (seller_id, variant_id, warehouse_id) IN ((2, 5, 2), (3, 3, 2))"""));
        equal(List.of(notebook, keyboard,
                new LowStock("Ceramic Mug (Blue)", "Ev & Yaşam", "Ankara Fulfillment Center", 11, 11, 10),
                new LowStock("Notebook Set (A5)", "Kampüs Kırtasiye", "Ankara Fulfillment Center", 20, 20, 10)), reports.lowStock(),
                "what is exactly at its reorder point counts, with what is still on order");
        db.transaction(c -> execute(c, "UPDATE purchase_orders SET status = 'cancelled' WHERE purchase_order_id = 3"));
        check(reports.lowStock().get(2).onOrder() == 0, "a cancelled purchase order brings nothing");
    }

    private static void returns(Db db) throws Exception {
        ReportService reports = new ReportService(db);
        ProductReturns notebook = new ProductReturns(3, "Notebook Set", 4, 0, 0, 1, new BigDecimal("0.0"));
        ProductReturns keyboard = new ProductReturns(7, "Mechanical Keyboard", 1, 0, 1, 0, new BigDecimal("0.0"));
        equal(List.of(new ProductReturns(4, "Desk Lamp", 1, 1, 0, 0, new BigDecimal("100.0")), notebook, keyboard), reports.returns(null), "returns");
        equal(List.of(notebook, keyboard), reports.returns(30), "returns of the last 30 days");
        equal(new Refunds(3, 123405), reports.refunds(null), "refunds");
        equal(new Refunds(2, 0), reports.refunds(30), "refunds of the last 30 days");
        check(reports.returns(1).isEmpty() && reports.refunds(1).equals(new Refunds(0, 0)), "a period without returns");
    }

    /** Approved returns lower the sales, also when part of the refund is a gift card. */
    private static void changes(Db db) throws Exception {
        ReportService reports = new ReportService(db);
        ReturnService returns = new ReturnService(db);
        int keyboard = returns.request(CAN, 3, Map.of(1, 1), "The keys stick").get(0);
        check(reports.returns(null).stream().filter(r -> r.productId() == 7).allMatch(r -> r.rejected() == 1 && r.waiting() == 1 && r.approved() == 0),
                "a new request waits");
        long refunded = 123405 + approve(returns, KAMPUS, 2) + approve(returns, NOVA, keyboard);
        equal(new Refunds(4, refunded), reports.refunds(null), "refunds with a gift card");
        check(refunded == 123405 + 29665 + 179900, "the refunds are the paid shares");
        equal(new SellerSales(3, "Kampüs Kırtasiye", 2, 8, 279200, 34900, 30538), reports.sellers(null).get(2), "a returned unit lowers the net sales");
        equal(new SellerSales(1, "Nova Teknoloji", 3, 7, 879300, 179900, 87425), reports.sellers(null).get(0), "a returned keyboard");
        equal(new ProductReturns(3, "Notebook Set", 4, 1, 0, 0, new BigDecimal("25.0")),
                reports.returns(null).stream().filter(r -> r.productId() == 3).findFirst().orElseThrow(), "the return rate");
        totals(db, "after the returns");
    }

    private static long approve(ReturnService returns, int sellerId, int returnId) throws Exception {
        returns.inspect(ZEYNEP, sellerId, returnId, "As new");
        Return.Refund refund = returns.refund(ZEYNEP, sellerId, returnId);
        returns.approve(ZEYNEP, sellerId, returnId, true, refund);
        return refund.totalCents();
    }

    private static void equal(Object expected, Object found, String what) {
        boolean same = expected.equals(found);
        check(same, same ? what : what + "\n expected " + expected + "\n found    " + found);
    }
}
