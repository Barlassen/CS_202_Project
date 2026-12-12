from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from time import monotonic, sleep
from uuid import uuid4

import psycopg
from psycopg import sql


DDL = Path(__file__).resolve().parents[1] / "marketlab_postgres.sql"

FIXTURE = """
INSERT INTO accounts(account_id,email,full_name,role)
VALUES (1,'buyer@example.test','Buyer','customer'), (2,'owner@example.test','Owner','staff'),
       (3,'race@example.test','Race','customer');
INSERT INTO customers(account_id) VALUES(1);
INSERT INTO departments(department_id,name) VALUES(1,'Operations');
INSERT INTO staff(account_id,title,department_id) VALUES(2,'Manager',1);
INSERT INTO countries VALUES('TR','Türkiye');
INSERT INTO cities(city_id,country_code,name) VALUES(1,'TR','Istanbul');
INSERT INTO addresses(address_id,account_id,city_id,label,street,postal_code)
VALUES(1,1,1,'Home','Street','34000');
INSERT INTO orders(order_id,customer_id,address_id,shipping_address_id,status,total_cents)
VALUES(1,1,1,1,'delivered',500), (2,1,1,1,'placed',100);
INSERT INTO commission_plans(plan_id,name,rate_percent) VALUES(1,'Standard',2);
INSERT INTO seller_organizations(seller_id,name,owner_account_id,plan_id)
VALUES(1,'Seller A',2,1), (2,'Seller B',2,1);
INSERT INTO categories(category_id,name) VALUES(1,'Books');
INSERT INTO brands(brand_id,name) VALUES(1,'Publisher');
INSERT INTO products(product_id,category_id,brand_id,name,description) VALUES(1,1,1,'Book','Book');
INSERT INTO variants(variant_id,product_id,sku,variant_name) VALUES(1,1,'A','Paper'),(2,1,'B','Hardback');
INSERT INTO listings(listing_id,seller_id,variant_id,price_cents) VALUES(1,1,1,100);
INSERT INTO warehouses(warehouse_id,name,city_id) VALUES(1,'First',1),(2,'Second',1),(3,'Empty',1);
INSERT INTO stock_positions VALUES(1,1,1,10,0),(1,1,2,10,0),(1,1,3,0,0),(2,1,1,10,0),(1,2,1,10,0);
INSERT INTO order_lines VALUES(1,1,1,5,100),(2,1,1,1,100);
INSERT INTO stock_reservations VALUES(1,1,1,1,1,3),(1,1,1,1,2,2),(2,1,1,1,1,1);
INSERT INTO fulfillments(fulfillment_id,order_id,seller_id,warehouse_id) VALUES(1,1,1,1),(2,1,1,1);
INSERT INTO return_requests(return_id,order_id,reason,status) VALUES(1,1,'One','requested'),(2,1,'Two','requested');
INSERT INTO return_lines VALUES(1,1,1,1),(2,1,1,1);
"""


def connect(schema):
    conn = psycopg.connect(autocommit=True, connect_timeout=5)
    conn.execute(sql.SQL("SET search_path TO {}").format(sql.Identifier(schema)))
    conn.execute("SET statement_timeout TO '15s'")
    return conn


def reject(conn, statement, state):
    try:
        with conn.transaction():
            conn.execute(statement)
    except psycopg.Error as error:
        if error.sqlstate == state:
            return
        raise
    raise AssertionError(f"Expected {state} for {statement}")


def race(observer, schema, first, second, state, isolation="READ COMMITTED"):
    with connect(schema) as a, connect(schema) as b, ThreadPoolExecutor(1) as pool:
        a.execute("BEGIN ISOLATION LEVEL " + isolation)
        b.execute("BEGIN ISOLATION LEVEL " + isolation)
        b.execute("SELECT count(*) FROM orders")
        a.execute(first)
        a.execute("SET CONSTRAINTS ALL IMMEDIATE")

        def compete():
            try:
                b.execute(second)
                b.execute("COMMIT")
            except psycopg.Error as error:
                b.execute("ROLLBACK")
                return error.sqlstate
            return "committed"

        pending = pool.submit(compete)
        try:
            deadline = monotonic() + 10
            while monotonic() < deadline:
                blocked = observer.execute(
                    "SELECT %s = ANY(pg_blocking_pids(%s))", (a.info.backend_pid, b.info.backend_pid)
                ).fetchone()[0]
                if blocked:
                    break
                if pending.done():
                    raise AssertionError(f"Second transaction finished early: {pending.result()}")
                sleep(0.025)
            else:
                raise AssertionError("Second transaction never waited for the first")
        finally:
            a.execute("COMMIT")
        result = pending.result()
        if result != state:
            raise AssertionError(f"Expected {state}, got {result}")


