package marketlab.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import marketlab.db.Db;

/** Short messages that tell a customer what happened. */
public final class NotificationService {

    public record Notification(int id, LocalDateTime at, String message, boolean read) {
    }

    private final Db db;

    public NotificationService(Db db) {
        this.db = db;
    }

    /** Newest first. */
    public List<Notification> list(int customerId) throws SQLException {
        return db.read(c -> Rows.list(c, r -> new Notification(r.getInt(1), r.getObject(2, LocalDateTime.class), r.getString(3), r.getBoolean(4)), """
                SELECT notification_id, created_at, message, read_at IS NOT NULL FROM customer_notifications
                WHERE customer_id = ? ORDER BY created_at DESC, notification_id DESC""", customerId));
    }

    public void markRead(int customerId, int notificationId) throws SQLException {
        db.transaction(c -> Rows.update(c, """
                UPDATE customer_notifications SET read_at = LOCALTIMESTAMP
                WHERE notification_id = ? AND customer_id = ? AND read_at IS NULL""", notificationId, customerId));
    }

    public void markAllRead(int customerId) throws SQLException {
        db.transaction(c -> Rows.update(c,
                "UPDATE customer_notifications SET read_at = LOCALTIMESTAMP WHERE customer_id = ? AND read_at IS NULL", customerId));
    }

    static void send(Connection c, int customerId, String message) throws SQLException {
        Rows.update(c, "INSERT INTO customer_notifications(customer_id, message) VALUES (?, ?)", customerId, message);
    }
}
