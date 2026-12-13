package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SpinnerNumberModel;
import marketlab.crud.CrudService;
import marketlab.crud.Definitions;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.ProcurementService;
import marketlab.service.PurchaseOrder;
import marketlab.service.SellerService;
import marketlab.service.StockService;

/** The purchase orders of a seller, their deliveries and the seller's suppliers. */
final class ProcurementScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private record Choices(List<Option<Integer>> suppliers, List<Option<Integer>> warehouses, List<Option<Integer>> products) {
    }

    private record Arrivals(List<PurchaseOrder.Line> lines, List<Option<Integer>> bins) {
    }

    private final transient ProcurementService service;
    private final transient StockService stock;
    private final transient CrudService records;
    private final Grid<PurchaseOrder> orders = new Grid<>(PurchaseOrder::id)
            .number("Order", 55, PurchaseOrder::id)
            .text("Ordered", 125, o -> Ui.dateTime(o.orderedAt()))
            .text("Supplier", 160, PurchaseOrder::supplier)
            .text("Deliver to", 180, PurchaseOrder::warehouse)
            .text("Status", 130, o -> Ui.capitalize(o.status().replace('_', ' ')))
            .text("Received", 90, o -> o.received() + " of " + o.ordered())
            .money("Cost", 120, PurchaseOrder::costCents);
    private final Grid<PurchaseOrder.Line> lines = new Grid<>(PurchaseOrder.Line::lineNo)
            .text("Product", 220, PurchaseOrder.Line::product)
            .number("Ordered", 75, PurchaseOrder.Line::quantity)
            .number("Received", 75, PurchaseOrder.Line::received)
            .number("Missing", 75, PurchaseOrder.Line::missing)
            .money("Unit cost", 110, PurchaseOrder.Line::unitCostCents)
            .money("Cost", 120, PurchaseOrder.Line::costCents);
    private final Grid<PurchaseOrder.Receipt> receipts = new Grid<>(PurchaseOrder.Receipt::id)
            .number("Receipt", 70, PurchaseOrder.Receipt::id)
            .text("Date", 140, r -> Ui.dateTime(r.at()))
            .text("Products", 470, PurchaseOrder.Receipt::contents);
    private final JButton newOrder = new JButton("New purchase order");
    private final JButton cancel = new JButton("Cancel order");
    private final JButton receive = new JButton("Receive goods");
    private final JTabbedPane details = new JTabbedPane();
    private final JPanel supplierArea = new JPanel(new BorderLayout());
    private CrudPanel suppliers;
    private int seller;

    ProcurementScreen(ProcurementService service, StockService stock, SellerService sellers, CrudService records, Account account) {
        super("Procurement", sellers, account);
        this.service = service;
        this.stock = stock;
        this.records = records;

        orders.onSelect(this::showDetails);
        newOrder.addActionListener(e -> order());
        cancel.addActionListener(e -> cancel(orders.selected()));
        receive.addActionListener(e -> receive(orders.selected()));
        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(new JScrollPane(orders), BorderLayout.CENTER);
        top.add(Ui.buttons(newOrder, cancel, receive), BorderLayout.SOUTH);
        details.addTab("Products", new JScrollPane(lines));
        details.addTab("Deliveries", new JScrollPane(receipts));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, details);
        split.setResizeWeight(0.6);
        split.setDividerLocation(320);
        split.setBorder(BorderFactory.createEmptyBorder());
        JPanel orderTab = new JPanel(new BorderLayout());
        orderTab.setBorder(Ui.padding(Ui.GAP));
        orderTab.add(split, BorderLayout.CENTER);
        supplierArea.setBorder(Ui.padding(Ui.GAP));

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Purchase orders", orderTab);
        tabs.addTab("Suppliers", supplierArea);
        setContent(tabs);
        showDetails(null);
    }

    @Override
    void showSeller(int sellerId) {
        if (suppliers == null || seller != sellerId) {
            suppliers = new CrudPanel(records, Definitions.suppliers(sellerId));
            supplierArea.removeAll();
            supplierArea.add(suppliers, BorderLayout.CENTER);
            supplierArea.revalidate();
            supplierArea.repaint();
        }
        seller = sellerId;
        suppliers.refresh();
        showOrders(sellerId);
    }

    private void showOrders(int sellerId) {
        Ui.run(this, null, () -> service.orders(account.id(), sellerId), list -> {
            // Another seller may have been chosen while this one was loading.
            if (seller == sellerId) {
                orders.show(list);
            }
        });
    }

    private void showDetails(PurchaseOrder chosen) {
        cancel.setEnabled(chosen != null && chosen.canBeCancelled());
        receive.setEnabled(chosen != null && chosen.canBeReceived());
        if (chosen == null) {
            show(new PurchaseOrder.Details(List.of(), List.of()));
            return;
        }
        int sellerId = seller;
        Ui.run(this, null, () -> service.details(account.id(), sellerId, chosen.id()), loaded -> {
            if (chosen.equals(orders.selected())) {
                show(loaded);
            }
        });
    }

    private void show(PurchaseOrder.Details loaded) {
        lines.show(loaded.lines());
        receipts.show(loaded.receipts());
        details.setTitleAt(0, "Products (" + loaded.lines().size() + ")");
        details.setTitleAt(1, "Deliveries (" + loaded.receipts().size() + ")");
    }

    private void order() {
        int sellerId = seller;
        Ui.run(this, newOrder, () -> new Choices(service.suppliers(account.id(), sellerId), stock.warehouses(),
                stock.products(account.id(), sellerId)), choices -> {
            PurchaseForm form = new PurchaseForm(choices.suppliers(), choices.warehouses(), choices.products());
            ActionDialog.open(this, "New purchase order", form, "Place order", () -> {
                Integer supplierId = form.supplier();
                Integer warehouseId = form.warehouse();
                List<PurchaseOrder.NewLine> products = form.lines();
                return () -> service.order(account.id(), sellerId, supplierId, warehouseId, products);
            }, id -> { });
            showOrders(sellerId);
        });
    }

    private void cancel(PurchaseOrder order) {
        int sellerId = seller;
        Object[] answers = {"Cancel order", "Keep order"};
        JLabel question = Ui.wrap("Cancel purchase order " + order.id() + " from " + order.supplier() + "?");
        int answer = JOptionPane.showOptionDialog(this, question, "Cancel purchase order", JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, answers, answers[1]);
        if (answer == 0) {
            Ui.run(this, cancel, () -> {
                service.cancel(account.id(), sellerId, order.id());
                return null;
            }, nothing -> showOrders(sellerId), e -> {
                Ui.showError(this, e);
                showOrders(sellerId);
            });
        }
    }

    private void receive(PurchaseOrder order) {
        int sellerId = seller;
        Ui.run(this, receive, () -> new Arrivals(service.details(account.id(), sellerId, order.id()).lines(),
                stock.bins(order.warehouseId())), loaded -> {
            List<Supplier<PurchaseOrder.Arrival>> fields = new ArrayList<>();
            Ui.Form form = new Ui.Form();
            form.add("Warehouse", Ui.plain(order.warehouse()));
            for (PurchaseOrder.Line line : loaded.lines()) {
                if (line.missing() > 0) {
                    JSpinner arrived = new JSpinner(new SpinnerNumberModel(line.missing(), 0, line.missing(), 1));
                    JComboBox<Option<Integer>> bin = Ui.combo(loaded.bins());
                    fields.add(() -> new PurchaseOrder.Arrival(line.lineNo(),
                            Ui.value(arrived, "Enter how many units arrived, at most " + line.missing() + " x " + line.product() + "."),
                            Ui.chosen(bin)));
                    form.add(Ui.plain(line.product() + ", " + line.missing() + " missing"),
                            Ui.row(FlowLayout.LEADING, arrived, new JLabel("into bin"), bin));
                }
            }
            ActionDialog.open(this, "Receive purchase order " + order.id(), form, "Add to stock", () -> {
                List<PurchaseOrder.Arrival> arrivals = fields.stream().map(Supplier::get).toList();
                return () -> service.receive(account.id(), sellerId, order.id(), arrivals);
            }, receiptId -> { });
            // After an error too: someone else may have received the same delivery.
            showOrders(sellerId);
        });
    }
}
