# MarketLab

CS 202 final project by Barlas Şen.

MarketLab is a desktop application for an online marketplace with several sellers. Customers order products, staff manage stock, purchasing, shipping and returns, and couriers deliver the packages. The front end uses Java Swing and AWT, and the back end is a PostgreSQL database with 79 tables. The application uses all of them.

![Sales by seller with a bar chart](docs/screenshots/reports.png)

## Run the application

You need a JDK (version 17 or newer, tested with 21) and PostgreSQL (tested with 18.6). The JDBC driver is included, so nothing is downloaded.

1. Make sure the PostgreSQL server is running.
2. On Windows, double-click `run.bat`. On macOS or Linux, run `sh run.sh`. This compiles the source files and opens the application.
3. Enter your PostgreSQL password and choose **Set up database**. This creates the database `marketlab` with its tables and sample data.
4. Choose an account from the list and select **Open**.

The next time, enter the password and choose **Connect**. **Set up database** can be used again at any time to go back to the sample data. It deletes everything that was added to the MarketLab tables.

The server, port, database and user can be changed on the start screen, or permanently in `db.properties`. The PostgreSQL user must be allowed to create databases, or the database must already exist and belong to that user. The password is never saved.

### Create the database with psql instead

```
createdb -U postgres marketlab
psql -U postgres -X -v ON_ERROR_STOP=1 -d marketlab -f marketlab_postgres.sql
psql -U postgres -X -v ON_ERROR_STOP=1 -d marketlab -f seed.sql
```

Then start the application and choose **Connect**.

### If something doesn't work

| Message | What to do |
| --- | --- |
| A JDK, version 17 or newer, wasn't found | Install a JDK (a JRE isn't enough) or set `JAVA_HOME` to its folder. |
| Can't reach PostgreSQL | Start the PostgreSQL server and check the server name and port. |
| PostgreSQL rejected the user name or password | Use the password that was chosen when PostgreSQL was installed. |
| The database doesn't exist yet | Choose **Set up database**. |

## Accounts

The accounts have no passwords. The menu depends on the account type. **New account** adds a customer, a staff member or a courier.

| Account | Type | Good for trying |
| --- | --- | --- |
| Deniz Yılmaz | Customer | Silver discount, products in the cart, an order on its way |
| Selin Aydın | Customer | An order for a pickup point, an open return, gift card `GIFT-1002` |
| Can Arslan | Customer | A cancelled order and a rejected return |
| Zeynep Koç | Staff | Works for all three sellers, so every staff screen has data |
| Ece Demir, Mert Kaya, Okan Er | Staff | Each works for one seller only |
| Aslı Çelik | Courier | Delivers in Istanbul |
| Burak Şahin | Courier | Delivers in Ankara and Izmir |

## Try the main workflow

Start with fresh sample data. The amounts below are the ones you should see.

1. Open **Deniz Yılmaz**. In **Catalog**, view *Wireless Headphones*, choose *Black* and select **Add to cart**. The cart already has a *Ceramic Mug* from another seller.
2. In **Cart**, choose **Place order**. Add the coupon `NOVA10` and the gift card `GIFT-1002`. The products cost 2,948.00 TRY, and 2,313.20 TRY is left to pay. Place the order. It gets number 9.
3. Choose **Switch account** and open **Zeynep Koç**. In **Shipping**, ship order 9 for *Nova Teknoloji*, and then for *Ev & Yaşam*.
4. Open **Aslı Çelik**. In **My deliveries**, mark the packages with the headphones and the mug as delivered.
5. Open **Deniz Yılmaz**. In **My orders**, view order 9, choose **Return products** and return the headphones.
6. Open **Zeynep Koç**. In **Returns**, choose *Nova Teknoloji*, select the return, then **Inspect** and **Approve** it. The refund is 1,960.88 TRY to the card and 211.92 TRY as a new gift card, because the order was partly paid with one.
7. Open **Reports**. The returned headphones are in the figures of *Nova Teknoloji*, and the net sales of all sellers are 15,599.00 TRY.

Some things the application refuses: 500 headphones (not enough stock), the coupon `LASTONE` (used up), the coupon `AUTUMN20` (its promotion has ended), and approving a return before it was inspected.

