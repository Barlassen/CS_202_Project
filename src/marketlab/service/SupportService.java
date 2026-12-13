package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import marketlab.db.Db;
import marketlab.db.UserException;

/** Customers open tickets and write messages; every staff member can answer. Customers see only their own tickets. */
public final class SupportService {

    public static final int MAX_MESSAGE = 2000;

    /** The tickets t an account may see. Its values are the role and the id of the account. */
    private static final String VISIBLE = "(?::text = 'staff' OR t.customer_id = ?)";

    /** Whether the last message of ticket t came from the customer. */
    static final String WAITS_FOR_STAFF = """
            COALESCE((SELECT m.author_account_id = t.customer_id FROM ticket_messages m WHERE m.ticket_id = t.ticket_id
                      ORDER BY m.sent_at DESC, m.message_id DESC LIMIT 1), TRUE)""";

    private record Locked(int customerId, boolean open) {
    }

    private final Db db;

    public SupportService(Db db) {
        this.db = db;
    }

    /** Open tickets first, then the ones with the newest message. */
    public List<Ticket> tickets(Account account) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Ticket(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getString(3), r.getString(4),
                r.getString(5), r.getBoolean(6), r.getBoolean(7), r.getObject(8, LocalDateTime.class)),
                "SELECT t.ticket_id, t.created_at, a.full_name, t.subject, COALESCE('Order ' || o.order_id || ' (' || o.status || ')', ''),"
                + " t.status = 'open', " + WAITS_FOR_STAFF + """
                , COALESCE((SELECT MAX(m.sent_at) FROM ticket_messages m WHERE m.ticket_id = t.ticket_id), t.created_at) AS last_message
                FROM support_tickets t JOIN accounts a ON a.account_id = t.customer_id LEFT JOIN orders o ON o.order_id = t.order_id
                WHERE\s""" + VISIBLE + " ORDER BY t.status = 'open' DESC, last_message DESC, t.ticket_id DESC",
                account.role().dbValue, account.id()));
    }

    /** Oldest message first. */
    public List<Ticket.Message> messages(Account account, int ticketId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Ticket.Message(r.getObject(1, LocalDateTime.class), r.getString(2), r.getBoolean(3),
                r.getString(4)), """
                SELECT m.sent_at, a.full_name, a.role = 'staff', m.body
                FROM ticket_messages m JOIN support_tickets t USING (ticket_id) JOIN accounts a ON a.account_id = m.author_account_id
                WHERE m.ticket_id = ? AND\s""" + VISIBLE + " ORDER BY m.sent_at, m.message_id", ticketId, account.role().dbValue, account.id()));
    }

    /** The customer's orders a ticket can be about, after the choice of no order. */
    public List<Option<Integer>> orders(int customerId) throws SQLException {
        List<Option<Integer>> options = new ArrayList<>();
        options.add(new Option<>(null, "None"));
        options.addAll(db.read(c -> Rows.list(c, r -> new Option<>(r.getInt(1), r.getString(2)), """
                SELECT order_id, 'Order ' || order_id || ', ' || to_char(placed_at, 'YYYY-MM-DD') || ', ' || status
                FROM orders WHERE customer_id = ? ORDER BY placed_at DESC, order_id DESC""", customerId)));
        return options;
    }

    /** Opens a ticket with its first message and returns its number. orderId may be null. */
    public int open(int customerId, Integer orderId, String subject, String message) throws SQLException {
        String title = Input.text(subject, "Enter a subject.");
        String body = Input.text(message, "Enter a message.", MAX_MESSAGE);
        return db.transaction(c -> {
            // The database also rejects another customer's order; here the customer gets a clear message.
            if (orderId != null && Rows.first(c, r -> r.getInt(1),
                    "SELECT 1 FROM orders WHERE order_id = ? AND customer_id = ?", orderId, customerId) == null) {
                throw new UserException("This order isn't in your account.");
            }
            int id = Rows.first(c, r -> r.getInt(1), """
                    INSERT INTO support_tickets(customer_id, order_id, subject, status) VALUES (?, ?::int, ?, 'open')
                    RETURNING ticket_id""", customerId, orderId, title);
            write(c, id, customerId, body);
            return id;
        });
    }

    public void reply(Account account, int ticketId, String message) throws SQLException {
        String body = Input.text(message, "Enter a message.", MAX_MESSAGE);
        db.transaction(c -> {
            Locked ticket = lock(c, account, ticketId);
            if (!ticket.open()) {
                throw new UserException("This ticket is closed. Reopen it to write a message.");
            }
            write(c, ticketId, account.id(), body);
            if (account.role() == Role.STAFF) {
                notify(c, ticket.customerId(), "Support answered your ticket " + ticketId + ".");
            }
            return null;
        });
    }

    /** Both sides can close a ticket and open it again. */
    public void setOpen(Account account, int ticketId, boolean open) throws SQLException {
        db.transaction(c -> {
            Locked ticket = lock(c, account, ticketId);
            if (ticket.open() == open) {
                throw new UserException("This ticket is already " + (open ? "open." : "closed."));
            }
            Rows.update(c, "UPDATE support_tickets SET status = ? WHERE ticket_id = ?", open ? "open" : "closed", ticketId);
            if (account.role() == Role.STAFF) {
                notify(c, ticket.customerId(), "Support " + (open ? "reopened" : "closed") + " your ticket " + ticketId + ".");
            }
            return null;
        });
    }

    /** The lock keeps a message from reaching a ticket that is being closed. */
    private static Locked lock(Connection c, Account account, int ticketId) throws SQLException {
        Locked ticket = Rows.first(c, r -> new Locked(r.getInt(1), r.getBoolean(2)),
                "SELECT t.customer_id, t.status = 'open' FROM support_tickets t WHERE t.ticket_id = ? AND " + VISIBLE + " FOR UPDATE",
                ticketId, account.role().dbValue, account.id());
        if (ticket == null) {
            throw new UserException("This ticket isn't in your account.");
        }
        return ticket;
    }

    private static void write(Connection c, int ticketId, int authorId, String body) throws SQLException {
        Rows.update(c, "INSERT INTO ticket_messages(ticket_id, author_account_id, body) VALUES (?, ?, ?)", ticketId, authorId, body);
    }

    private static void notify(Connection c, int customerId, String message) throws SQLException {
        Rows.update(c, "INSERT INTO customer_notifications(customer_id, message) VALUES (?, ?)", customerId, message);
    }
}
