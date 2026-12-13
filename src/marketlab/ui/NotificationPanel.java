package marketlab.ui;

import java.awt.BorderLayout;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.IntConsumer;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import marketlab.service.Account;
import marketlab.service.NotificationService;
import marketlab.service.NotificationService.Notification;

/** The notifications of a customer. */
final class NotificationPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient NotificationService service;
    private final transient Account account;
    private final transient IntConsumer unreadChanged;
    private final Grid<Notification> notifications = new Grid<>(Notification::id)
            .text("Date", 130, n -> Ui.dateTime(n.at()))
            .text("Status", 70, n -> n.read() ? "Read" : "New")
            .text("Message", 600, Notification::message);
    private final JButton read = new JButton("Mark as read");
    private final JButton allRead = new JButton("Mark all as read");

    /** Reports the number of unread notifications every time the list was loaded. */
    NotificationPanel(NotificationService service, Account account, IntConsumer unreadChanged) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;
        this.unreadChanged = unreadChanged;
        setBorder(Ui.padding(Ui.GAP));
        notifications.onSelect(n -> read.setEnabled(n != null && !n.read()));
        read.addActionListener(e -> {
            int id = notifications.selected().id();
            change(read, () -> {
                service.markRead(account.id(), id);
                return null;
            });
        });
        allRead.addActionListener(e -> change(allRead, () -> {
            service.markAllRead(account.id());
            return null;
        }));
        add(new JScrollPane(notifications), BorderLayout.CENTER);
        add(Ui.buttons(read, allRead), BorderLayout.SOUTH);
    }

    void refresh() {
        Ui.run(this, null, () -> service.list(account.id()), this::show);
    }

    private void change(JButton button, Callable<Void> work) {
        Ui.run(this, button, work, nothing -> refresh());
    }

    private void show(List<Notification> list) {
        notifications.show(list);
        int unread = (int) list.stream().filter(n -> !n.read()).count();
        allRead.setEnabled(unread > 0);
        unreadChanged.accept(unread);
    }
}