def available(conn, warehouse):
    return conn.execute("SELECT available_qty FROM stock_positions WHERE (seller_id,variant_id,warehouse_id)=(1,1,%s)",
                        (warehouse,)).fetchone()[0]


def order(order_id, quantity, total, warehouse=1):
    return f"""
        INSERT INTO orders(order_id,customer_id,address_id,shipping_address_id,status,total_cents)
        VALUES({order_id},1,1,1,'placed',{total});
        INSERT INTO order_lines VALUES({order_id},1,1,{quantity},100);
        INSERT INTO stock_reservations VALUES({order_id},1,1,1,{warehouse},{quantity});
    """


def expect_stock(conn, first, second):
    found = available(conn, 1), available(conn, 2)
    if found != (first, second):
        raise AssertionError(f"Expected available stock {(first, second)}, got {found}")


def check_stock(conn, schema):
    # The fixture reserves 3 + 1 of 10 in warehouse 1 and 2 of 10 in warehouse 2.
    expect_stock(conn, 6, 8)
    reject(conn, "UPDATE stock_reservations SET warehouse_id=3 WHERE order_id=2", "23514")
    reject(conn, order(10, 7, 700), "23514")
    reject(conn, order(10, 4, 400) + order(11, 4, 400), "23514")
    expect_stock(conn, 6, 8)
    with conn.transaction():
        conn.execute(order(10, 6, 600))
    expect_stock(conn, 0, 8)
    with conn.transaction():
        conn.execute("UPDATE stock_reservations SET warehouse_id=2 WHERE order_id=10")
    expect_stock(conn, 6, 2)
    reject(conn, "UPDATE orders SET status='cancelled' WHERE order_id=10", "23514")
    with conn.transaction():
        conn.execute("UPDATE orders SET status='cancelled' WHERE order_id=10")
        conn.execute("DELETE FROM stock_reservations WHERE order_id=10")
    expect_stock(conn, 6, 8)
    reject(conn, "UPDATE orders SET status='placed' WHERE order_id=10", "23514")
    with conn.transaction():
        conn.execute("CREATE TEMP TABLE saved AS SELECT * FROM stock_reservations")
        conn.execute("TRUNCATE stock_reservations")
        expect_stock(conn, 10, 10)
        conn.execute("INSERT INTO stock_reservations SELECT * FROM saved")
        conn.execute("DROP TABLE saved")
    expect_stock(conn, 6, 8)
    # Two different orders compete for the same 6 units.
    race(conn, schema, order(20, 4, 400), order(21, 4, 400), "23514")
    race(conn, schema, order(22, 1, 100), order(23, 1, 100), "40001", "REPEATABLE READ")
    expect_stock(conn, 1, 8)
    print("PASS: reservations of all orders stay within stock, also with concurrent orders")


def check_totals(conn, schema):
    reject(conn, "UPDATE orders SET total_cents=1 WHERE order_id=1", "23514")
    reject(conn, "UPDATE order_lines SET unit_price_cents=90 WHERE order_id=1", "23514")
    reject(conn, order(30, 2, 199, 2), "23514")
    reject(conn, "INSERT INTO orders(order_id,customer_id,address_id,shipping_address_id,status,total_cents) "
                 "VALUES(30,1,1,1,'placed',100)", "23514")
    with conn.transaction():
        conn.execute("UPDATE order_lines SET unit_price_cents=90 WHERE order_id=1")
        conn.execute("UPDATE orders SET total_cents=450 WHERE order_id=1")
    race(conn, schema, "UPDATE orders SET total_cents=450 WHERE order_id=1",
         "UPDATE order_lines SET unit_price_cents=100 WHERE order_id=1", "23514")
    print("PASS: order totals equal their lines")


