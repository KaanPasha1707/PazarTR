# How PazarTR works (plain-language internal guide)

This page is for us (and anyone reading the code) who knows Java and basic SQL but not PostgreSQL
or Docker. Read it top to bottom once; after that, use the file map at the end.

## 1. The 60-second version

PazarTR is a second-hand marketplace (like sahibinden / Letgo) with **Param Güvende**: the buyer's
money is held by the platform (escrow) until the buyer confirms delivery, and only then goes to the seller.

- The **app** is a Java 21 Swing desktop program.
- The **database** is PostgreSQL 16. It holds everything: 19 tables, 20 triggers, 6 views, 3 access roles, 3.000 users,
  6.000 listings, 744 orders and 300.000 "listing viewed" log rows.
- The app talks to the database with **JDBC** (plain SQL strings sent from Java).
- Since the portable build, **PostgreSQL runs inside the app**: `PazarTR.jar` contains real
  PostgreSQL 16 binaries, so nobody has to install a database or Docker. Double-click and it works.

```
┌──────────── PazarTR.jar ─────────────────────────────────────────────┐
│  Swing windows (ui/)  →  business rules (service/)  →  JDBC (db/)   │
│                                                        │             │
│  built-in PostgreSQL 16  ◄─────────── localhost:54329 ─┘             │
│  + db/*.sql (schema) + seed/*.csv.gz (demo data) + data/adres.csv    │
└──────────────────────────────────────────────────────────────────────┘
```

## 2. Words you need

