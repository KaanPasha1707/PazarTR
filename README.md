# PazarTR: BIL372 Veritabanı Sistemleri Projesi

C2C/B2C listing platform with **"Param Güvende"** (escrow) purchases.
**Java 21 Swing + JDBC → PostgreSQL 16.** Team: [Kaan Zor](https://github.com/KaanPasha1707), [Nuh Yusuf Sabırer](https://github.com/nuhsabirer).

**Runs anywhere with only Java 21:** PostgreSQL 16 is packed inside the jar and starts by itself
(no Docker, no database install). The first start creates the database and loads the demo data
(3,000 users, 6,000 listings, 744 orders, 300,000 view-log rows).

| Document | For |
|----------|-----|
| [`packaging/KILAVUZ.html`](packaging/KILAVUZ.html) | **Instructor guide (Turkish):** install, start, full demo, tests, troubleshooting. Ships in the zip. |
| [`docs/GUIDE.md`](docs/GUIDE.md) | The same in English + developer options (source build, Docker, packaging). |
| [`docs/HOW_IT_WORKS.md`](docs/HOW_IT_WORKS.md) | Plain-language explanation of the whole system and a file map. |
| [`docs/DESIGN_DECISIONS.md`](docs/DESIGN_DECISIONS.md) | Points the midterm report left open and how they were filled. |
| [`docs/WORKFLOW_SPLIT.md`](docs/WORKFLOW_SPLIT.md) | Who did what. |
| [`docs/PazarTR_Ara_Rapor.pdf`](docs/PazarTR_Ara_Rapor.pdf) | The midterm report. |
| [`docs/PazarTR_Son_Rapor.pdf`](docs/PazarTR_Son_Rapor.pdf) | The final report (source: `docs/son-rapor-kaynak/`, open the .html in Word to edit). |

## Run

```bash
cd app
mvn package                     # JDK 21 + Maven; runs the 34 tests, builds target/pazartr.jar
java -jar target/pazartr.jar    # first start 1-2 min, then the control panel opens
```

Or build the portable zip (Windows): `powershell -ExecutionPolicy Bypass -File scripts\paketle.ps1` → `dist\PazarTR.zip`.

| Login | Password |
|-------|----------|
| `admin@pazartr.com` | `Admin123!` |
| `demo.alici@pazartr.com` · `demo.satici@pazartr.com` · `demo.magaza@pazartr.com` | `Pazar123!` |

## Layout

```
app/        Maven project (Swing UI → services → JDBC); built-in PostgreSQL, SQL console, tests
db/         01_schema.sql  02_triggers.sql  03_indexes.sql  04_reference_data.sql  05_views.sql  06_roles.sql
seed/       generate.py (synthetic data) + bundle/ (its output, packed into the jar)
data/       adres.csv: PTT il/ilçe/mahalle list (81 / 973 / 73,305, MIT, see adres.LICENSE)
packaging/  start scripts, BENIOKU.txt, KILAVUZ.html: the files at the top of the zip
scripts/    paketle.ps1 (build the zip), reset-db.sh (optional Docker setup)
docs/       guides, design decisions, report
docker-compose.yml   optional: PostgreSQL in Docker (use the app with --harici)
```

## Team & Contributions

Detailed file-level breakdown is available in [`docs/WORKFLOW_SPLIT.md`](docs/WORKFLOW_SPLIT.md).

* **Kaan Zor ([@KaanPasha1707](https://github.com/KaanPasha1707)):** Synthetic data generator (`generate.py`) and bulk loading (`COPY`), index design & `EXPLAIN ANALYZE` benchmarks, reporting views, 8 analytical SQL queries and discovery, listing detail, favorites, messaging, notifications and store analytics modules.
* **Nuh Yusuf Sabırer ([@nuhsabirer](https://github.com/nuhsabirer)):** Database schema, constraints and triggers, transactional workflows (registration, wallet, escrow purchase, shipping, delivery confirmation, refund, listing wizard/management), admin moderation & escrow screens, role-based access control and concurrency tests.
