package marketlab.ui;

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JTabbedPane;
import marketlab.crud.CrudService;
import marketlab.crud.Section;

/** A form screen: one tab for each section. */
final class CrudScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final JTabbedPane tabs = new JTabbedPane();
    /** How each tab loads its data, in the order of the tabs. */
    private final transient List<Runnable> loading = new ArrayList<>();

    CrudScreen(String title, CrudService service, List<Section> sections) {
        super(new BorderLayout(0, Ui.GAP));
        for (Section section : sections) {
            if (section.details() == null) {
                CrudPanel panel = new CrudPanel(service, section.table());
                tabs.addTab(section.table().title, panel);
                loading.add(panel::refresh);
            } else {
                MasterDetailPanel panel = new MasterDetailPanel(service, section);
                tabs.addTab(section.table().title, panel);
                loading.add(panel::refresh);
            }
        }
        // Another tab may show names that were changed here, so a tab loads again when it's opened.
        tabs.addChangeListener(e -> refresh());
        add(Ui.title(title), BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    @Override
    void refresh() {
        loading.get(tabs.getSelectedIndex()).run();
    }
}
