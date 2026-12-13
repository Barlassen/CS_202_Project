package marketlab.service;

import java.time.LocalDateTime;

/** A help request of a customer. The order is empty when the ticket isn't about one. */
public record Ticket(int id, LocalDateTime createdAt, String customer, String subject, String order, boolean open,
                     boolean waitsForStaff, LocalDateTime lastMessageAt) {

    public record Message(LocalDateTime at, String author, boolean fromStaff, String body) {
    }

    public String status() {
        return !open ? "Closed" : waitsForStaff ? "Waiting for support" : "Waiting for customer";
    }
}
