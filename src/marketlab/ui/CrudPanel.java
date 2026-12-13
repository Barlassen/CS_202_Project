package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import marketlab.crud.CrudService;
import marketlab.crud.FieldDef;
import marketlab.crud.FieldType;
import marketlab.crud.Row;
import marketlab.crud.TableDef;

/** Lists the records of one table, with search, sorting, adding, editing and deleting. */
final class CrudPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient CrudService service;
    private final transient TableDef def;
    private final Rows rows;
    private final JTable table;
    private final transient TableRowSorter<Rows> sorter;
    private final JTextField search = new JTextField(20);
    private final JLabel count = new JLabel();
    private final JButton add = new JButton("Add");
    private final JButton edit = new JButton("Edit");
    private final JButton delete = new JButton("Delete");
    private int requests;
    private transient Consumer<Row> selectionAction = row -> { };
    private transient Runnable changeAction = () -> { };
    private boolean loading;

    CrudPanel(CrudService service, TableDef def) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.def = def;
        setBorder(Ui.padding(Ui.GAP));

        rows = new Rows(def);
        table = new JTable(rows);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        Ui.comfortable(table);
        sorter = new TableRowSorter<>(rows);
        table.setRowSorter(sorter);
        for (int i = 0; i < def.fields.size(); i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(new Cell(def.fields.get(i).type));
        }
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !loading) {
                selectionChanged();
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0) {
                    edit.doClick();
                }
            }
        });

        add.addActionListener(e -> openForm(null));
        edit.addActionListener(e -> {
            Row row = selected();
            if (row != null) {
                openForm(row);
            }
        });
        delete.addActionListener(e -> {
            Row row = selected();
            if (row != null) {
                delete(row);
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filter();
            }
        });

        JLabel searchLabel = new JLabel("Search");
        searchLabel.setLabelFor(search);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEADING, Ui.GAP, 0));
        left.add(searchLabel);
        left.add(search);
        left.add(count);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, Ui.GAP, 0));
        if (!def.isEditOnly()) {
            right.add(delete);
        }
        if (def.canEdit()) {
            right.add(edit);
        }
        if (!def.isEditOnly()) {
            right.add(add);
        }
        JPanel bar = new JPanel(new BorderLayout());
        bar.add(left, BorderLayout.LINE_START);
        bar.add(right, BorderLayout.LINE_END);
        add(bar, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        updateButtons();
    }

    /** Called with the selected record, or with null when nothing is selected. Also after the list was loaded. */
    void onSelect(Consumer<Row> action) {
        selectionAction = action;
    }

    /** Called after a record was added, changed or deleted here. */
    void onChange(Runnable action) {
        changeAction = action;
    }

    private void selectionChanged() {
        updateButtons();
        selectionAction.accept(selected());
    }

    void refresh() {
        Row current = selected();
        refresh(current == null ? null : current.key());
    }

    private void refresh(Map<String, Object> select) {
        int request = ++requests;
        Ui.run(this, null, () -> service.list(def), list -> {
            // An older, slower answer must not replace a newer one.
            if (request == requests) {
                show(list, select);
            }
        });
    }

    private void show(List<Row> list, Map<String, Object> select) {
        loading = true;
        rows.show(list);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key().equals(select)) {
                int row = table.convertRowIndexToView(i);
                if (row >= 0) {
                    table.setRowSelectionInterval(row, row);
                    table.scrollRectToVisible(table.getCellRect(row, 0, true));
                }
            }
        }
        loading = false;
        selectionChanged();
        updateCount();
    }

    private Row selected() {
        int row = table.getSelectedRow();
        return row < 0 ? null : rows.at(table.convertRowIndexToModel(row));
    }

    private void updateButtons() {
        boolean chosen = table.getSelectedRow() >= 0;
        edit.setEnabled(chosen && def.canEdit());
        delete.setEnabled(chosen);
    }

    private void updateCount() {
        int shown = table.getRowCount();
        int all = rows.getRowCount();
        count.setText(shown == all ? all + (all == 1 ? " record" : " records") : shown + " of " + all + " records");
    }

    private void filter() {
        String wanted = simplify(search.getText().strip());
        sorter.setRowFilter(wanted.isEmpty() ? null : new RowFilter<Rows, Integer>() {
            @Override
            public boolean include(Entry<? extends Rows, ? extends Integer> entry) {
                Row row = rows.at(entry.getIdentifier());
                return def.fields.stream().anyMatch(f -> simplify(row.text(f)).contains(wanted));
            }
        });
        updateCount();
    }

    /** Ignores case and accents, so "cankaya" finds "Çankaya" and "istanbul" finds "İstanbul". */
    static String simplify(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('ı', 'i');
    }

    /** A row of null opens an empty form. */
    private void openForm(Row row) {
        RecordDialog.open(this, row == null ? add : edit, service, def, row, key -> {
            // A new record must not stay hidden behind the current search.
            if (row == null) {
                search.setText("");
            }
            refresh(key);
            changeAction.run();
        });
    }

    private void delete(Row row) {
        String record = def.fields.stream().map(row::text).filter(t -> !t.isEmpty()).collect(Collectors.joining(" · "));
        Object[] answers = {"Delete", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this, Ui.wrap("Delete this " + def.recordName + "?\n" + record),
                "Delete " + def.recordName, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, answers, answers[1]);
        if (answer == 0) {
            Ui.run(this, delete, () -> {
                service.delete(def, row);
                return null;
            }, nothing -> {
                refresh(null);
                changeAction.run();
            }, e -> {
                Ui.showError(this, e);
                refresh();
            });
        }
    }

    private static final class Rows extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private final transient TableDef def;
        private transient List<Row> rows = List.of();

        Rows(TableDef def) {
            this.def = def;
        }

        void show(List<Row> list) {
            rows = list;
            fireTableDataChanged();
        }

        Row at(int index) {
            return rows.get(index);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return def.fields.size();
        }

        @Override
        public String getColumnName(int column) {
            return def.fields.get(column).label;
        }

        /** The stored value, so that numbers and dates sort correctly; Cell formats it. */
        @Override
        public Object getValueAt(int row, int column) {
            FieldDef field = def.fields.get(column);
            return field.type == FieldType.REFERENCE ? rows.get(row).text(field) : rows.get(row).value(field);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return switch (def.fields.get(column).type) {
                case INTEGER, MONEY -> Integer.class;
                case DECIMAL -> java.math.BigDecimal.class;
                case DATE -> java.time.LocalDate.class;
                case DATE_TIME -> java.time.LocalDateTime.class;
                case YES_NO -> Boolean.class;
                default -> String.class;
            };
        }
    }

    private static final class Cell extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;
        private final FieldType type;

        Cell(FieldType type) {
            this.type = type;
            setHorizontalAlignment(type.isNumber() ? SwingConstants.TRAILING : SwingConstants.LEADING);
            Ui.noHtml(this);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            String text = type == FieldType.REFERENCE ? (String) value : type.format(value);
            super.getTableCellRendererComponent(table, text, selected, focused, row, column);
            setBorder(Ui.CELL_PADDING);
            return this;
        }
    }
}
