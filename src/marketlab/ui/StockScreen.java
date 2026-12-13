package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.SellerService;
import marketlab.service.StockService;

/** The stock of a seller by product and warehouse, and the batches, reservations and movements behind it. */
final class StockScreen extends SellerScreen {
    private static final long serialVersionUID = 1L;

    private record Choices(List<Option<Integer>> products, List<Option<Integer>> warehouses) {
    }

    private final transient StockService service;
    private final Grid<StockService.Position> positions = new Grid<StockService.Position>(p -> p.variantId() + "/" + p.warehouseId())
            .text("Product", 220, StockService.Position::product)
            .text("Warehouse", 190, StockService.Position::warehouse)
            .number("Available", 75, StockService.Position::available)
            .number("Reserved", 75, StockService.Position::reserved)
            .number("Reorder at", 75, StockService.Position::reorderPoint)
            .text("Note", 90, p -> p.low() ? "Low stock" : "");
    private final Grid<StockService.Batch> batches = new Grid<>(StockService.Batch::id)
            .number("Batch", 70, StockService.Batch::id)
            .text("Zone / bin", 140, StockService.Batch::bin)
            .text("Received", 140, b -> Ui.dateTime(b.receivedAt()))
            .number("Units", 80, StockService.Batch::quantity);
    private final Grid<StockService.Reservation> reservations = new Grid<StockService.Reservation>(r -> r.orderId() + "/" + r.lineNo())
            .number("Order", 70, StockService.Reservation::orderId)
            .text("Placed", 140, r -> Ui.dateTime(r.placedAt()))
            .text("Customer", 160, StockService.Reservation::customer)
            .text("Order status", 110, r -> Ui.capitalize(r.status()))
            .number("Units", 70, StockService.Reservation::quantity)
            .number("Still to ship", 90, StockService.Reservation::toShip);
    private final Grid<StockService.Movement> movements = new Grid<>(StockService.Movement::id)
            .text("Date", 130, m -> Ui.dateTime(m.at()))
            .number("Batch", 60, StockService.Movement::batchId)
            .number("Change", 70, StockService.Movement::change)
            .text("Reason", 280, StockService.Movement::reason)
            .text("Staff", 140, StockService.Movement::staff);
    private final JButton addPosition = new JButton("Add product to a warehouse");
    private final JButton reorderPoint = new JButton("Change reorder point");
    private final JButton addBatch = new JButton("Add units");
    private final JButton correct = new JButton("Correct count");
    private final JTabbedPane tabs = new JTabbedPane();
    private int seller;

