package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import marketlab.crud.FieldType;
import marketlab.db.UserException;
import marketlab.service.Money;
import marketlab.service.Option;
import marketlab.service.ProcurementService;
import marketlab.service.PurchaseOrder;
import marketlab.service.StockService;

/** A new purchase order: products are added one by one to a list below the fields. */
final class PurchaseForm extends JPanel {
    private static final long serialVersionUID = 1L;

    private final JComboBox<Option<Integer>> supplier;
    private final JComboBox<Option<Integer>> warehouse;
    private final JComboBox<Option<Integer>> product;
    private final JSpinner quantity = new JSpinner(new SpinnerNumberModel(1, 1, StockService.MAX_UNITS, 1));
    private final JTextField cost = new JTextField(10);
    private final transient List<PurchaseOrder.NewLine> lines = new ArrayList<>();
    private final Grid<PurchaseOrder.NewLine> list = new Grid<>(PurchaseOrder.NewLine::variantId)
            .text("Product", 200, PurchaseOrder.NewLine::product)
            .number("Units", 60, PurchaseOrder.NewLine::quantity)
            .money("Unit cost", 100, PurchaseOrder.NewLine::unitCostCents)
            .money("Cost", 110, PurchaseOrder.NewLine::costCents);
    private final JLabel total = new JLabel();

    PurchaseForm(List<Option<Integer>> suppliers, List<Option<Integer>> warehouses, List<Option<Integer>> products) {
        super(new BorderLayout(0, Ui.GAP));
        supplier = Ui.combo(suppliers);
        warehouse = Ui.combo(warehouses);
        product = Ui.combo(products);

        JButton add = new JButton("Add to order");
        add.addActionListener(e -> addLine());
        JButton remove = new JButton("Remove");
        remove.setEnabled(false);
        remove.addActionListener(e -> {
            lines.remove(list.selected());
            showLines();
        });
        list.onSelect(line -> remove.setEnabled(line != null));
        JScrollPane pane = new JScrollPane(list);
        pane.setPreferredSize(new Dimension(480, 130));
        Ui.Form form = new Ui.Form();
        form.add("Supplier", supplier).add("Deliver to", warehouse).add("Product", product).add("Units", quantity)
                .add("Unit cost (TRY)", cost).addWide(Ui.buttons(add));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(total, BorderLayout.LINE_START);
        bottom.add(Ui.buttons(remove), BorderLayout.LINE_END);
        add(form, BorderLayout.NORTH);
        add(pane, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        showLines();
    }

    Integer supplier() {
        return Ui.chosen(supplier);
    }

    Integer warehouse() {
        return Ui.chosen(warehouse);
    }

    /** A product that was filled in but not added would otherwise be forgotten. */
    List<PurchaseOrder.NewLine> lines() {
        if (!cost.getText().isBlank()) {
            throw new UserException("Add the last product to the order, or clear its unit cost.");
        }
        return List.copyOf(lines);
    }

    private void addLine() {
        Option<Integer> chosen = product.getItemAt(product.getSelectedIndex());
        try {
            if (chosen == null) {
                throw new UserException("This seller doesn't offer any products. Add a listing first.");
            }
            if (lines.stream().anyMatch(line -> line.variantId() == chosen.id())) {
                throw new UserException(chosen.label() + " is already in the order. Remove it first to change it.");
            }
            PurchaseOrder.NewLine line = new PurchaseOrder.NewLine(chosen.id(), chosen.label(),
                    Ui.value(quantity, "Enter a quantity between 1 and " + StockService.MAX_UNITS + "."),
                    (Integer) FieldType.MONEY.parse(cost.getText().strip()));
            ProcurementService.checkLine(line);
            lines.add(line);
        } catch (UserException e) {
            Ui.showError(this, e);
            return;
        }
        cost.setText("");
        quantity.setValue(1);
        showLines();
    }

    private void showLines() {
        list.show(List.copyOf(lines));
        total.setText("Total " + Money.format(lines.stream().mapToLong(PurchaseOrder.NewLine::costCents).sum()));
    }
}