def check_rules(conn, schema):
    reject(conn, "UPDATE stock_reservations SET seller_id=2 WHERE order_id=1 AND warehouse_id=1", "23503")
    reject(conn, "UPDATE stock_reservations SET variant_id=2 WHERE order_id=1 AND warehouse_id=1", "23503")
    reject(conn, "DELETE FROM stock_reservations WHERE order_id=1 AND warehouse_id=2", "23514")
    reject(conn, "UPDATE stock_reservations SET quantity=4 WHERE order_id=1 AND warehouse_id=1", "23514")
    reject(conn, "INSERT INTO fulfillment_lines VALUES(1,1,1,4)", "23514")
    reject(conn, "UPDATE return_lines SET quantity=5 WHERE return_id=1", "23514")
    reject(conn, "TRUNCATE stock_reservations", "23514")
    race(conn, schema, "INSERT INTO customers(account_id) VALUES(3)",
         "UPDATE accounts SET role='staff' WHERE account_id=3", "23503")
    conn.execute("DELETE FROM customers WHERE account_id=3")
    race(conn, schema, "UPDATE accounts SET role='staff' WHERE account_id=3",
         "INSERT INTO customers(account_id) VALUES(3)", "23503")
    for isolation, expected in (("READ COMMITTED", "23514"), ("REPEATABLE READ", "40001")):
        race(conn, schema, "INSERT INTO fulfillment_lines VALUES(1,1,1,2)",
             "INSERT INTO fulfillment_lines VALUES(2,1,1,2)", expected, isolation)
        conn.execute("DELETE FROM fulfillment_lines WHERE fulfillment_id=1")
        race(conn, schema, "UPDATE return_lines SET quantity=3 WHERE return_id=1",
             "UPDATE return_lines SET quantity=3 WHERE return_id=2", expected, isolation)
        conn.execute("UPDATE return_lines SET quantity=1 WHERE return_id=1")
    print("PASS: allocation, shipment, return and concurrent writes")


def both(conn, schema, first, second, undo):
    """Two connections compete; the second one must be rejected at both isolation levels."""
    for isolation, expected in (("READ COMMITTED", "23514"), ("REPEATABLE READ", "40001")):
        race(conn, schema, first, second, expected, isolation)
        conn.execute(undo)


def refund(return_id, amount):
    return f"""INSERT INTO payment_transactions(payment_id,order_id,return_id,kind,status,amount_cents)
               VALUES(1,1,{return_id},'refund','approved',{amount});"""


def check_returns_and_refunds(conn, schema):
    for status in ("requested", "approved", "rejected"):
        reject(conn, f"INSERT INTO return_requests(return_id,order_id,reason,status) VALUES(3,2,'Early','{status}')", "23514")
    reject(conn, "UPDATE orders SET status='shipped' WHERE order_id=1", "23514")
    race(conn, schema, "UPDATE orders SET status='delivered' WHERE order_id=2",
         "INSERT INTO return_requests(return_id,order_id,reason,status) VALUES(3,2,'Delivered','requested')", "committed")
    with conn.transaction():
        conn.execute("DELETE FROM return_requests WHERE return_id=3")
        conn.execute("UPDATE orders SET status='placed' WHERE order_id=2")

    # Order 1 totals 450 and is paid in full.
    conn.execute("""
        INSERT INTO payment_methods(payment_method_id,customer_id,method_type,masked_number) VALUES(1,1,'card','1234');
        INSERT INTO payments(payment_id,order_id,payment_method_id,customer_id,status,amount_cents) VALUES(1,1,1,1,'paid',450);
        INSERT INTO payment_transactions(payment_id,order_id,kind,status,amount_cents) VALUES(1,1,'capture','approved',450)
    """)
    reject(conn, refund(1, 100), "23514")
    conn.execute("UPDATE return_requests SET status='approved' WHERE order_id=1")
    reject(conn, refund(1, 451), "23514")
    reject(conn, refund(1, 300) + refund(2, 151), "23514")
    reject(conn, "INSERT INTO payment_transactions(payment_id,order_id,kind,status,amount_cents) VALUES(1,1,'capture','done',1)", "23514")
    both(conn, schema, refund(1, 300), refund(2, 151), "DELETE FROM payment_transactions WHERE kind='refund'")
    with conn.transaction():
        conn.execute(refund(1, 300) + refund(2, 150))
    reject(conn, "UPDATE return_requests SET status='rejected' WHERE return_id=1", "23514")
    reject(conn, "UPDATE payment_transactions SET status='voided' WHERE kind='capture'", "23514")
    reject(conn, "DELETE FROM payment_transactions WHERE kind='capture'", "23514")
    print("PASS: returns only after delivery, refunds only for approved returns and within the payment")


