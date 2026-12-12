package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Vector;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import marketlab.service.Account;
import marketlab.service.CartService;
import marketlab.service.CatalogService;
import marketlab.service.Option;
import marketlab.service.Product;

/** Product search. Opening a product replaces the list with its page. */
final class CatalogScreen extends Screen {
    private static final long serialVersionUID = 1L;
    private static final String LIST = "list";
    private static final String PRODUCT = "product";

    private final transient CatalogService catalog;
    private final CardLayout cards = new CardLayout();
    private final ProductPanel product;
    private final JTextField text = new JTextField(20);
    private final JComboBox<Option<Integer>> category = new JComboBox<>();
    private final JButton search = new JButton("Search");
    private final JButton view = new JButton("View product");
    private final JLabel count = new JLabel();
    private final Grid<Product.Summary> products = new Grid<>(Product.Summary::id)
            .text("Product", 190, Product.Summary::name)
            .text("Brand", 80, Product.Summary::brand)
            .text("Category", 140, Product.Summary::category)
            .money("Price from", 110, Product.Summary::lowestPriceCents)
            .number("Sellers", 60, Product.Summary::sellers)
            .number("In stock", 60, Product.Summary::stock)
            .number("Rating", 60, Product.Summary::rating);
    private boolean productOpen;
    private boolean loadingCategories;
    private int searches;

    CatalogScreen(CatalogService catalog, CartService cart, Account account, Runnable openCart) {
        super(null);
        this.catalog = catalog;
        setLayout(cards);
        product = new ProductPanel(catalog, cart, account, this::showList, openCart);
        add(listPanel(), LIST);
        add(product, PRODUCT);
    }

    private JPanel listPanel() {
        search.addActionListener(e -> search());
        text.addActionListener(e -> search());
        category.addActionListener(e -> {
            if (!loadingCategories) {
                search();
            }
        });
        Ui.noHtml(category.getRenderer());
        view.addActionListener(e -> open(products.selected()));
        products.onDoubleClick(this::open).onSelect(p -> view.setEnabled(p != null));
        view.setEnabled(false);

        JLabel textLabel = new JLabel("Search");
        textLabel.setLabelFor(text);
        JLabel categoryLabel = new JLabel("Category");
        categoryLabel.setLabelFor(category);
        JPanel top = new JPanel(new BorderLayout(0, Ui.GAP));
        top.add(Ui.title("Catalog"), BorderLayout.NORTH);
        top.add(Ui.row(FlowLayout.LEADING, textLabel, text, categoryLabel, category, search, count), BorderLayout.CENTER);

        JPanel panel = new JPanel(new BorderLayout(0, Ui.GAP));
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(products), BorderLayout.CENTER);
        panel.add(Ui.buttons(view), BorderLayout.SOUTH);
        return panel;
    }

    @Override
    void refresh() {
        if (productOpen) {
            product.refresh();
            return;
        }
        Ui.run(this, null, catalog::categories, categories -> {
            showCategories(categories);
            search();
        });
    }

    private void showCategories(List<Option<Integer>> categories) {
        Option<Integer> chosen = category.getItemAt(category.getSelectedIndex());
        Vector<Option<Integer>> items = new Vector<>(categories);
        items.add(0, new Option<>(null, "All categories"));
        loadingCategories = true;
        category.setModel(new DefaultComboBoxModel<>(items));
        if (items.contains(chosen)) {
            category.setSelectedItem(chosen);
        }
        loadingCategories = false;
    }

    private void search() {
        String wanted = text.getText();
        Option<Integer> chosen = category.getItemAt(category.getSelectedIndex());
        Integer categoryId = chosen == null ? null : chosen.id();
        int number = ++searches;
        Ui.run(this, search, () -> catalog.search(wanted, categoryId), found -> {
            // An older, slower answer must not replace a newer one.
            if (number != searches) {
                return;
            }
            products.show(found);
            count.setText(found.isEmpty() ? "No products found" : found.size() + (found.size() == 1 ? " product" : " products"));
        });
    }

    private void open(Product.Summary chosen) {
        if (chosen != null) {
            product.open(chosen.id(), view, () -> {
                productOpen = true;
                cards.show(this, PRODUCT);
            });
        }
    }

    private void showList() {
        productOpen = false;
        cards.show(this, LIST);
        refresh();
    }
}
