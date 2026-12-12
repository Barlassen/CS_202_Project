package marketlab.ui;

import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import marketlab.service.Money;

/** A read-only, sortable table in which every row is one object. */
final class Grid<T> extends JTable {
    private static final long serialVersionUID = 1L;

    private record Column<T>(String title, boolean number, Function<T, ?> value) {
    }

    private final transient List<Column<T>> columns = new ArrayList<>();
    private final transient Function<T, Object> key;
    private transient List<T> rows = List.of();
    private transient Consumer<T> selectionAction = row -> { };
    private boolean loading;

    /** The key recognises a row after the list was loaded again, so it stays selected. */
    Grid(Function<T, Object> key) {
        this.key = key;
        setModel(new Model());
        setAutoCreateColumnsFromModel(false);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFillsViewportHeight(true);
        setRowHeight(getFontMetrics(getFont()).getHeight() + 8);
    }

    Grid<T> text(String title, int width, Function<T, String> value) {
        return column(title, width, false, value, Object::toString);
    }

    Grid<T> number(String title, int width, Function<T, ? extends Number> value) {
        return column(title, width, true, value, Object::toString);
    }

    Grid<T> money(String title, int width, Function<T, ? extends Number> cents) {
        return column(title, width, true, cents, amount -> Money.format(((Number) amount).longValue()));
    }

    private Grid<T> column(String title, int width, boolean number, Function<T, ?> value, Function<Object, String> format) {
        columns.add(new Column<>(title, number, value));
        DefaultTableCellRenderer cell = new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void setValue(Object shown) {
                setText(shown == null ? "" : format.apply(shown));
            }
        };
        cell.setHorizontalAlignment(number ? SwingConstants.TRAILING : SwingConstants.LEADING);
        Ui.noHtml(cell);
        TableColumn column = new TableColumn(columns.size() - 1, width, cell, null);
        column.setHeaderValue(title);
        addColumn(column);
        setRowSorter(sorter());
        return this;
    }

    /** Numbers are sorted by value and everything else as text. */
    private TableRowSorter<TableModel> sorter() {
        TableRowSorter<TableModel> sorter = new TableRowSorter<>(getModel());
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).number()) {
                sorter.setComparator(i, Comparator.comparing(value -> new BigDecimal(value.toString())));
            }
        }
        return sorter;
    }

    Grid<T> onDoubleClick(Consumer<T> action) {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && rowAtPoint(e.getPoint()) >= 0 && selected() != null) {
                    action.accept(selected());
                }
            }
        });
        return this;
    }

    /** Called with the selected row, or with null when nothing is selected. */
    Grid<T> onSelect(Consumer<T> action) {
        selectionAction = action;
        getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !loading) {
                action.accept(selected());
            }
        });
        return this;
    }

    void show(List<T> list) {
        T before = selected();
        loading = true;
        rows = list;
        ((AbstractTableModel) getModel()).fireTableDataChanged();
        for (int i = 0; before != null && i < list.size(); i++) {
            if (key.apply(list.get(i)).equals(key.apply(before))) {
                int row = convertRowIndexToView(i);
                setRowSelectionInterval(row, row);
            }
        }
        loading = false;
        selectionAction.accept(selected());
    }

    T selected() {
        int row = getSelectedRow();
        return row < 0 ? null : rows.get(convertRowIndexToModel(row));
    }

    private final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.size();
        }

        @Override
        public String getColumnName(int column) {
            return columns.get(column).title();
        }

        @Override
        public Object getValueAt(int row, int column) {
            return columns.get(column).value().apply(rows.get(row));
        }
    }
}
