package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import marketlab.service.Account;
import marketlab.service.CartService;
import marketlab.service.Option;
import marketlab.service.WishlistService;
import marketlab.service.WishlistService.Item;

/** The wishlists of a customer, one at a time. */
final class WishlistPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient WishlistService service;
    private final transient Account account;
    private final JComboBox<Option<Integer>> list = new JComboBox<>();
    private final JButton rename = new JButton("Rename");
    private final JButton delete = new JButton("Delete");
    private final Grid<Item> items = new Grid<>(Item::listingId)
            .text("Product", 190, Item::product)
            .text("Variant", 90, Item::variant)
            .text("Seller", 140, Item::seller)
            .money("Price", 110, Item::priceCents)
            .text("Availability", 110, Item::availability);
    private final JLabel status = Ui.plain("");
    private final JButton remove = new JButton("Remove");
    private final JButton addToCart = new JButton("Add to cart");
    private boolean loading;

    WishlistPanel(WishlistService service, CartService cart, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;
        setBorder(Ui.padding(Ui.GAP));

        Ui.noHtml(list.getRenderer());
        list.addActionListener(e -> {
            if (!loading) {
                status.setText("");
                showItems();
            }
        });
        JButton create = new JButton("New wishlist");
        create.addActionListener(e -> {
            JTextField name = new JTextField(24);
            ActionDialog.open(this, "New wishlist", new Ui.Form().add("Name", name), "Create", () -> {
                String typed = name.getText();
                return () -> service.create(account.id(), typed);
            }, this::refresh);
        });
        rename.addActionListener(e -> rename(list.getItemAt(list.getSelectedIndex())));
        delete.addActionListener(e -> delete(list.getItemAt(list.getSelectedIndex())));
        items.onSelect(item -> {
            remove.setEnabled(item != null);
            addToCart.setEnabled(item != null && item.active() && item.stock() > 0);
        });
        remove.addActionListener(e -> {
            int wishlist = Ui.chosen(list);
            int listing = items.selected().listingId();
            Ui.run(this, remove, () -> {
                service.remove(account.id(), wishlist, listing);
                return null;
            }, nothing -> showItems(), this::failed);
        });
        addToCart.addActionListener(e -> {
            Item item = items.selected();
            Ui.run(this, addToCart, () -> cart.add(account.id(), item.listingId(), 1),
                    inCart -> status.setText("Added. Your cart has " + inCart + " of " + item.product() + "."), this::failed);
        });

        JLabel label = new JLabel("Wishlist");
        label.setLabelFor(list);
        JPanel top = new JPanel(new BorderLayout());
        top.add(Ui.row(FlowLayout.LEADING, label, list), BorderLayout.CENTER);
        top.add(Ui.buttons(delete, rename, create), BorderLayout.LINE_END);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(Ui.buttons(remove, addToCart), BorderLayout.LINE_END);
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(items), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
    }

    void refresh() {
        refresh(Ui.chosen(list));
    }

    /** Shows the list with this number, or the first one when it no longer exists. */
    private void refresh(Integer chosen) {
        status.setText("");
        Ui.run(this, null, () -> service.lists(account.id()), lists -> {
            loading = true;
            list.setModel(new DefaultComboBoxModel<>(new Vector<>(lists)));
            lists.stream().filter(l -> l.id().equals(chosen)).findFirst().ifPresent(list::setSelectedItem);
            loading = false;
            list.setEnabled(!lists.isEmpty());
            rename.setEnabled(!lists.isEmpty());
            delete.setEnabled(!lists.isEmpty());
            showItems();
        });
    }

    private void showItems() {
        Integer chosen = Ui.chosen(list);
        if (chosen == null) {
            items.show(List.of());
            return;
        }
        Ui.run(this, null, () -> service.items(account.id(), chosen), loaded -> {
            if (chosen.equals(Ui.chosen(list))) {
                items.show(loaded);
                if (loaded.isEmpty()) {
                    status.setText("This wishlist is empty. You can save offers on the page of a product.");
                }
            }
        });
    }

    private void rename(Option<Integer> chosen) {
        JTextField name = new JTextField(chosen.label(), 24);
        ActionDialog.open(this, "Rename wishlist", new Ui.Form().add("Name", name), "Save", () -> {
            String typed = name.getText();
            return () -> {
                service.rename(account.id(), chosen.id(), typed);
                return chosen.id();
            };
        }, this::refresh);
    }

    private void delete(Option<Integer> chosen) {
        Object[] answers = {"Delete", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this,
                Ui.wrap("Delete the wishlist \"" + chosen.label() + "\" and everything saved in it?"),
                "Delete wishlist", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, answers, answers[1]);
        if (answer == 0) {
            Ui.run(this, delete, () -> {
                service.delete(account.id(), chosen.id());
                return null;
            }, nothing -> refresh(null), this::failed);
        }
    }

    /** The list or the offer may have changed in the meantime. */
    private void failed(Throwable error) {
        Ui.showError(this, error);
        refresh();
    }

    /** Asks in which list an offer should be saved, or for the name of a new one. */
    static void save(Component parent, JButton button, WishlistService service, Account account, int listingId, Runnable saved) {
        Ui.run(parent, button, () -> service.lists(account.id()), lists -> {
            List<Option<Integer>> choices = new ArrayList<>(lists);
            choices.add(new Option<>(null, "New wishlist"));
            JComboBox<Option<Integer>> wishlist = Ui.combo(choices);
            JTextField name = new JTextField(24);
            name.setEnabled(lists.isEmpty());
            wishlist.addActionListener(e -> name.setEnabled(Ui.chosen(wishlist) == null));
            Ui.Form form = new Ui.Form().add("Wishlist", wishlist).add("Name of the new wishlist", name);
            ActionDialog.open(parent, "Save to wishlist", form, "Save", () -> {
                Integer chosen = Ui.chosen(wishlist);
                String typed = name.getText();
                return () -> {
                    service.save(account.id(), chosen, typed, listingId);
                    return null;
                };
            }, nothing -> saved.run());
        });
    }
}
