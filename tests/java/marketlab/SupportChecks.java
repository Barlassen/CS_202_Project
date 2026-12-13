package marketlab;

import static marketlab.Checks.check;
import static marketlab.Checks.count;
import static marketlab.Checks.message;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import marketlab.db.Db;
import marketlab.service.Account;
import marketlab.service.AccountService;
import marketlab.service.SupportService;
import marketlab.service.Ticket;

/** Support tickets and their messages. Starts with fresh sample data. */
final class SupportChecks {

    static void run(Db db) throws Exception {
        new marketlab.db.Installer(db, java.nio.file.Path.of("")).install();
        SupportService support = new SupportService(db);
        AccountService accounts = new AccountService(db);
        List<Account> all = accounts.all();
        Account deniz = all.get(0);
        Account mert = all.get(2);
        Account courier = all.get(3);
        Account selin = all.get(4);
        Account can = all.get(5);

        check(ids(support, mert).equals(List.of(1, 2)), "staff see every ticket, open ones first");
        check(ids(support, deniz).equals(List.of(1)) && ids(support, can).equals(List.of(2)) && ids(support, selin).isEmpty() && ids(support, courier).isEmpty(),
                "customers see only their own tickets");
        Ticket first = support.tickets(mert).get(0);
        check(first.order().equals("Order 4 (shipped)") && first.status().equals("Waiting for support") && toAnswer(accounts, mert).equals("1"),
                "an open ticket that waits for support");
        check(support.messages(can, 2).size() == 2 && support.messages(can, 2).get(1).fromStaff(), "the conversation, oldest message first");
        check(support.messages(deniz, 2).isEmpty(), "another customer's messages can't be read");

        check(support.orders(deniz.id()).stream().map(o -> o.id()).filter(Objects::nonNull).sorted().toList().equals(List.of(1, 4, 7))
                && support.orders(deniz.id()).get(0).id() == null, "a ticket can be about an own order or none");
        message(() -> support.open(deniz.id(), 2, "Not my order", "Hello"), "This order isn't in your account.");
        message(() -> support.open(deniz.id(), null, " ", "Hello"), "Enter a subject.");
        message(() -> support.open(deniz.id(), null, "Hello", "\n "), "Enter a message.");
        message(() -> support.open(deniz.id(), null, "x".repeat(201), "Hello"), "Use at most 200 characters.");
        message(() -> support.open(deniz.id(), null, "Hello", "x".repeat(2001)), "Use at most 2000 characters.");
        check(count(db, "support_tickets") == 2 && count(db, "ticket_messages") == 3, "a rejected ticket leaves no trace");

        int general = support.open(selin.id(), null, "Do you ship abroad?", "I'm moving to Berlin.\nCan I still order?");
        int about = support.open(selin.id(), 5, "Opening hours", "When can I collect it?");
        check(ids(support, selin).equals(List.of(about, general)) && support.tickets(selin).get(1).order().isEmpty()
                && support.messages(selin, general).get(0).body().contains("\n"), "new tickets with and without an order");
        check(toAnswer(accounts, mert).equals("3"), "they wait for an answer");

        support.reply(mert, general, "Not yet, sorry.");
        check(support.tickets(selin).stream().filter(t -> t.id() == general).findFirst().orElseThrow().status().equals("Waiting for customer")
                && toAnswer(accounts, mert).equals("2"), "after an answer it's the customer's turn");
        check(count(db, "customer_notifications WHERE customer_id = 5 AND message = 'Support answered your ticket " + general + ".'") == 1, "the customer is told");
        support.reply(selin, general, "Thanks!");
        check(count(db, "customer_notifications WHERE message LIKE '%ticket " + general + ".'") == 1, "customers aren't told about their own messages");
        message(() -> support.reply(deniz, general, "Me too"), "This ticket isn't in your account.");
        message(() -> support.setOpen(deniz, general, false), "This ticket isn't in your account.");
        message(() -> support.reply(courier, general, "Hello"), "This ticket isn't in your account.");
        message(() -> support.reply(mert, 999, "Hello"), "This ticket isn't in your account.");

        support.setOpen(selin, general, false);
        message(() -> support.reply(mert, general, "One more thing"), "This ticket is closed. Reopen it to write a message.");
        message(() -> support.setOpen(mert, general, false), "This ticket is already closed.");
        support.setOpen(mert, general, true);
        support.reply(selin, general, "One more question");
        check(support.messages(mert, general).size() == 4, "a ticket can be opened again");

        int closed = 0;
        for (int round = 0; round < 8; round++) {
            int id = support.open(selin.id(), null, "Round " + round, "Hello");
            List<String> answers = ShippingChecks.together(() -> {
                support.setOpen(selin, id, false);
                return "";
            }, () -> {
                support.reply(mert, id, "Hello");
                return "";
            }, () -> {
                support.setOpen(mert, id, false);
                return "";
            });
            boolean answered = answers.get(1).equals("done");
            closed += answered ? 0 : 1;
            if (answers.stream().filter("done"::equals).count() != (answered ? 2 : 1) || count(db, "ticket_messages WHERE ticket_id = " + id) != (answered ? 2 : 1)) {
                throw new AssertionError(answers);
            }
        }
        check(true, "closing twice and answering at once: closed once, and no message reaches a closed ticket (" + closed + " of 8 refused)");
    }

    private static List<Integer> ids(SupportService support, Account account) throws SQLException {
        return support.tickets(account).stream().map(Ticket::id).toList();
    }

    private static String toAnswer(AccountService accounts, Account staff) throws SQLException {
        return accounts.summary(staff).get("Tickets to answer");
    }
}