    StockScreen(StockService service, SellerService sellers, Account account) {
        super("Stock", sellers, account);
        this.service = service;

        positions.onSelect(this::showDetails);
        batches.onSelect(b -> correct.setEnabled(b != null)).onDoubleClick(this::correct);
        correct.setEnabled(false);
        addPosition.addActionListener(e -> addPosition());
        reorderPoint.addActionListener(e -> changeReorderPoint(positions.selected()));
        addBatch.addActionListener(e -> addBatch(positions.selected()));
        correct.addActionListener(e -> correct(batches.selected()));

        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(new JScrollPane(positions), BorderLayout.CENTER);
        top.add(Ui.buttons(addPosition, reorderPoint), BorderLayout.SOUTH);
        tabs.addTab("Batches", tab(batches, addBatch, correct));
        tabs.addTab("Reservations", tab(reservations));
        tabs.addTab("Movements", tab(movements));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, tabs);
        split.setResizeWeight(0.5);
        split.setDividerLocation(290);
        split.setBorder(BorderFactory.createEmptyBorder());
        setContent(split);
        showDetails(null);
    }

    private static JComponent tab(Grid<?> grid, JButton... buttons) {
        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.setBorder(Ui.padding(Ui.GAP));
        panel.add(new JScrollPane(grid), BorderLayout.CENTER);
        if (buttons.length > 0) {
            panel.add(Ui.buttons(buttons), BorderLayout.SOUTH);
        }
        return panel;
    }

    @Override
    void showSeller(int sellerId) {
        seller = sellerId;
        Ui.run(this, null, () -> service.positions(account.id(), sellerId), list -> {
            // Another seller may have been chosen while this one was loading.
            if (seller == sellerId) {
                positions.show(list);
            }
        });
    }

    private void showDetails(StockService.Position chosen) {
        reorderPoint.setEnabled(chosen != null);
        addBatch.setEnabled(chosen != null);
        if (chosen == null) {
            show(new StockService.Details(List.of(), List.of(), List.of()));
            return;
        }
        int sellerId = seller;
        Ui.run(this, null, () -> service.details(account.id(), sellerId, chosen.variantId(), chosen.warehouseId()), details -> {
            if (chosen.equals(positions.selected())) {
                show(details);
            }
        });
    }

    private void show(StockService.Details details) {
        batches.show(details.batches());
        reservations.show(details.reservations());
        movements.show(details.movements());
        tabs.setTitleAt(0, "Batches (" + details.batches().size() + ")");
        tabs.setTitleAt(1, "Reservations (" + details.reservations().size() + ")");
        tabs.setTitleAt(2, "Movements (" + details.movements().size() + ")");
    }

    private void addPosition() {
        int sellerId = seller;
        Ui.run(this, addPosition, () -> new Choices(service.products(account.id(), sellerId), service.warehouses()), choices -> {
            JComboBox<Option<Integer>> product = Ui.combo(choices.products());
            JComboBox<Option<Integer>> warehouse = Ui.combo(choices.warehouses());
            JSpinner reorder = units(0, 0);
            Ui.Form form = new Ui.Form();
            form.add("Product", product).add("Warehouse", warehouse).add("Reorder when this many are left", reorder);
            ActionDialog.open(this, "Add product to a warehouse", form, "Add product", () -> {
                Integer variantId = Ui.chosen(product);
                Integer warehouseId = Ui.chosen(warehouse);
                int point = reorderPoint(reorder);
                return () -> {
                    service.addPosition(account.id(), sellerId, variantId, warehouseId, point);
                    return null;
                };
            }, nothing -> { });
            showSeller(sellerId);
        });
    }

    private void changeReorderPoint(StockService.Position position) {
        int sellerId = seller;
        JSpinner reorder = units(position.reorderPoint(), 0);
        Ui.Form form = new Ui.Form();
        form.add("Product", Ui.plain(position.product())).add("Warehouse", Ui.plain(position.warehouse()))
                .add("Reorder when this many are left", reorder);
        ActionDialog.open(this, "Change reorder point", form, "Save", () -> {
            int point = reorderPoint(reorder);
            return () -> {
                service.changeReorderPoint(account.id(), sellerId, position.variantId(), position.warehouseId(), point);
                return null;
            };
        }, nothing -> { });
        showSeller(sellerId);
    }

    private static int reorderPoint(JSpinner spinner) {
        return Ui.value(spinner, "Enter a reorder point between 0 and " + StockService.MAX_UNITS + ".");
    }

    private void addBatch(StockService.Position position) {
        int sellerId = seller;
        Ui.run(this, addBatch, () -> service.bins(position.warehouseId()), bins -> {
            JComboBox<Option<Integer>> bin = Ui.combo(bins);
            JSpinner quantity = units(1, 1);
            JTextField reason = new JTextField(24);
            Ui.Form form = new Ui.Form();
            form.add("Product", Ui.plain(position.product())).add("Warehouse", Ui.plain(position.warehouse()))
                    .add("Zone / bin", bin).add("Units", quantity).add("Where they come from", reason);
            ActionDialog.open(this, "Add units", form, "Add units", () -> {
                Integer binId = Ui.chosen(bin);
                int units = Ui.value(quantity, "Enter a quantity between 1 and " + StockService.MAX_UNITS + ".");
                String why = reason.getText();
                return () -> {
                    service.addBatch(account.id(), sellerId, position.variantId(), position.warehouseId(), binId, units, why);
                    return null;
                };
            }, nothing -> { });
            showSeller(sellerId);
        });
    }

    private void correct(StockService.Batch batch) {
        int sellerId = seller;
        JSpinner counted = units(batch.quantity(), 0);
        JTextField reason = new JTextField(24);
        Ui.Form form = new Ui.Form();
        form.add("Batch", Ui.plain(batch.id() + ", " + batch.bin())).add("Units on record", Ui.plain(String.valueOf(batch.quantity())))
                .add("Units counted", counted).add("Reason", reason);
        ActionDialog.open(this, "Correct count", form, "Save count", () -> {
            int units = Ui.value(counted, "Enter a quantity between 0 and " + StockService.MAX_UNITS + ".");
            String why = reason.getText();
            return () -> {
                service.correct(account.id(), sellerId, batch.id(), batch.quantity(), units, why);
                return null;
            };
        }, nothing -> { });
        // After an error too: an order may have changed the batch.
        showSeller(sellerId);
    }

    private static JSpinner units(int value, int minimum) {
        return new JSpinner(new SpinnerNumberModel(value, minimum, StockService.MAX_UNITS, 1));
    }
}
