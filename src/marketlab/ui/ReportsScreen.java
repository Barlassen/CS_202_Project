package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.UIManager;
import marketlab.service.Money;
import marketlab.service.Option;
import marketlab.service.ReportService;
import marketlab.service.ReportService.LowStock;
import marketlab.service.ReportService.ProductReturns;
import marketlab.service.ReportService.ProductSales;
import marketlab.service.ReportService.Refunds;
import marketlab.service.ReportService.SellerSales;

/** Four reports, each with a bar chart above its table. */
final class ReportsScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private record Returns(List<ProductReturns> products, Refunds refunds) {
    }

    private final transient ReportService service;
    private final JComboBox<Option<Integer>> period = Ui.combo(List.of(new Option<>(null, "All time"), new Option<>(365, "Last 12 months"),
            new Option<>(90, "Last 90 days"), new Option<>(30, "Last 30 days"), new Option<>(7, "Last 7 days")));
    private final JTabbedPane tabs = new JTabbedPane();
    /** How each tab loads its data, in the order of the tabs. */
    private final transient List<Runnable> loading = new ArrayList<>();
    private int requests;

    private final BarChart sellerChart = new BarChart();
    private final JLabel sellerTotal = Ui.plain("");
    private final Grid<SellerSales> sellers = new Grid<>(SellerSales::sellerId)
            .text("Seller", 150, SellerSales::seller)
            .number("Orders", 55, SellerSales::orders)
            .number("Units", 55, SellerSales::units)
            .money("Sales", 110, SellerSales::soldCents)
            .money("Returned", 110, SellerSales::returnedCents)
            .money("Net sales", 110, SellerSales::netCents)
            .money("Commission", 110, SellerSales::commissionCents)
            .money("Seller earns", 110, SellerSales::earnedCents);

    private final BarChart productChart = new BarChart();
    private final JLabel productTotal = Ui.plain("");
    private final Grid<ProductSales> products = new Grid<>(ProductSales::productId)
            .text("Product", 190, ProductSales::product)
            .text("Category", 150, ProductSales::category)
            .number("Units sold", 80, ProductSales::units)
            .number("Returned", 80, ProductSales::returned)
            .number("Net units", 80, ProductSales::netUnits)
            .money("Net sales", 120, ProductSales::netCents);

    private final BarChart stockChart = new BarChart();
    private final JLabel stockTotal = Ui.plain("");
    private final Grid<LowStock> stock = new Grid<LowStock>(s -> s)
            .text("Product", 190, LowStock::product)
            .text("Seller", 140, LowStock::seller)
            .text("Warehouse", 180, LowStock::warehouse)
            .number("Available", 75, LowStock::available)
            .number("Reorder at", 75, LowStock::reorderPoint)
            .number("On order", 75, LowStock::onOrder);

    private final BarChart returnChart = new BarChart();
    private final JLabel returnTotal = Ui.plain("");
    private final Grid<ProductReturns> returns = new Grid<>(ProductReturns::productId)
            .text("Product", 190, ProductReturns::product)
            .number("Delivered units", 95, ProductReturns::delivered)
            .number("Returned", 80, ProductReturns::approved)
            .number("Rejected", 80, ProductReturns::rejected)
            .number("Waiting", 80, ProductReturns::waiting)
            .number("Return rate (%)", 95, ProductReturns::ratePercent);

    ReportsScreen(ReportService service) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        tab("Sales by seller", sellerChart, sellerTotal, sellers, service::sellers, this::showSellers);
        tab("Best sellers", productChart, productTotal, products, service::products, this::showProducts);
        tab("Low stock", stockChart, stockTotal, stock, days -> service.lowStock(), this::showStock);
        tab("Returns", returnChart, returnTotal, returns, days -> new Returns(service.returns(days), service.refunds(days)), this::showReturns);
        tabs.addChangeListener(e -> refresh());
        period.addActionListener(e -> refresh());

        JLabel label = new JLabel("Orders placed in");
        label.setLabelFor(period);
        JPanel top = new JPanel(new BorderLayout());
        top.add(Ui.title("Reports"), BorderLayout.LINE_START);
        top.add(Ui.row(FlowLayout.TRAILING, label, period), BorderLayout.LINE_END);
        add(top, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    private interface Load<T> {
        T of(Integer days) throws Exception;
    }

    private interface Show<T> {
        void show(T result);
    }

    private <T> void tab(String title, BarChart chart, JLabel total, Grid<?> table, Load<T> load, Show<T> show) {
        JPanel chartPane = new JPanel(new BorderLayout());
        chartPane.setBorder(UIManager.getBorder("ScrollPane.border"));
        chartPane.add(chart, BorderLayout.CENTER);
        JPanel lower = new JPanel(new BorderLayout(0, Ui.GAP));
        lower.add(new JScrollPane(table), BorderLayout.CENTER);
        lower.add(total, BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, chartPane, lower);
        split.setResizeWeight(0.5);
        split.setDividerLocation(270);
        split.setBorder(Ui.padding(Ui.GAP));
        tabs.addTab(title, split);
        loading.add(() -> {
            Integer days = Ui.chosen(period);
            int request = ++requests;
            Ui.run(this, null, () -> load.of(days), result -> {
                // An older, slower answer must not replace a newer one.
                if (request == requests) {
                    show.show(result);
                }
            });
        });
    }

    @Override
    void refresh() {
        // The stock is always shown as it is now.
        period.setEnabled(tabs.getSelectedIndex() != 2);
        loading.get(tabs.getSelectedIndex()).run();
    }

    private void showSellers(List<SellerSales> list) {
        sellers.show(list);
        draw(sellerChart, "Net sales by seller", "", list, s -> new BarChart.Bar(s.seller(), s.netCents(), null, Money.format(s.netCents()),
                count(s.orders(), "order") + ", " + count(s.units(), "unit")));
        sellerTotal.setText("Total: " + Money.format(list.stream().mapToLong(SellerSales::netCents).sum()) + " net sales, "
                + Money.format(list.stream().mapToLong(SellerSales::commissionCents).sum())
                + " commission. Sales are before discounts and without cancelled orders.");
    }

    private void showProducts(List<ProductSales> list) {
        products.show(list);
        draw(productChart, "Units sold, without returns", "", list, p -> new BarChart.Bar(p.product(), p.netUnits(), null, "" + p.netUnits(),
                count(p.netUnits(), "unit") + ", " + Money.format(p.netCents())));
        productTotal.setText("Total: " + count(list.stream().mapToLong(ProductSales::netUnits).sum(), "unit") + ", "
                + Money.format(list.stream().mapToLong(ProductSales::netCents).sum()) + " net sales.");
    }

    private void showStock(List<LowStock> list) {
        stock.show(list);
        draw(stockChart, "Available units", "The mark is the reorder point.", list, s -> new BarChart.Bar(s.product() + ", " + s.seller(),
                s.available(), (long) s.reorderPoint(), s.available() + " (reorder at " + s.reorderPoint() + ")",
                s.available() + " available, reorder at " + s.reorderPoint() + ", " + s.onOrder() + " on order, " + s.warehouse()));
        stockTotal.setText(list.isEmpty() ? "Nothing is at or below its reorder point now."
                : count(list.size(), "stock position") + " at or below the reorder point now.");
    }

    private void showReturns(Returns result) {
        returns.show(result.products());
        draw(returnChart, "Returned units", "", result.products(), p -> new BarChart.Bar(p.product(), p.approved(), null, "" + p.approved(),
                p.approved() + " returned, " + p.rejected() + " rejected, " + p.waiting() + " waiting"));
        returnTotal.setText(count(result.refunds().requests(), "return request") + ", "
                + Money.format(result.refunds().refundedCents()) + " refunded.");
    }

    private static <T> void draw(BarChart chart, String title, String note, List<T> list, Function<T, BarChart.Bar> bar) {
        String shown = list.size() > BarChart.MAX_BARS ? "First " + BarChart.MAX_BARS + " of " + list.size() + ". " : "";
        chart.show(title, (shown + note).strip(), list.stream().map(bar).toList());
    }

    private static String count(long number, String what) {
        return number + " " + what + (number == 1 ? "" : "s");
    }
}
