# PazarTR: Work Split (Nuh / Kaan)

The midterm report (`docs/PazarTR_Ara_Rapor.pdf`) fixes the database schema, so the schema is the
contract between the two workflows. The split is **vertical**: each person owns a set of menus
end to end (SQL, service/JDBC layer and Swing panel). Most commits then touch different files.

```
                    ┌──────────────────────── shared contract ────────────────────────┐
                    │ db/01_schema.sql · db/02_triggers.sql · app skeleton (Nuh, day 1)│
                    └──────────────┬───────────────────────────────┬──────────────────┘
                                   │                               │
     Workflow A: NUH ──────────────┘                               └────────────── Workflow B: KAAN
     "Write side": transactions,                                   "Read side": data, discovery,
     money, orders, listing lifecycle                              interaction, analytics
```

## Workflow A: Nuh (core DB and transactional flows)

| # | Deliverable | Report § | Files |
|---|-------------|----------|-------|
| A1 | All 19 tables, enums, PK/FK/UNIQUE/CHECK, ON DELETE CASCADE/RESTRICT rules | 3.2–3.6 | `db/01_schema.sql` |
| A2 | Triggers: price history, favourite notifications, subtype disjoint/total checks, category cycle guard, owner-view skip, financial no-delete | 2.2, 3.3–3.6 | `db/02_triggers.sql` |
| A3 | Docker/Maven environment and Java skeleton (DB connection, transaction helper, login frame, role-based main frame) | 4 | `docker-compose.yml`, `app/…/db`, `app/…/App.java`, `ui/MainFrame` |
| A4 | 1.1 Register (Tx) / Login, password hashing | 4.1 | `AuthService`, `ui/common/LoginFrame`, `RegisterDialog` |
| A5 | 1.4 Wallet top-up (Tx), statement, profile/address update | 4.1 | `WalletService`, `ui/common/WalletPanel` |
| A6 | 2.2 **"Param Güvende ile Al"** purchase (Tx + row lock, concurrent buyers) | 2.2, 4.2 | `OrderService.purchase` |
| A7 | 2.3 My orders + **delivery confirmation** → pay seller (Tx) | 4.2 | `OrderService.confirmDelivery`, `ui/customer/MyOrdersPanel` |
| A8 | 3.1 New listing wizard (ILAN + subtype + photos in one Tx) | 4.3 | `ListingService.create`, `ui/seller/NewListingWizard` |
| A9 | 3.2 Listing management: passive/re-publish/sold, delete-or-passivate, price update | 4.3 | `ListingService`, `ui/seller/MyListingsPanel` |
| A10 | 3.3 Incoming orders + **cargo entry** (Tx) + cargo status | 4.3 | `OrderService.ship…`, `ui/seller/IncomingOrdersPanel` |
| A11 | 4.1 Moderation + category management, 4.2 Escrow list + **refund** (Tx) | 4.4 | `AdminService`, `ui/admin/ModerationPanel`, `EscrowPanel` |
| A12 | Integration tests for every transaction (incl. two concurrent buyers) | 2.2 | `app/src/test/…` |

## Workflow B: Kaan (data, discovery, interaction, analytics)

| # | Deliverable | Report § | Files |
|---|-------------|----------|-------|
| B1 | ✅ Done (open PTT-based dataset, 73k mahalle) | 3.2 | `data/adres.csv` |
| B2 | Python synthetic data generator, consistent with every constraint, with **≥250,000 log rows via bulk insert (COPY)** | 2.2(1) | `seed/generate.py` |
| B3 | Indexes for search, log and analytics | 2.2(1) | `db/03_indexes.sql` |
| B4 | 2.1 Search and filter (category tree, il/ilçe/mahalle, price, technical fields, sorting) | 4.2 | `SearchService`, `ui/customer/SearchPanel` |
| B5 | 2.2 Listing detail (photos, location, seller, price history) + **view log insert** + favourite + message | 4.2 | `ListingDetailService`, `ui/customer/ListingDetailDialog` |
| B6 | 2.4 Favourites, 1.2 Messages, 1.3 Notifications | 4.1, 4.2 | `FavoriteService`, `MessageService`, `NotificationService` + panels |
| B7 | 3.4 Store performance (sales, revenue, avg. shipping time, per-listing viewer/fav counts, monthly trend) | 4.3 | `StatsService`, `ui/seller/StoreStatsPanel` |
| B8 | 4.3 The 8 complex analytic queries + **indexed vs. non-indexed EXPLAIN ANALYZE** table and chart | 4.4 | `analytics/queries.sql`, `AnalyticsService`, `ui/admin/AnalyticsPanel` |

## Hand-off points and order

1. **Day 1 (Nuh):** `01_schema.sql` + `02_triggers.sql` + skeleton merged. Kaan starts B2/B4 against it.
2. ~~Kaan → Nuh: `data/adres.csv` (B1)~~: done, the register form, wizard and seed read it.
3. **Kaan → Nuh:** `ListingDetailDialog` hosts Nuh's "Param Güvende ile Al" button (calls `OrderService.purchase`).
4. **Both:** the seed (B2) must produce orders in *every* state so that A7/A10/A11 and B7/B8 have data.
5. **Final week:** both run `mvn test` + the demo script in `README.md` on a fresh `docker compose down -v && up`.

## Rules to avoid stepping on each other

- Schema changes go only through Nuh's `db/01_schema.sql` / `02_triggers.sql`, in a PR that Kaan reviews.
- Each person adds panels and services only in the packages listed above. `MainFrame` is the
  only shared UI file (one line per tab).
- Branches `nuh/<feature>` and `kaan/<feature>`, merged to `main` via PR.
