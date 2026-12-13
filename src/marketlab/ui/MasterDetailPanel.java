package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import marketlab.crud.CrudService;
import marketlab.crud.Row;
import marketlab.crud.Section;
import marketlab.crud.TableDef;

/** The records of one table, and below them everything that belongs to the selected record. */
final class MasterDetailPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient CrudService service;
    private final transient Section section;
    private final CrudPanel master;
    private final JPanel lower = new JPanel(new BorderLayout());
    private JTabbedPane details;
    private Object shown;
    private int tab;

    MasterDetailPanel(CrudService service, Section section) {
        super(new BorderLayout());
        this.service = service;
        this.section = section;
        master = new CrudPanel(service, section.table());
        master.onSelect(this::show);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, master, lower);
        split.setResizeWeight(0.5);
        split.setDividerLocation(270);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);
        show(null);
    }

    void refresh() {
        master.refresh();
    }

    private void show(Row row) {
        Object id = row == null ? null : row.key().values().iterator().next();
        if (id != null && id.equals(shown)) {
            refreshDetail();
            return;
        }
        shown = id;
        lower.removeAll();
        if (id == null) {
            JLabel hint = new JLabel("Select a " + section.table().recordName + " to see what belongs to it.");
            hint.setBorder(Ui.padding(Ui.GAP));
            lower.add(hint, BorderLayout.NORTH);
        } else {
            lower.add(details((Integer) id), BorderLayout.CENTER);
            refreshDetail();
        }
        lower.revalidate();
        lower.repaint();
    }

    private JTabbedPane details(int id) {
        List<TableDef> tables = section.details().apply(id);
        details = new JTabbedPane();
        for (TableDef def : tables) {
            CrudPanel panel = new CrudPanel(service, def);
            // The record above can show something that is calculated from its details.
            panel.onChange(master::refresh);
            details.addTab(def.title, panel);
        }
        // The next record opens on the same tab.
        details.setSelectedIndex(tab);
        details.addChangeListener(e -> {
            tab = details.getSelectedIndex();
            refreshDetail();
        });
        return details;
    }

    private void refreshDetail() {
        ((CrudPanel) details.getSelectedComponent()).refresh();
    }
}
