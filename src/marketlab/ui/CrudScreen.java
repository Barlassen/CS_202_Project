package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import javax.swing.JTabbedPane;
import marketlab.crud.CrudService;
import marketlab.crud.TableDef;

/** A form screen: one tab with a list for each table. */
final class CrudScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final JTabbedPane tabs = new JTabbedPane();

    CrudScreen(String title, CrudService service, List<TableDef> tables) {
        super(new BorderLayout(0, Ui.GAP));
        for (TableDef def : tables) {
            tabs.addTab(def.title, new CrudPanel(service, def));
        }
        // Another tab may show names that were changed here, so a tab loads again when it's opened.
        tabs.addChangeListener(e -> refresh());
        add(Ui.title(title), BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        ((CrudPanel) tabs.getSelectedComponent()).refresh();
    }
}
