# PazarTR: Run and Demo Guide (English)

The instructor's guide is **`packaging/KILAVUZ.html`** (Turkish; it ships in the zip as `KILAVUZ.html` / `.pdf`).
This page is the same content in English for the team, plus the developer options.
How everything works inside: [`HOW_IT_WORKS.md`](HOW_IT_WORKS.md).

## 1. Quick start (portable package, any Windows / Linux x64 PC)

Only **Java 21** is needed. PostgreSQL 16 is packed inside `PazarTR.jar`; no Docker, no database install.

| | Windows | Linux |
|---|---|---|
| Java 21 | [adoptium.net](https://adoptium.net) → Temurin 21 **JDK** `.msi` | `sudo apt install openjdk-21-jre` (not `-headless`) |
| Start | unzip, double-click `PazarTR-Baslat-Windows.bat` | `bash pazartr-baslat-linux.sh` (no sudo) |

The first start takes 1-2 minutes: PostgreSQL is unpacked and initialised, then the schema and the
demo data are loaded. Later starts take seconds. Then the **Kontrol Paneli** opens.

Data lives in `%LOCALAPPDATA%\PazarTR` (Linux: `~/.local/share/pazartr`); the server listens on
`localhost:54329`, user/password/database `pazartr`.

## 2. Logins

| Role | E-mail | Password |
|------|--------|----------|
| Admin | `admin@pazartr.com` | `Admin123!` |
| Buyer | `demo.alici@pazartr.com` | `Pazar123!` (about 250,000 TL balance) |
| Seller | `demo.satici@pazartr.com` | `Pazar123!` (empty wallet) |
| Store | `demo.magaza@pazartr.com` | `Pazar123!` |

Every other seeded user also has `Pazar123!`. The control panel buttons log in automatically.

## 3. Control panel

| Button | Does |
|--------|------|
| Satıcı / Alıcı / Mağaza / Yönetici | Opens a logged-in app window (seller on the left half of the screen, buyer on the right). |
| Giriş ekranı | Normal login / registration window. |
| SQL Konsolu | In-app psql with ~60 ready-made demo queries (A–G). One window = one DB session. |
| Eşzamanlılık gösterisi | 4 threads run the real purchase code on one listing → exactly 1 order. |
| Otomatik testleri çalıştır | Runs the 34 JUnit tests in a separate process (temporary databases). |
| Verileri sıfırla | Rebuilds schema + data (about 30 s). |

## 4. The demo (about 20 minutes)

Preparation: Kontrol Paneli → **Satıcı**, **Alıcı**, **SQL Konsolu**. Optionally **Verileri sıfırla** first.
In the console, pick a query on the left and press **Ctrl+Enter**.

**A. Design (2 min).** Console A1 (`\dt`), A2 (19 tables / 20 triggers / 27 FKs / 13 ENUMs),
A3 (`\d ilan`), A4 (300,000 log rows), A7 (every listing has exactly one subtype row).

**G. Views and role-based security (2 min).** G1 (6 views), G3 (`v_siparis_ozet`, 5 tables in one row),
G6 (roles and logins), G7 (privilege matrix), G8–G10 (customer cannot change categories or delete
financial rows, analyst cannot read base tables: `permission denied`), G11 (analyst reads the view),
G12 (`REVOKE` inside a transaction cuts access at once; ROLLBACK restores it). In the app, each window
shows its database user under the title bar: `pazartr_musteri` for buyers/sellers, `pazartr_yonetici` for admin.

**B. Escrow purchase end to end (8 min).** App action → console proof:

| Step | App | Console |
|------|-----|---------|
| B1 | Seller → Satıcı Paneli → Yeni İlan: İkinci El, Cep Telefonu, "Demo iPhone 13", 30000, desi 2, ✔ Param Güvende, ✔ Kayıtlı adresimi kullan → Yayınla | B1 |
| B2 | Buyer → İlan Keşfi → "Demo iPhone" → Ara → double-click → Favoriye Ekle, Satıcıya Mesaj Gönder. Seller opens own listing (not logged). | B2 |
| B3 | Seller → İlanlarım → Fiyat Güncelle → 27500. Buyer → Hesabım → Bildirimler. | B3 |
| B4 | Buyer → listing → Param Güvende ile Al → Kargo | B4 |
| B5 | Buyer → Siparişlerim → Teslim Aldım - Onayla → error "Satıcı ürünü henüz kargoya vermedi." | – |
| B6 | Seller → Gelen Siparişler → Kargoya Ver (Yurtiçi Kargo, YK1234567890) → Kargo Durumunu Güncelle → DagitimaCikti | B6 |
| B7 | Buyer → Teslim Aldım - Onayla. Seller wallet 0 → 27,500 TL. | B7 |
| B8 | Kontrol Paneli → Yönetici → Escrow Havuzu → Alıcıya İade Et | B8 |

**C. Transactions and locking (3 min).** C1 (CHECK fails → ROLLBACK), C1b (balance unchanged),
C2 (the 6 purchase steps in SQL, then ROLLBACK). Open a **second** console: C3 in window 1 (lock),
C4 in window 2 (waits), optional C8 in a third (who blocks whom), C5 in window 1 (sell + COMMIT →
window 2 continues and sees `Satildi`), C6 in window 2, C7 clean-up. Then **Eşzamanlılık gösterisi**.

**D. Integrity rules (3 min).** D1–D12 must each fail with the rule's own message (the console shows
a green "Beklenen hata alındı" bar). In the app: seller deletes a listing that has an order → it is
made passive instead.

