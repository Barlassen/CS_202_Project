package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Vector;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;
import marketlab.crud.CrudService;
import marketlab.crud.FieldDef;
import marketlab.crud.Row;
import marketlab.crud.TableDef;
import marketlab.db.UserException;
import marketlab.service.Option;

/** The form for one record. It stays open after an error, so nothing has to be typed again. */
final class RecordDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    private final transient Map<String, List<Option<Object>>> options;
    /** Reads and checks the field of each column. */
    private final transient Map<String, Supplier<Object>> inputs = new LinkedHashMap<>();

    /** Opens the form. A row of null means a new record. The key of the saved record is passed to saved. */
    static void open(Component parent, JButton button, CrudService service, TableDef def, Row row,
                     Consumer<Map<String, Object>> saved) {
        Ui.run(parent, button, () -> service.options(def), options ->
                new RecordDialog(Ui.windowOf(parent), service, def, row, options, saved).setVisible(true));
    }

    private RecordDialog(Window owner, CrudService service, TableDef def, Row row, Map<String, List<Option<Object>>> options,
                 Consumer<Map<String, Object>> saved) {
        super(owner, (row == null ? "New " : "Edit ") + def.recordName, ModalityType.APPLICATION_MODAL);
        this.options = options;

        Ui.Form form = new Ui.Form();
        for (FieldDef field : def.fields) {
            if (!field.isReadOnly()) {
                JComponent input = input(field, row);
                boolean fixed = row != null && def.isFixed(field);
                if (fixed) {
                    input.setEnabled(false);
                    inputs.remove(field.column);
                }
                String pattern = field.type.pattern();
                form.add(field.label + (pattern.isEmpty() ? "" : " (" + pattern + ")")
                        + (field.isRequired() ? "" : " (optional)"), input);
            }
        }

        JButton save = new JButton(row == null ? "Add " + def.recordName : "Save changes");
        save.addActionListener(e -> {
            Map<String, Object> values = new LinkedHashMap<>();
            try {
                inputs.forEach((column, input) -> values.put(column, input.get()));
            } catch (UserException problem) {
                Ui.showError(this, problem);
                return;
            }
            Ui.run(this, save, () -> {
                if (row == null) {
                    return service.insert(def, values);
                }
                service.update(def, row, values);
                return row.key();
            }, key -> {
                dispose();
                saved.accept(key);
            });
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, Ui.GAP, 0));
        buttons.add(cancel);
        buttons.add(save);

        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setBorder(Ui.padding(16));
        body.add(form, BorderLayout.NORTH);
        body.add(buttons, BorderLayout.SOUTH);
        setContentPane(body);
        getRootPane().setDefaultButton(save);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private JComponent input(FieldDef field, Row row) {
        Object value = row == null ? field.initialValue() : row.value(field);
        switch (field.type) {
            case YES_NO -> {
                JCheckBox box = new JCheckBox("", value == null || (Boolean) value);
                inputs.put(field.column, box::isSelected);
                return box;
            }
            case CHOICE -> {
                return list(field, field.choices().stream().map(c -> new Option<Object>(c, field.type.format(c))).toList(), value);
            }
            case REFERENCE -> {
                return list(field, options.get(field.column), value);
            }
            case LONG_TEXT -> {
                JTextArea area = new JTextArea(field.type.format(value), 5, 30);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                inputs.put(field.column, typed(field, area, value));
                return new JScrollPane(area);
            }
            default -> {
                JTextField text = new JTextField(field.type.format(value), 24);
                inputs.put(field.column, typed(field, text, value));
                return text;
            }
        }
    }

    /** Text that wasn't touched keeps the stored value, for example the seconds the form doesn't show. */
    private static Supplier<Object> typed(FieldDef field, JTextComponent input, Object value) {
        String before = input.getText();
        return () -> value != null && input.getText().equals(before) ? value : field.parse(input.getText());
    }

    private JComboBox<Option<Object>> list(FieldDef field, List<Option<Object>> choices, Object value) {
        Vector<Option<Object>> items = new Vector<>(choices);
        items.add(0, new Option<>(null, field.isRequired() ? "Choose…" : "None"));
        JComboBox<Option<Object>> list = new JComboBox<>(items);
        Ui.noHtml(list.getRenderer());
        for (int i = 0; i < items.size(); i++) {
            if (Objects.equals(items.get(i).id(), value)) {
                list.setSelectedIndex(i);
            }
        }
        inputs.put(field.column, () -> field.checkRequired(list.getItemAt(list.getSelectedIndex()).id()));
        return list;
    }
}
