# Design decisions: gaps in the midterm report and how they were filled

The midterm report (`PazarTR_Ara_Rapor.pdf`) leaves the points below open. Each has an
implemented default. **Items marked ⚠ should be confirmed by both of you** (or with the
instructor) before the final report, because they change visible behaviour.

## Order life cycle (report 2.2, 4.2, 4.3)

| # | Gap | Implemented behaviour |
|---|-----|-----------------------|
| 1 | ⚠ The report does not say who moves an order to `TeslimEdildi` | The seller updates the cargo status `Yolda → DagitimaCikti → TeslimEdildi` (forward only). Reaching `TeslimEdildi` also sets the order to `TeslimEdildi`. |
| 2 | ⚠ When may the buyer press "Onayla"? | **Kargo:** in `Kargolandi` or `TeslimEdildi`, not before the parcel is shipped. **Elden:** directly from `Odendi_TeslimBekliyor`. Confirming also closes an open cargo row as `TeslimEdildi`. |
| 3 | Which states can the admin refund from? | Any state except `Tamamlandi` / `Iptal`, and only while the escrow row is `Blokede`. |
| 4 | Notification when a refunded listing goes back on sale? | None. `BILDIRIM.BildirimTipi` has no type for it. |

## Listings (report 3.3, 3.6, 4.3)

| # | Gap | Implemented behaviour |
|---|-----|-----------------------|
| 5 | ⚠ "Siparişi olan ilan silinemez; pasife alınır". What if it is already `Satildi`? | `Yayinda` → becomes `Pasif`. `Satildi` stays `Satildi` (it is already off sale, and turning it `Pasif` would send a misleading "yayından kaldırıldı" notification). |
| 6 | Can the price of a sold listing change? | No. A trigger blocks it, because the order amount refers to that price. |
| 7 | Manual "satıldı" | Only for Vasıta/Emlak (report). İkinci El is sold only through Param Güvende. |
| 8 | Re-publish | Only `Pasif → Yayinda`, and only without an active (non-`Iptal`) order. |
| 9 | Mapping category ↔ IlanTipi | Root category IDs 1/2/3 = Vasıta/Emlak/İkinci El (`db/04_reference_data.sql`). The wizard only offers categories under the matching root, and the service re-checks this inside the transaction. A new **root** category created by the admin cannot hold listings, because it has no IlanTipi. |
| 10 | Photos ("çoklu fotoğraf yükleme") | Files are copied to `~/.pazartr/photos/` and stored as `file://` URLs in `FotoUrl`. Seed photos are `https://picsum.photos/...` URLs (shown as text, never downloaded). At most one showcase photo per listing (partial unique index). |

## Users and addresses (report 3.2, 4.1)

| # | Gap | Implemented behaviour |
|---|-----|-----------------------|
| 11 | ⚠ Mağaza accounts and the Customer panel | Following the report ("**Bireysel** kullanıcılar hem Müşteri hem Satıcı panelini kullanabilir"), Mağaza users see only the Seller/Store panel plus the common menus. |
| 12 | Profile address change when the same ADRES row is also a listing's address | A new ADRES row is created for the user, so the listing keeps its location. Otherwise the row is updated in place. |
| 13 | Password storage (`SifreHash`) | PBKDF2-HMAC-SHA256, 100k iterations, `pbkdf2_sha256$iter$salt$hash`. The same format is used in Java and Python. |
| 14 | Admin account | Created by `db/04_reference_data.sql`: `admin@pazartr.com / Admin123!`. Registration cannot create admins. |
| 15 | Device type of a view from the desktop app | `Masaustu`. Seed data uses all three types (60% Mobil, 30% Masaüstü, 10% Tablet). |

## Analytics definitions (report 4.3, 4.4)

| # | Gap | Implemented behaviour |
|---|-----|-----------------------|
| 16 | "Satış" / "ciro" | A sale is a Param Güvende order that is not `Iptal`. Revenue is the sum of its `ToplamTutar`. Vasıta/Emlak sales happen off-platform and carry no amount, so they are only counted (store card). |
| 17 | "Ortalama satış süresi" | `SiparisTarihi − ILAN.OlusturmaTarihi`, in days. |
| 18 | "Ortalama kargolama süresi" | `KARGO_TAKIP.GonderimTarihi − SiparisTarihi`, in hours. |
| 19 | ⚠ "Görüntülenmeden satışa dönüşüm oranı" | Listings with `Durum = 'Satildi'` (all types) per 1,000 views, per category. Rows above the overall rate are flagged. |
| 20 | "Fırsat ilanları" | Live listings priced below the average of the same category and province. A group needs at least 3 listings, so a 1–2 listing average is not meaningful. |
| 21 | "İndekssiz" measurement | Inside one transaction, `DROP INDEX` on the three log indexes, `EXPLAIN (ANALYZE, BUFFERS)`, then `ROLLBACK` (PostgreSQL DDL is transactional, so the indexes are never really lost). The result is the median of 3 runs. |

## Extra integrity rules added (not in the report, cheap and defensible)

- Disjoint **and total** specialization enforced by triggers (deferred constraint trigger at COMMIT).
- `IlanTipi` cannot change. No category cycles (only the direct self-reference was in the report).
- Buyer ≠ seller. An order needs `ParamGuvendeAktifMi = true`. Only `Rol = 'Magaza'` users can have a MAGAZA row.
- Escrow `CozulmeZamani` is set exactly when `Durum ≠ 'Blokede'`. Cargo `TeslimTarihi` is set exactly when delivered.
- Indexes on every FK column. PostgreSQL does not create them, and the CASCADE/RESTRICT checks need them.
