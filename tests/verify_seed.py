"""Install the schema and seed.sql in an isolated schema and check that the sample data is consistent."""
from pathlib import Path
from uuid import uuid4

import psycopg
from psycopg import sql

from verify_postgres import DDL, connect

SEED = Path(__file__).resolve().parents[1] / "seed.sql"

# Each query returns the rows that break a rule, so every result must be empty.
RULES = {
    "a batch equals the sum of its movements": """
        SELECT b.batch_id FROM stock_batches b LEFT JOIN stock_movements m USING (batch_id)
        GROUP BY b.batch_id HAVING b.quantity <> COALESCE(SUM(m.quantity_delta), 0)""",
    "available stock equals the sum of its batches": """
        SELECT p.* FROM stock_positions p LEFT JOIN stock_batches b USING (seller_id, variant_id, warehouse_id)
        GROUP BY p.seller_id, p.variant_id, p.warehouse_id
        HAVING p.available_qty <> COALESCE(SUM(b.quantity), 0)""",
    "movements of an order line equal its reservations in each warehouse": """
        WITH moved AS (
          SELECT m.reason, b.seller_id, b.variant_id, b.warehouse_id, -SUM(m.quantity_delta) AS quantity
          FROM stock_movements m JOIN stock_batches b USING (batch_id)
          WHERE m.reason ~ '^order [0-9]+ line [0-9]+$' GROUP BY 1, 2, 3, 4),
        reserved AS (
          SELECT format('order %s line %s', order_id, line_no) AS reason, seller_id, variant_id, warehouse_id, quantity
          FROM stock_reservations)
        SELECT * FROM moved m FULL JOIN reserved r USING (reason, seller_id, variant_id, warehouse_id)
        WHERE m.quantity IS DISTINCT FROM r.quantity
          AND NOT EXISTS (SELECT 1 FROM stock_movements c WHERE c.reason = m.reason || ' cancelled'
                          AND c.quantity_delta = m.quantity)""",
    "the payment is the total minus loyalty, coupon and gift card": """
        WITH loyalty AS (
          SELECT o.order_id, o.total_cents, COALESCE(t.discount_percent, 0) AS pct
          FROM orders o JOIN customers c ON c.account_id = o.customer_id LEFT JOIN loyalty_tiers t USING (tier_id)),
        coupon AS (
          SELECT r.order_id, SUM(ol.quantity * ol.unit_price_cents) AS seller_total, p.discount_percent AS pct
          FROM coupon_redemptions r JOIN coupons k USING (coupon_id) JOIN promotions p USING (promotion_id)
          JOIN order_lines ol USING (order_id) JOIN listings l USING (listing_id)
          WHERE l.seller_id = p.seller_id GROUP BY r.order_id, r.coupon_id, p.discount_percent),
        gift AS (SELECT order_id, SUM(amount_cents) AS cents FROM gift_card_uses GROUP BY order_id)
        SELECT pay.order_id, pay.amount_cents FROM payments pay JOIN loyalty l USING (order_id)
        LEFT JOIN coupon c USING (order_id) LEFT JOIN gift g USING (order_id)
        WHERE pay.amount_cents <> l.total_cents - floor(l.total_cents * l.pct / 100.0)
          - COALESCE(floor(c.seller_total * (100 - l.pct) / 100.0 * c.pct / 100.0), 0)
          - COALESCE(g.cents, 0)""",
    "a coupon is redeemed within its limit and promotion period": """
        SELECT k.code FROM coupons k JOIN promotions p USING (promotion_id) JOIN coupon_redemptions r USING (coupon_id)
        GROUP BY k.coupon_id, p.promotion_id
        HAVING COUNT(*) > k.max_uses OR MIN(r.redeemed_at) < p.starts_at OR MAX(r.redeemed_at) > p.ends_at""",
    "a gift card balance is its value minus its uses": """
        SELECT g.code FROM gift_cards g LEFT JOIN gift_card_uses u USING (gift_card_id)
        GROUP BY g.gift_card_id HAVING g.balance_cents <> g.initial_cents - COALESCE(SUM(u.amount_cents), 0)""",
    "returns belong to delivered orders": """
        SELECT r.return_id FROM return_requests r JOIN orders o USING (order_id) WHERE o.status <> 'delivered'""",
    "refunds are for approved returns and stay within the payment": """
        SELECT t.payment_id FROM payment_transactions t JOIN payments p USING (payment_id)
        LEFT JOIN return_requests r ON r.return_id = t.return_id WHERE t.kind = 'refund'
        GROUP BY t.payment_id, p.amount_cents
        HAVING SUM(t.amount_cents) > p.amount_cents OR bool_or(r.status <> 'approved')""",
    "the last status event matches the order": """
        SELECT o.order_id FROM orders o WHERE o.status IS DISTINCT FROM (
          SELECT e.status FROM order_status_events e WHERE e.order_id = o.order_id ORDER BY e.event_at DESC LIMIT 1)""",
    "a purchase order line is not over-received": """
        SELECT purchase_order_id, line_no FROM purchase_order_lines l JOIN goods_receipt_lines r
        USING (purchase_order_id, line_no) GROUP BY purchase_order_id, line_no, l.quantity
        HAVING SUM(r.received_qty) > l.quantity""",
    "couriers deliver in the city of the shipping address": """
        SELECT a.attempt_id FROM delivery_attempts a JOIN shipments s USING (shipment_id) JOIN packages p USING (package_id)
        JOIN fulfillments f USING (fulfillment_id) JOIN orders o USING (order_id)
        JOIN addresses d ON d.address_id = o.shipping_address_id
        WHERE NOT EXISTS (SELECT 1 FROM courier_zones z JOIN delivery_zones dz USING (delivery_zone_id)
                          WHERE z.courier_id = a.courier_id AND dz.city_id = d.city_id)""",
    "every account has its subtype row": """
        SELECT a.account_id FROM accounts a WHERE NOT EXISTS (
          SELECT 1 FROM customers WHERE account_id = a.account_id UNION ALL
          SELECT 1 FROM staff WHERE account_id = a.account_id UNION ALL
          SELECT 1 FROM couriers WHERE account_id = a.account_id)""",
}