| Word | Meaning here |
|------|--------------|
| **PostgreSQL** | The database server, a program that stores the tables and runs SQL. Same idea as MySQL / SQL Server, with a few extras we use (ENUM types, `FOR UPDATE`, transactional DDL, window functions). |
| **psql** | PostgreSQL's command-line SQL client. Our app has its own version: the **SQL Konsolu** window. |
| **Docker** | A tool that runs programs in "containers". Earlier we used it only to run PostgreSQL without installing it. The portable build does not need it; the Docker files are still there as an option. |
| **JDBC** | Java's standard way to send SQL to a database (`Connection`, `PreparedStatement`, `ResultSet`). |
| **Transaction** | A group of SQL statements that succeed **all together** (`COMMIT`) or are undone **all together** (`ROLLBACK`). Our helper is `Database.tx(...)`. |
| **Row lock** (`SELECT … FOR UPDATE`) | "I am about to change this row; anyone else who wants to lock it must wait until I finish." This is how two buyers can never buy the same listing. |
| **Trigger** | A function the database runs automatically on INSERT/UPDATE/DELETE. Example: when a listing's price changes, a trigger writes the price history row and notifies everyone who favourited it. |
| **Constraint** | A rule the database refuses to break: `CHECK (bakiye >= 0)`, `UNIQUE (email)`, foreign keys. |
| **ENUM** | A column type with a fixed list of values, e.g. order status `Odendi_TeslimBekliyor, Kargolandi, TeslimEdildi, Tamamlandi, Iptal`. |
| **Specialization** (disjoint + total) | `ILAN` is the parent; every listing is exactly one of `VASITA_ILANI`, `EMLAK_ILANI`, `IKINCI_EL_ILANI`. *Disjoint* = never two of them; *total* = never none. Triggers enforce both. |
| **Index** | A lookup structure (like a book's index) that makes `WHERE ilanid = 5` fast without reading all 300.000 rows. |
| **EXPLAIN ANALYZE** | Shows the plan PostgreSQL chose (Index Scan vs Seq Scan) and the real time. |
| **COPY** | PostgreSQL's bulk loader: far faster than 300.000 single INSERTs. |
| **Escrow / havuz hesabı** | The money pool. `HAVUZ_HESABI.durum`: `Blokede` (held) → `SaticiyaAktarildi` (paid to seller) or `AliciyaIadeEdildi` (refunded). |

## 3. What happens when you double-click

1. `PazarTR-Baslat-Windows.bat` checks that Java 21 exists, then runs `javaw -jar PazarTR.jar`.
2. `App.main` shows a small "starting" window and, in the background:
3. `LocalServer.start` picks a work folder (`%LOCALAPPDATA%\PazarTR`, or `~/.local/share/pazartr`
   on Linux). The **first time**, it unpacks PostgreSQL there and runs `initdb` (creates an empty
   database cluster). Then it starts the server on port **54329** (not 5432, so it never clashes
   with a PostgreSQL the computer may already have) and creates the `pazartr` user and database.
4. `DataSetup.isReady` asks: are the tables there and filled? If not, `DataSetup.rebuild`:
   - runs `db/01_schema.sql`, `02_triggers.sql`, `03_indexes.sql`, `04_reference_data.sql`, `05_views.sql`, `06_roles.sql`;
   - loads the 18 CSV files from `seed/` with `COPY`, **in one transaction**;
   - moves every date forward by "today minus the day the CSVs were generated", so reports like
     "last 30 days" and "last 24 hours" always have data, whatever day the demo is.
5. The **Kontrol Paneli** opens. Closing it stops PostgreSQL (a JVM shutdown hook). The data stays
   in the work folder, so the next start takes a few seconds.

If the app is killed (Task Manager), PostgreSQL keeps running. The next start notices it
(`postmaster.pid` + no lock holder), stops it cleanly and starts it again.

## 4. The three layers, following one click

Example: the buyer presses **Param Güvende ile Al**.

1. **UI** (`ui/customer/ListingDetailDialog`) calls `ctx.orders.purchase(buyerId, ilanId, "Kargo")`.
2. **Service** (`service/OrderService.purchase`) runs this inside `db.tx(c -> …)`, i.e. one transaction:
   1. `SELECT … FROM ilan … WHERE ilanid = ? FOR UPDATE`: lock the listing row and check it is still `Yayinda`;
   2. `UPDATE kullanici_cuzdan SET bakiye = bakiye - ? WHERE kullaniciid = ? AND bakiye >= ?`: 0 rows → "Bakiyeniz yetersiz";
   3. `INSERT INTO siparis …`;
   4. `INSERT INTO havuz_hesabi …`: money is `Blokede`;
   5. `INSERT INTO cuzdan_hareketi … 'Bloke'`;
   6. `UPDATE ilan SET durum = 'Satildi'`: a trigger notifies users who favourited it.
3. **DB layer** (`db/Database.tx`): auto-commit off → run the steps → `COMMIT`. Any exception →
   `ROLLBACK`, so a half-done purchase can never exist. `db/DbErrors` turns PostgreSQL errors into
   short Turkish messages.

**Two buyers at the same moment:** the second buyer's step 1 waits on the row lock. When the first
transaction commits, PostgreSQL re-reads the row, the second buyer sees `Satildi`, gets "İlan artık
satışta değil", and the transaction rolls back. Their money never moves. The partial unique index
`uq_siparis_aktif_ilan` (one active order per listing) is a second safety net.

The other flows work the same way: `confirmDelivery` (pool → seller), `refund` (pool → buyer),
`ship` (cargo row + order status), `ListingService.create` (ILAN + subtype row + photos).

## 5. The database in groups

| Group | Tables |
|-------|--------|
| People | `adres`, `kullanici`, `magaza`, `kullanici_cuzdan`, `cuzdan_hareketi` |
| Listings | `kategori` (tree), `ilan` + `vasita_ilani` / `emlak_ilani` / `ikinci_el_ilani`, `ilan_fotograf`, `fiyat_gecmisi` |
| Orders and money | `siparis`, `havuz_hesabi`, `kargo_takip` |
| Interaction | `favori_listesi`, `mesaj`, `bildirim`, `ilan_goruntulenme_log` (300.000 rows) |

Triggers (`db/02_triggers.sql`), in one line each:

- price changed → `fiyat_gecmisi` row + `FiyatDegisti` notification to favouriters; sold listing price is frozen;
- status changed → "sold" / "taken off sale" notifications;
- subtype checks: a row in the wrong subtype table is rejected (disjoint); a listing without its
  subtype row is rejected **at COMMIT** (total, deferred constraint trigger);
- listing type cannot change; category tree cannot get a cycle;
- the owner viewing their own listing is not logged (row silently skipped);
- `siparis`, `havuz_hesabi`, `kargo_takip`, `cuzdan_hareketi` rows can never be deleted (financial records);
- buyer ≠ seller and Param Güvende must be on for an order; only `Magaza` users get a `magaza` row.

Indexes (`db/03_indexes.sql`): every foreign key, search columns, and three on the big log table
(`ix_log_ilan_zaman`, `ix_log_kullanici`, `ix_log_zaman`). The benchmark drops those three
**inside a transaction**, measures, and rolls back. PostgreSQL DDL is transactional, so nothing is lost.

## 6. Views and role-based security

**Views** (`db/05_views.sql`) are saved queries that behave like read-only tables:
`v_kategori_agaci` (category paths, recursive), `v_ilan_vitrini` (listings on sale with category,
place, seller, favourite count), `v_siparis_ozet` (order + listing + buyer + seller + escrow + cargo),
`v_escrow_bekleyen` (money waiting in escrow; the admin Escrow screen reads it), `v_cuzdan_ozet`
(wallet totals per movement type) and `v_magaza_performans` (store scorecard).

**Roles** (`db/06_roles.sql`) decide what each database login may do, enforced by PostgreSQL itself:

| Group role | Login used by | Rights |
|------------|---------------|--------|
| `rol_yonetici` | `pazartr_yonetici`: windows of Admin users | everything (also inherits the owner, so the index benchmark may `DROP INDEX` inside its rolled-back transaction) |
| `rol_musteri` | `pazartr_musteri`: login/register window, Bireysel and Mağaza users | read all tables; write only what customers do; **no** writes to `kategori`, **no** DELETE on orders, escrow, cargo or wallet movements |
| `rol_analist` | `pazartr_analist`: reporting | **only** `SELECT` on the 6 views; base tables (passwords, phones, messages) are closed |

`ui/AppContext.forUser` picks the login after the application login: a bug in the app still cannot
delete a financial record from a customer window, because PostgreSQL answers `permission denied` (42501).
A view runs with its owner's rights, which is why the analyst can read a summary without seeing the raw tables.

## 7. Where the data comes from

`seed/generate.py` (Python, written for this project) creates a consistent data set: every CHECK,
FK and trigger rule holds, wallet balances equal the sum of their movements, orders exist in every
state, price histories end at the current price, and so on. We ran it once with a fixed "today"
and saved the result in `seed/bundle/*.csv.gz` (6 MB). The app loads that bundle, so **Python is not
needed** to run the project. To regenerate it:

```powershell
python seed/generate.py --emit-csv seed/bundle --gzip --now 2026-12-02T12:00:00+03:00
```

Addresses come from `data/adres.csv`: the PTT il/ilçe/mahalle list (81 / 973 / 73,305, MIT-licensed open dataset).

## 8. The demo tools

| Tool | Code | What it is for |
|------|------|----------------|
| Kontrol Paneli | `ui/ControlPanel` | Start page: one click per role, console, race demo, tests, reset. |
| SQL Konsolu | `ui/console/SqlConsoleFrame`, `SqlSession`, `SqlScript` | A small psql: own connection per window, `BEGIN/COMMIT/ROLLBACK`, `\dt`, `\d`, `\gset`. |
| Ready-made queries | `ui/console/DemoScenarios` | ~60 demo queries A–G, each with an explanation and the expected result (success or a specific error). |
| Race demo | `service/RaceDemo`, `ui/tools/RaceDemoFrame` | 4 threads call the real `OrderService.purchase` at once → exactly 1 order. |
| Test runner | `ui/tools/TestRunnerFrame` | Runs the JUnit tests in a separate Java process (no Maven needed). |
| Reset | `db/DataSetup.rebuild` | `DROP SCHEMA public CASCADE`, then schema + data again. |

## 9. Tests (34)

| Class | What it proves |
|-------|----------------|
| `TransactionFlowsTest` (13) | Every transaction commits or rolls back completely; 4 concurrent buyers → 1 order. Runs through the customer / admin logins, so a missing GRANT fails it. |
| `SchemaRulesTest` (7) | Every trigger and constraint, hit directly with SQL. |
| `SeedAndAnalyticsTest` (7) | The bundled data obeys all rules, dates are shifted to today, all 8 analytics run, the index benchmark works, every screen of every role loads. |
| `DemoScenariosTest` (7) | Every ready-made console query gives its expected result; the two-window lock really waits; the race demo has one winner; every view has rows; each role login can do exactly what it should. |

Each test class starts its **own** temporary PostgreSQL (same `db/*.sql` files), so tests never touch demo data.

## 10. File map

```
app/src/main/java/tr/pazartr/
  App.java                   start-up: database → data → control panel
  db/Database.java           connections + tx() = BEGIN/COMMIT/ROLLBACK
  db/LocalServer.java        the built-in PostgreSQL (start, stop, work folder)
  db/DataSetup.java          schema install + COPY data load + date shift + reset
  db/DbErrors.java           PostgreSQL error → Turkish message
  service/*.java             business rules (OrderService, ListingService, AccountService, …)
  service/RaceDemo.java      the 4-buyer demo
  ui/ControlPanel.java       the first window
  ui/MainFrame.java          role-based main window (tabs per menu of the report)
  ui/console/*               the SQL console and the ready-made queries
  ui/admin|customer|seller|common/*   the menu screens
app/src/main/resources/analytics.sql   the 8 analytics queries
db/01..06_*.sql              schema, triggers, indexes, reference data, views, roles (GRANT/REVOKE)
seed/generate.py             data generator;  seed/bundle/ its output (packed into the jar)
packaging/                   start scripts, BENIOKU.txt, KILAVUZ.html (the instructor guide)
scripts/paketle.ps1          builds dist/PazarTR.zip
docker-compose.yml, scripts/reset-db.sh   optional Docker setup (not needed any more)
```

## 11. Building the package again

```powershell
$env:JAVA_HOME = "C:\tools\jdk21"; $env:Path = "C:\tools\jdk21\bin;C:\tools\maven\bin;" + $env:Path
powershell -ExecutionPolicy Bypass -File scripts\paketle.ps1
```

This runs all 34 tests, then writes `dist\PazarTR.zip` (~50 MB). Add `-SkipTests` to go faster.