def check_coupons(conn, schema):
    conn.execute("""
        INSERT INTO promotions(promotion_id,seller_id,name,starts_at,ends_at,discount_percent) VALUES
          (1,1,'Now',CURRENT_TIMESTAMP-INTERVAL '1 day',CURRENT_TIMESTAMP+INTERVAL '1 day',5),
          (2,1,'Over',CURRENT_TIMESTAMP-INTERVAL '2 days',CURRENT_TIMESTAMP-INTERVAL '1 day',5),
          (3,1,'Later',CURRENT_TIMESTAMP+INTERVAL '1 day',CURRENT_TIMESTAMP+INTERVAL '2 days',5);
        INSERT INTO coupons(coupon_id,promotion_id,code,max_uses) VALUES(1,1,'ONE',1),(2,2,'OVER',9),(3,3,'LATER',9),(4,1,'TWO',2)
    """)
    reject(conn, "UPDATE promotions SET ends_at=starts_at WHERE promotion_id=1", "23514")
    redeem = "INSERT INTO coupon_redemptions(coupon_id,order_id) VALUES({},{})".format
    reject(conn, redeem(2, 1), "23514")
    reject(conn, redeem(3, 1), "23514")
    reject(conn, redeem(99, 1), "23503")
    reject(conn, redeem(1, 1) + ";" + redeem(1, 2), "23514")
    both(conn, schema, redeem(1, 1), redeem(1, 2), "DELETE FROM coupon_redemptions")
    conn.execute(redeem(1, 1))
    conn.execute("DELETE FROM coupon_redemptions")
    conn.execute(redeem(1, 2))
    conn.execute(redeem(4, 1))
    conn.execute(redeem(4, 2))
    reject(conn, "UPDATE coupon_redemptions SET coupon_id=1 WHERE coupon_id=4 AND order_id=1", "23514")
    reject(conn, "UPDATE coupons SET max_uses=1 WHERE coupon_id=4", "23514")
    conn.execute("UPDATE coupons SET max_uses=3 WHERE coupon_id=4")
    print("PASS: coupons stay within their limit and period, also with concurrent orders")


def check_gift_cards(conn, schema):
    def balance(expected):
        found = conn.execute("SELECT balance_cents FROM gift_cards WHERE gift_card_id=1").fetchone()[0]
        if found != expected:
            raise AssertionError(f"Expected balance {expected}, got {found}")

    conn.execute("INSERT INTO gift_cards(gift_card_id,buyer_customer_id,code,initial_cents,balance_cents) VALUES(1,1,'G',100,100)")
    reject(conn, "INSERT INTO gift_cards(gift_card_id,buyer_customer_id,code,initial_cents,balance_cents) VALUES(2,1,'H',100,101)", "23514")
    reject(conn, "INSERT INTO gift_card_uses VALUES(1,1,101)", "23514")
    both(conn, schema, "INSERT INTO gift_card_uses VALUES(1,1,60)", "INSERT INTO gift_card_uses VALUES(1,2,41)", "DELETE FROM gift_card_uses")
    balance(100)
    conn.execute("INSERT INTO gift_card_uses VALUES(1,1,60),(1,2,40)")
    balance(0)
    conn.execute("UPDATE gift_card_uses SET amount_cents=30 WHERE order_id=1")
    balance(30)
    conn.execute("DELETE FROM gift_card_uses WHERE order_id=2")
    balance(70)
    conn.execute("TRUNCATE gift_card_uses")
    balance(100)
    print("PASS: gift card uses stay within the balance, also with concurrent orders")


def main():
    schema = "marketlab_test_" + uuid4().hex
    with psycopg.connect(autocommit=True, connect_timeout=5) as admin:
        admin.execute(sql.SQL("CREATE SCHEMA {}").format(sql.Identifier(schema)))
        try:
            with connect(schema) as conn:
                ddl = DDL.read_text(encoding="utf-8-sig")
                conn.execute(ddl)
                conn.execute(ddl)
                counts = conn.execute("""
                    SELECT (SELECT count(*) FROM pg_tables WHERE schemaname=current_schema()),
                           count(*) FILTER (WHERE contype='p'), count(*) FILTER (WHERE contype='f')
                    FROM pg_constraint WHERE connamespace=current_schema()::regnamespace
                """).fetchone()
                if counts != (79, 79, 117):
                    raise AssertionError(f"Unexpected schema counts: {counts}")
                with conn.transaction():
                    conn.execute(FIXTURE)
                print("PASS: two installations, 79 tables, 79 primary keys, 117 foreign keys, split 3+2")
                check_rules(conn, schema)
                check_stock(conn, schema)
                check_totals(conn, schema)
                check_returns_and_refunds(conn, schema)
                check_coupons(conn, schema)
                check_gift_cards(conn, schema)
        finally:
            admin.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(schema)))


if __name__ == "__main__":
    main()