| Checkout | Order |
| --- | --- |
| ![Checkout with a coupon and a gift card](docs/screenshots/checkout.png) | ![An order with its items](docs/screenshots/order.png) |

## Screens

| Account type | Screen | What it does |
| --- | --- | --- |
| Customer | Catalog | Search and filter products, compare sellers, read reviews and questions |
| Customer | Cart | Change quantities and place an order with an address or pickup point, coupons and gift cards |
| Customer | My orders | Items, history, shipments, returns and invoice of an order, cancelling, asking for a return |
| Customer | Gift cards | Buy a gift card and see the balance |
| Customer | My account | Addresses, payment methods, wishlists and notifications |
| Customer | Reviews and questions | The customer's own reviews and questions |
| Customer, staff | Support | Open a ticket, exchange messages and close it |
| Staff | Listings | Offer a product, change its price with a history, take it off sale |
| Staff | Promotions | Promotions, their coupons and how often they were used |
| Staff | Stock | Stock per warehouse with batches, reservations and movements, and corrections after a count |
| Staff | Procurement | Suppliers, purchase orders and received goods, which increase the stock |
| Staff | Shipping | Pack and ship orders, also in parts and from several warehouses |
| Staff | Returns | Inspect, approve with a refund, or reject |
| Staff | Questions | Answer the questions of customers |
| Staff | Reports | Sales by seller, best sellers, low stock and returns, each with a bar chart |
| Staff | Products | Products with variants, pictures and documents, categories, brands and attributes |
| Staff | Warehouses | Warehouses with storage bins and inspections |
| Staff | Sellers | Sellers with staff, verifications, policies and payout accounts, payouts and commission plans |
| Staff | Locations and tax | Countries, cities, delivery zones, pickup points and tax rates |
| Staff | Organization | Departments, staff, couriers and their zones, vehicles, carriers and loyalty tiers |
| Courier | My deliveries | Deliver a package or record why it couldn't be delivered |

| Stock | Products |
| --- | --- |
| ![Stock per warehouse with batches](docs/screenshots/stock.png) | ![Products with their variants](docs/screenshots/products.png) |

More pictures are in `docs/screenshots`.

## How it is built

| Folder or file | Contents |
| --- | --- |
| `marketlab_postgres.sql` | The DDL: 79 tables with keys, foreign keys, checks, indexes and triggers |
| `seed.sql` | Sample data for every table |
| `src/marketlab/ui` | The windows, with Swing and AWT and without SQL |
| `src/marketlab/service` | The SQL and the rules of the workflows, without Swing |
| `src/marketlab/crud` | One shared list and form for the simple tables. `Definitions.java` describes them. |
| `src/marketlab/db` | Connections, transactions, database setup and clear error messages |
| `tests/java` | Checks of the services and forms with a real database |
| `lib` | The PostgreSQL JDBC driver |

- **Transactions:** every action runs in one transaction. If one step of an order fails, nothing of it is saved. Rows that two people could change at the same moment are locked first, so the last unit or the last use of a coupon is given only once.
- **Rules in the database:** foreign keys, checks and triggers protect the data even without the application. For example, a trigger takes reserved units from the available stock, a payment method must belong to the customer of the order, and the refunds of an order can't be more than its payment.
- **Safe queries:** values are always passed as parameters of a `PreparedStatement`.
- **Responsive window:** queries run in the background with `SwingWorker`.
- **Amounts:** money is stored in whole cents. Discounts don't change the total of an order, only the amount to pay. A refund is the share that was paid for the returned products.

Payments, refunds and deliveries are only simulated. The sample products have picture addresses but no picture files, so the application shows a drawing instead of loading something from the internet.

## Run the checks

The checks create a temporary database and drop it afterwards. The server comes from the environment variables `PGHOST`, `PGPORT`, `PGUSER` and `PGPASSWORD`. Run them from this folder, with a JDK on the `PATH`. On macOS and Linux, use `:` instead of `;`.

```
javac --release 17 -encoding UTF-8 -cp "lib/*" -sourcepath "src;tests/java" -d build tests/java/marketlab/Checks.java
java -cp "build;lib/*" marketlab.Checks
```