def check(conn):
    tables = [r[0] for r in conn.execute(
        "SELECT tablename FROM pg_tables WHERE schemaname = current_schema() ORDER BY 1")]
    empty = [t for t in tables
             if not conn.execute(sql.SQL("SELECT EXISTS (SELECT 1 FROM {})").format(sql.Identifier(t))).fetchone()[0]]
    if len(tables) != 79 or empty:
        raise AssertionError(f"{len(tables)} tables, empty: {empty}")
    print("PASS: all 79 tables have rows")

    for name, query in RULES.items():
        broken = conn.execute(query).fetchall()
        if broken:
            raise AssertionError(f"{name}: {broken}")
        print(f"PASS: {name}")

    identities = conn.execute("""SELECT table_name, column_name FROM information_schema.columns
        WHERE table_schema = current_schema() AND is_identity = 'YES'""").fetchall()
    for table, column in identities:
        next_id = conn.execute("SELECT nextval(pg_get_serial_sequence(%s, %s))", (table, column)).fetchone()[0]
        highest = conn.execute(sql.SQL("SELECT MAX({}) FROM {}").format(
            sql.Identifier(column), sql.Identifier(table))).fetchone()[0]
        if next_id != highest + 1:
            raise AssertionError(f"{table}: next id {next_id}, highest {highest}")
    print(f"PASS: {len(identities)} identity counters continue after the sample rows")

    name = conn.execute("SELECT full_name FROM accounts WHERE account_id = 1").fetchone()[0]
    if name != "Deniz Yılmaz":
        raise AssertionError(f"Encoding problem: {name!r}")
    print("PASS: Turkish characters")


def main():
    schema = "marketlab_seed_" + uuid4().hex
    with psycopg.connect(autocommit=True, connect_timeout=5) as admin:
        admin.execute(sql.SQL("CREATE SCHEMA {}").format(sql.Identifier(schema)))
        try:
            with connect(schema) as conn:
                # Twice: "Set up database" in the application can be used again.
                for _ in range(2):
                    conn.execute(DDL.read_text(encoding="utf-8-sig"))
                    conn.execute(SEED.read_text(encoding="utf-8"))
                check(conn)
        finally:
            admin.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(schema)))


if __name__ == "__main__":
    main()
