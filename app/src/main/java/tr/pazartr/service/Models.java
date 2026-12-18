package tr.pazartr.service;

import java.math.BigDecimal;
import java.util.List;

/** Small immutable value types shared by services and UI. */
public final class Models {

    private Models() {
    }

    public enum Rol { Bireysel, Magaza, Admin }

    public enum IlanTipi {
        Vasita(1), Emlak(2), IkinciEl(3);

        /** KATEGORI root id this listing type lives under (see db/04_reference_data.sql). */
        public final int rootKategoriId;

        IlanTipi(int rootKategoriId) {
            this.rootKategoriId = rootKategoriId;
        }

        public static IlanTipi ofRoot(int rootId) {
            for (IlanTipi t : values()) if (t.rootKategoriId == rootId) return t;
            return null;
        }
    }

    public record CurrentUser(int id, String ad, String soyad, String email, Rol rol) {
        public String displayName() {
            return ad + " " + soyad;
        }
    }

    public record Address(String il, String ilce, String mahalle, String acikAdres) {
        public void validate() {
            if (blank(il) || blank(ilce) || blank(mahalle) || blank(acikAdres)) {
                throw new BusinessException("Adres için il, ilçe, mahalle ve açık adres zorunludur.");
            }
        }

        @Override
        public String toString() {
            return mahalle + ", " + ilce + " / " + il;
        }
    }

    public record StoreInfo(String ticariUnvan, String vergiNo, String vergiDairesi, String paketTipi) {
    }

    public record Registration(String ad, String soyad, String email, String telefon, String password,
                               Address address, Rol rol, StoreInfo store) {
    }

    public record Category(int id, Integer parentId, String name, int rootId, String path, int depth) {
        @Override
        public String toString() {
            return "  ".repeat(depth) + name;
        }
    }

    // ----- listing creation (wizard) -----

    public sealed interface ListingDetails permits VasitaDetails, EmlakDetails, IkinciElDetails {
    }

    public record VasitaDetails(String marka, String model, int modelYili, int kilometre, String yakitTipi,
                                String vitesTipi, String kasaTipi, Integer motorHacmi, BigDecimal hasarKaydiTL)
            implements ListingDetails {
    }

    public record EmlakDetails(String islemTipi, int metrekareNet, String odaSayisi, int binaYasi,
                               String bulunduguKat, String isitmaTipi, BigDecimal aidat)
            implements ListingDetails {
    }

    public record IkinciElDetails(String urunDurumu, boolean garantiVarMi, BigDecimal kargoDesi,
                                  boolean paramGuvendeAktifMi) implements ListingDetails {
    }

    public record Photo(String url, boolean vitrin) {
    }

    /** address == null means "use my registered address" (the ILAN row then shares the user's ADRES). */
    public record NewListing(IlanTipi tip, int kategoriId, String baslik, String aciklama, BigDecimal fiyat,
                             Address address, ListingDetails details, List<Photo> photos) {
    }

    static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