**E. Analytics and indexes (4 min).** Admin → Analitik & İndeks: reports 1–8, then **9. İndeksli /
indekssiz** → Karşılaştırmayı Çalıştır. Console E9 (Index Only Scan) vs E10 (Seq Scan, DROP INDEX
inside a transaction + ROLLBACK), E11 (indexes still there).

## 5. Tests

Control panel → Otomatik testleri çalıştır, or `Testleri-Calistir-Windows.bat` /
`bash testleri-calistir-linux.sh` in the package, or `cd app && mvn test` from source.
Expected: **34 tests, 0 failures** (see `HOW_IT_WORKS.md` §8 for what each class proves).

## 6. Developer options

**From source** (JDK 21 + Maven 3.8+):

```bash
cd app
mvn package                    # 34 tests + target/pazartr.jar (app + built-in PostgreSQL + data)
java -jar target/pazartr.jar
```

**Build the zip for submission** (Windows): `powershell -ExecutionPolicy Bypass -File scripts\paketle.ps1`
→ `dist\PazarTR.zip`.

**Use Docker or your own PostgreSQL instead of the built-in one:** start the app with `--harici`.
It then reads `PGHOST/PGPORT/PGDATABASE/PGUSER/PGPASSWORD` (or `.env`, defaults
`localhost:5432`, `pazartr/pazartr`) and loads schema + data itself if the database is empty.

```bash
docker compose up -d db        # PostgreSQL 16; db/*.sql run automatically on first start
java -jar app/target/pazartr.jar --harici
```

`bash scripts/reset-db.sh` (Docker wipe + reload with the Python generator) still works for the Docker setup.

**Headless preparation:** `java -jar PazarTR.jar --hazirla` starts the database, loads the data if
needed, prints the row counts and exits (`--hazirla --sifirla` always reloads).

**Regenerate the data bundle** (Python 3.10+, no packages needed):
`python seed/generate.py --emit-csv seed/bundle --gzip --now 2026-12-02T12:00:00+03:00`.

## 7. Troubleshooting

| Symptom | Fix |
|---------|-----|
| .bat closes at once / "Java bulunamadı" | Install Temurin JDK 21, open a new window, try again. |
| Wrong Java version | Install 21; Linux: `sudo update-alternatives --config java`. |
| "PazarTR başlatılamadı" | Read the `postgres.log` path in the message. Usual causes: running from inside the zip, or as Administrator / root. |
| Linux `HeadlessException` | Install `openjdk-21-jre` (not `-headless`) and run in a desktop session. |
| Messy data after rehearsal | Kontrol Paneli → Verileri sıfırla. |
| Start from zero | Close the app, delete `%LOCALAPPDATA%\PazarTR` (`~/.local/share/pazartr`), start again. |
| Tests: "Could not start embedded PostgreSQL" | Same causes as above; the tests use `%LOCALAPPDATA%\PazarTR\test-pg`. |
