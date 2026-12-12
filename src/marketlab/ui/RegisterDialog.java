package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.List;
import java.util.Vector;
import java.util.function.Consumer;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.NewAccount;
import marketlab.service.Option;
import marketlab.service.Role;

/** Sign-up form. The fields below the role depend on the chosen subtype. */
final class RegisterDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    private final JComboBox<Role> role = new JComboBox<>(Role.values());
    private final JTextField fullName = new JTextField(24);
    private final JTextField email = new JTextField(24);
    private final JTextField jobTitle = new JTextField(24);
    private final JComboBox<Option<Integer>> department;
    private final JTextField license = new JTextField(24);
    private final JComboBox<Option<Integer>> vehicle;

    RegisterDialog(Window owner, AccountService accounts, List<Option<Integer>> departments, List<Option<Integer>> vehicles,
                   Consumer<Account> created) {
        super(owner, "New account", ModalityType.APPLICATION_MODAL);
        department = new JComboBox<>(new Vector<>(departments));
        DefaultComboBoxModel<Option<Integer>> vehicleModel = new DefaultComboBoxModel<>();
        vehicleModel.addElement(new Option<>(null, "No vehicle yet"));
        vehicles.forEach(vehicleModel::addElement);
        vehicle = new JComboBox<>(vehicleModel);

        CardLayout cards = new CardLayout();
        JPanel details = new JPanel(cards);
        details.add(top(new JLabel("New customers start in the lowest loyalty tier.")), Role.CUSTOMER.name());
        details.add(top(new Ui.Form().add("Job title", jobTitle).add("Department", department)), Role.STAFF.name());
        details.add(top(new Ui.Form().add("Licence number", license).add("Vehicle", vehicle)), Role.COURIER.name());
        role.addActionListener(e -> cards.show(details, ((Role) role.getSelectedItem()).name()));

        JButton create = new JButton("Create account");
        create.addActionListener(e -> {
            NewAccount form = form();
            Ui.run(this, create, () -> accounts.register(form), account -> {
                dispose();
                created.accept(account);
            });
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, Ui.GAP, 0));
        buttons.add(cancel);
        buttons.add(create);

        JPanel body = new JPanel(new BorderLayout(0, Ui.GAP));
        body.setBorder(Ui.padding(16));
        body.add(new Ui.Form().add("Account type", role).add("Full name", fullName).add("Email", email),
                BorderLayout.NORTH);
        body.add(details, BorderLayout.CENTER);
        body.add(buttons, BorderLayout.SOUTH);
        setContentPane(body);
        getRootPane().setDefaultButton(create);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private NewAccount form() {
        Option<Integer> chosenDepartment = department.getItemAt(department.getSelectedIndex());
        return new NewAccount((Role) role.getSelectedItem(), fullName.getText(), email.getText(),
                jobTitle.getText(), chosenDepartment == null ? null : chosenDepartment.id(),
                license.getText(), vehicle.getItemAt(vehicle.getSelectedIndex()).id());
    }

    private static JPanel top(java.awt.Component component) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(component, BorderLayout.NORTH);
        return panel;
    }
}
