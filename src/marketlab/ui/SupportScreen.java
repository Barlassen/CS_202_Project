package marketlab.ui;

import java.awt.BorderLayout;
import java.awt.KeyboardFocusManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;
import marketlab.service.Account;
import marketlab.service.Option;
import marketlab.service.Role;
import marketlab.service.SupportService;
import marketlab.service.Ticket;

/** Support tickets and their messages. Customers see their own tickets, staff see all of them. */
final class SupportScreen extends Screen {
    private static final long serialVersionUID = 1L;

    private final transient SupportService service;
    private final transient Account account;
    private final Grid<Ticket> tickets = new Grid<>(Ticket::id);
    private final JTextArea conversation = Ui.text("");
    private final JTextArea reply = typing(3);
    private final JLabel replyLabel = new JLabel("Your message");
    private final JButton openOrClose = new JButton("Close ticket");
    private final JButton send = new JButton("Send message");
    /** What was typed but not sent, by ticket, so that a message can't end up in another ticket. */
    private final transient Map<Integer, String> drafts = new HashMap<>();
    private Integer shownTicket;

    SupportScreen(SupportService service, Account account) {
        super(new BorderLayout(0, Ui.GAP));
        this.service = service;
        this.account = account;
        boolean staff = account.role() == Role.STAFF;

        tickets.number("Ticket", 55, Ticket::id);
        if (staff) {
            tickets.text("Customer", 130, Ticket::customer);
        }
        tickets.text("Subject", 280, Ticket::subject).text("About", 130, Ticket::order)
                .text("Status", 140, Ticket::status).text("Last message", 125, t -> Ui.dateTime(t.lastMessageAt()));
        tickets.onSelect(this::showTicket);
        openOrClose.addActionListener(e -> openOrClose(tickets.selected()));
        send.addActionListener(e -> send(tickets.selected()));
        replyLabel.setLabelFor(reply);

        conversation.setBorder(Ui.padding(Ui.GAP));
        JScrollPane messages = new JScrollPane(conversation);
        messages.setBorder(BorderFactory.createEmptyBorder());
        JPanel writing = new JPanel(new BorderLayout(0, 4));
        writing.add(replyLabel, BorderLayout.NORTH);
        writing.add(new JScrollPane(reply), BorderLayout.CENTER);
        JPanel lower = new JPanel(new BorderLayout(0, Ui.GAP));
        lower.add(messages, BorderLayout.CENTER);
        lower.add(writing, BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(tickets), lower);
        split.setResizeWeight(0.4);
        split.setDividerLocation(200);
        split.setBorder(BorderFactory.createEmptyBorder());

        add(Ui.title("Support"), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        if (staff) {
            add(Ui.buttons(openOrClose, send), BorderLayout.SOUTH);
        } else {
            JButton newTicket = new JButton("New ticket");
            newTicket.addActionListener(e -> newTicket(newTicket));
            add(Ui.buttons(newTicket, openOrClose, send), BorderLayout.SOUTH);
        }
        showTicket(null);
    }

    /** A field for several lines, in which Tab moves to the next field like in the other fields. */
    private static JTextArea typing(int rows) {
        JTextArea area = new JTextArea(rows, 36);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(UIManager.getFont("TextField.font"));
        area.setMargin(UIManager.getInsets("TextField.margin"));
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        return area;
    }

    @Override
    void refresh() {
        Ui.run(this, null, () -> service.tickets(account), tickets::show);
    }

    private void showTicket(Ticket chosen) {
        Integer id = chosen == null ? null : chosen.id();
        if (!Objects.equals(id, shownTicket)) {
            drafts.put(shownTicket, reply.getText());
            reply.setText(drafts.getOrDefault(id, ""));
            shownTicket = id;
            conversation.setText(chosen == null ? "Select a ticket to read its messages." : "");
        }
        boolean open = chosen != null && chosen.open();
        reply.setEnabled(open);
        replyLabel.setEnabled(open);
        send.setEnabled(open);
        openOrClose.setEnabled(chosen != null);
        openOrClose.setText(chosen == null || open ? "Close ticket" : "Reopen ticket");
        if (chosen != null) {
            Ui.run(this, null, () -> service.messages(account, chosen.id()), messages -> {
                if (id.equals(shownTicket)) {
                    conversation.setText(text(messages));
                    conversation.setCaretPosition(conversation.getDocument().getLength());
                }
            });
        }
    }

    private static String text(List<Ticket.Message> messages) {
        return messages.isEmpty() ? "No messages." : messages.stream()
                .map(m -> m.author() + (m.fromStaff() ? " (support)" : "") + " · " + Ui.dateTime(m.at()) + "\n" + m.body())
                .collect(Collectors.joining("\n\n"));
    }

    private void send(Ticket ticket) {
        String message = reply.getText();
        Ui.run(this, send, () -> {
            service.reply(account, ticket.id(), message);
            return null;
        }, nothing -> {
            drafts.remove(ticket.id());
            if (ticket.id() == shownTicket) {
                reply.setText("");
            }
            refresh();
        }, this::failed);
    }

    private void openOrClose(Ticket ticket) {
        Ui.run(this, openOrClose, () -> {
            service.setOpen(account, ticket.id(), !ticket.open());
            return null;
        }, nothing -> refresh(), this::failed);
    }

    /** The other side may have closed the ticket in the meantime. */
    private void failed(Throwable error) {
        Ui.showError(this, error);
        refresh();
    }

    private void newTicket(JButton button) {
        Ui.run(this, button, () -> service.orders(account.id()), orders -> {
            JTextField subject = new JTextField(36);
            JComboBox<Option<Integer>> order = Ui.combo(orders);
            JTextArea message = typing(6);
            Ui.Form form = new Ui.Form();
            form.add("Subject", subject).add("Order", order);
            JLabel label = new JLabel("Message");
            label.setLabelFor(message);
            form.add(label, new JScrollPane(message));
            ActionDialog.open(this, "New ticket", form, "Open ticket", () -> {
                String title = subject.getText();
                Integer orderId = Ui.chosen(order);
                String body = message.getText();
                return () -> service.open(account.id(), orderId, title, body);
            }, id -> { });
            refresh();
        });
    }
}
