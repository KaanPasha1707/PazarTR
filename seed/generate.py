#!/usr/bin/env python3
"""
PazarTR synthetic data generator (Kaan, Workflow B2).

Generates a consistent data set (every CHECK/FK/trigger rule of db/*.sql holds) and bulk-loads
it with PostgreSQL COPY: users, stores, wallets + movements, listings with subtypes, photos,
price history, favourites, orders in every state with escrow/cargo rows, notifications,
messages and >= 250,000 ILAN_GORUNTULENME_LOG rows.

Usage
  docker compose --profile tools run --rm seed                 # inside Docker (recommended)
  python seed/generate.py --data-dir data                     # local, needs `pip install -r seed/requirements.txt`
  python seed/generate.py --emit-csv out/                     # no database: write CSV files only

Addresses come from data/adres.csv (PTT il/ilçe/mahalle list, columns il;ilce;mahalle), or the
small data/adres_ornek.csv sample until that file exists.
"""
from __future__ import annotations

import argparse
import base64
import bisect
import csv
import hashlib
import itertools
import os
import random
import sys
import time
import unicodedata
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path

# ----------------------------------------------------------------------------- reference data
# Must match db/04_reference_data.sql (leaf categories only; root 1/2/3 = Vasita/Emlak/IkinciEl)
LEAF_CATEGORIES = {
    "Vasita": {11: "Sedan", 12: "Hatchback", 13: "Station Wagon", 14: "SUV", 15: "Motosiklet", 16: "Panelvan"},
    "Emlak": {21: "Daire", 22: "Müstakil Ev", 23: "Villa", 25: "Dükkan", 26: "Ofis", 27: "Arsa"},
    "IkinciEl": {31: "Cep Telefonu", 32: "Bilgisayar", 33: "Televizyon", 34: "Oyun Konsolu", 36: "Mobilya",
                 37: "Beyaz Eşya", 39: "Bisiklet", 40: "Giyim & Aksesuar", 41: "Kitap, Müzik & Hobi"},
}

SEED_PASSWORD = "Pazar123!"

FIRST_NAMES = ("Ahmet Mehmet Mustafa Ali Hüseyin Hasan İbrahim Murat Ömer Yusuf Emre Burak Can Kaan Nuh Eren "
               "Berk Onur Serkan Volkan Cem Deniz Kerem Arda Tolga Furkan Enes Oğuz Selim Barış "
               "Ayşe Fatma Emine Hatice Zeynep Elif Merve Büşra Esra Seda Derya Gizem Ece Selin İrem "
               "Damla Buse Melis Ceren Aslı Pınar Gamze Tuğba Sevgi Yasemin Nur Ebru Özge Dilara Ezgi").split()
LAST_NAMES = ("Yılmaz Kaya Demir Şahin Çelik Yıldız Yıldırım Öztürk Aydın Özdemir Arslan Doğan Kılıç Aslan "
              "Çetin Kara Koç Kurt Özkan Şimşek Polat Özcan Korkmaz Çakır Erdoğan Yavuz Can Acar Şen Aktaş "
              "Güler Yalçın Güneş Bozkurt Bulut Keskin Ünal Turan Gül Özer Işık Kaplan Avcı Sarı Tekin "
              "Taş Köse Yüksel Ateş Aksoy Zor Sabırer Uçar Toprak Eren Oral Akın").split()
STREETS = ("Atatürk Cumhuriyet İstiklal Gazi Fatih Mimar Sinan Yunus Emre Mevlana Barış Gül Lale Çınar "
           "Papatya Menekşe Kardelen Zambak Akasya Ihlamur Defne Nergis Orkide Sakarya Kıbrıs Hürriyet").split()
EMAIL_DOMAINS = ["gmail.com", "hotmail.com", "outlook.com", "yahoo.com", "icloud.com", "yandex.com"]
# rough population weights; provinces not listed get weight 1
IL_WEIGHTS = {"İstanbul": 40, "Ankara": 14, "İzmir": 11, "Bursa": 7, "Antalya": 6, "Konya": 5, "Adana": 5,
              "Gaziantep": 5, "Şanlıurfa": 4, "Kocaeli": 5, "Mersin": 4, "Diyarbakır": 4, "Hatay": 4,
              "Manisa": 3, "Kayseri": 3, "Samsun": 3, "Balıkesir": 3, "Kahramanmaraş": 2, "Van": 2,
              "Aydın": 2, "Denizli": 2, "Sakarya": 2, "Tekirdağ": 2, "Muğla": 2, "Eskişehir": 2,
              "Mardin": 2, "Malatya": 2, "Trabzon": 2, "Erzurum": 2}

CARS = {  # marka: [(model, base price TL, typical cc)]
    "Renault": [("Clio", 950_000, 1000), ("Megane", 1_250_000, 1300), ("Taliant", 900_000, 1000)],
    "Fiat": [("Egea", 950_000, 1400), ("Doblo", 1_050_000, 1600), ("500", 800_000, 1200)],
    "Volkswagen": [("Golf", 1_650_000, 1500), ("Passat", 2_100_000, 1500), ("Polo", 1_150_000, 1000)],
    "Toyota": [("Corolla", 1_450_000, 1500), ("C-HR", 1_800_000, 1800), ("Yaris", 1_100_000, 1500)],
    "Ford": [("Focus", 1_200_000, 1500), ("Fiesta", 850_000, 1100), ("Kuga", 1_900_000, 1500)],
    "Hyundai": [("i20", 950_000, 1400), ("Tucson", 1_950_000, 1600), ("Elantra", 1_300_000, 1600)],
    "BMW": [("320i", 2_900_000, 1600), ("520d", 3_900_000, 2000), ("X1", 3_100_000, 1500)],
    "Mercedes-Benz": [("C 200", 3_200_000, 1500), ("E 220d", 4_300_000, 2000), ("A 180", 2_200_000, 1300)],
    "Honda": [("Civic", 1_500_000, 1500), ("CR-V", 2_300_000, 1500)],
    "Peugeot": [("208", 1_000_000, 1200), ("3008", 1_850_000, 1500)],
}
MOTORS = {"Honda": [("PCX 125", 140_000, 125), ("CBR 250R", 260_000, 250)],
          "Yamaha": [("NMAX 155", 165_000, 155), ("MT-07", 520_000, 690)],
          "Kawasaki": [("Ninja 400", 420_000, 400)]}
VANS = {"Ford": [("Transit Custom", 1_700_000, 2000)], "Fiat": [("Fiorino", 750_000, 1300)],
        "Renault": [("Kangoo", 900_000, 1500)]}
SECOND_HAND = {  # category id: [(title, base price, desi)]
    31: [("iPhone 13 128 GB", 32_000, 2), ("iPhone 15 Pro 256 GB", 68_000, 2), ("Samsung Galaxy S23", 34_000, 2),
         ("Xiaomi Redmi Note 13", 11_000, 2), ("Samsung Galaxy A54", 15_000, 2)],
    32: [("MacBook Air M2", 42_000, 4), ("Lenovo ThinkPad T14", 28_000, 4), ("Asus ROG Strix G15", 45_000, 6),
         ("HP Pavilion 15", 21_000, 5), ("Monster Abra A5", 30_000, 6)],
    33: [("Samsung 55\" 4K QLED TV", 24_000, 25), ("LG 65\" OLED TV", 58_000, 35), ("Philips 43\" Smart TV", 11_000, 18)],
    34: [("PlayStation 5 + 2 Kol", 21_000, 8), ("Xbox Series S", 12_000, 6), ("Nintendo Switch OLED", 13_500, 4)],
    36: [("3+3+1 Koltuk Takımı", 28_000, 120), ("Masif Yemek Masası 6 Kişilik", 14_000, 80), ("Gardırop 4 Kapaklı", 9_000, 150)],
    37: [("Bosch Bulaşık Makinesi", 13_000, 60), ("Arçelik No-Frost Buzdolabı", 22_000, 120), ("Samsung Çamaşır Makinesi 9 kg", 15_000, 70)],
    39: [("Bianchi Yol Bisikleti", 35_000, 30), ("Salcano Dağ Bisikleti 27.5\"", 12_000, 25), ("Katlanır Şehir Bisikleti", 7_500, 20)],
    40: [("Kışlık Mont (L beden)", 2_200, 3), ("Deri Çanta", 3_500, 2), ("Akıllı Saat", 6_000, 1)],
    41: [("Akustik Gitar", 4_500, 8), ("Plak Koleksiyonu (20 adet)", 6_500, 6), ("Lego Technic Set", 5_200, 5)],
}
CARGO_FIRMS = {"Yurtiçi Kargo": "YK", "Aras Kargo": "AR", "MNG Kargo": "MN", "PTT Kargo": "PT", "Sürat Kargo": "SR"}
HEATING = ["Kombi", "Kombi", "Kombi", "Merkezi", "Yerden Isıtma", "Klima", "Soba"]
MESSAGES_BUYER = ["Merhaba, ilan hâlâ güncel mi?", "Son fiyat nedir?", "Takas düşünür müsünüz?",
                  "Yarın görmeye gelebilir miyim?", "Kargo ile gönderim yapıyor musunuz?",
                  "Faturası ve kutusu var mı?", "Hasar kaydı hakkında bilgi alabilir miyim?",
                  "Aidat dışında ek masraf var mı?", "Pazarlık payı var mı?"]
MESSAGES_SELLER = ["Merhaba, evet güncel.", "Ciddi alıcıya küçük bir indirim yapabilirim.",
                   "Takas düşünmüyorum, teşekkürler.", "Akşam 18:00'den sonra uygunum.",
                   "Evet, Param Güvende ile kargo gönderebilirim.", "Faturası ve kutusu mevcut.",
                   "Tüm bilgiler ilanda yazıyor.", "Fiyat sabittir, kusura bakmayın."]


# ----------------------------------------------------------------------------- helpers
def money(x: float) -> Decimal:
    return Decimal(str(round(x, 2))).quantize(Decimal("0.01"))


def round_price(x: float) -> Decimal:
    """Human-looking prices: 12_500, 1_250_000 ..."""
    if x >= 1_000_000:
        step = 10_000
    elif x >= 100_000:
        step = 1_000
    elif x >= 10_000:
        step = 250
    elif x >= 1_000:
        step = 50
    else:
        step = 5
    return Decimal(max(step, int(round(x / step)) * step)).quantize(Decimal("0.01"))


def ascii_slug(s: str) -> str:
    s = s.replace("ı", "i").replace("İ", "I").replace("ş", "s").replace("ğ", "g")
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode()
    return "".join(ch for ch in s.lower() if ch.isalnum())


def rand_between(a: datetime, b: datetime) -> datetime:
    if b <= a:
        return a
    return a + timedelta(seconds=random.uniform(0, (b - a).total_seconds()))


def password_hash(password: str) -> str:
    salt = b"PazarTR-seed-01"
    h = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 100_000, 32)
    return f"pbkdf2_sha256$100000${base64.b64encode(salt).decode()}${base64.b64encode(h).decode()}"


def load_addresses(data_dir: Path) -> tuple[list[tuple[str, str, str]], str]:
    for name in ("adres.csv", "adres_ornek.csv"):
        p = data_dir / name
        if p.is_file():
            with p.open(encoding="utf-8-sig", newline="") as f:
                sample = f.read(4096)
                f.seek(0)
                delim = ";" if sample.count(";") >= sample.count(",") else ","
                reader = csv.reader(f, delimiter=delim)
                header = [ascii_slug(h) for h in next(reader)]
                try:
                    i_il, i_ilce, i_mah = header.index("il"), header.index("ilce"), header.index("mahalle")
                except ValueError:
                    sys.exit(f"{p}: header must contain il, ilce, mahalle columns (found {header})")
                rows = [(r[i_il].strip(), r[i_ilce].strip(), r[i_mah].strip())
                        for r in reader if len(r) > max(i_il, i_ilce, i_mah) and r[i_mah].strip()]
            if rows:
                return rows, str(p)
    sys.exit(f"No address file in {data_dir} (expected adres.csv or adres_ornek.csv)")


# ----------------------------------------------------------------------------- model
@dataclass
class Table:
    name: str
    columns: list[str]
    rows: list[tuple] = field(default_factory=list)


@dataclass
class Listing:
    id: int
    owner: int
    tip: str
    kategori: int
    created: datetime
    price: Decimal
    end: datetime                       # until when it was visible (sale / passivation / now)
    durum: str = "Yayinda"
    pg: bool = False
    changes: list = field(default_factory=list)   # [(time, old, new)]
    sold_at: datetime | None = None
    order_state: str | None = None


class Generator:
    def __init__(self, args, addresses, start_ids):
        self.a = args
        # --now pins "today" so a bundled CSV set is reproducible; the Java loader later shifts every
        # timestamp by (load time - this anchor), so "last 30 days" reports always have data.
        self.now = (datetime.fromisoformat(args.now).astimezone(timezone.utc) if getattr(args, "now", None)
                    else datetime.now(timezone.utc)).replace(microsecond=0)
        self.addr_rows = addresses
        provinces = sorted({r[0] for r in addresses})
        self.by_il = {il: [r for r in addresses if r[0] == il] for il in provinces}
        self.provinces = provinces
        self.il_weights = list(itertools.accumulate(IL_WEIGHTS.get(il, 1) for il in provinces))
        self.ids = dict(start_ids)
        self.t = {n: Table(n, c) for n, c in [
            ("adres", ["adresid", "il", "ilce", "mahalle", "acikadres"]),
            ("kullanici", ["kullaniciid", "adresid", "ad", "soyad", "email", "telefon", "sifrehash", "kayittarihi", "rol"]),
            ("magaza", ["magazaid", "kullaniciid", "ticariunvan", "vergino", "vergidairesi", "pakettipi", "acilistarihi"]),
            ("kullanici_cuzdan", ["cuzdanid", "kullaniciid", "bakiye", "guncellenmezamani"]),
            ("ilan", ["ilanid", "kullaniciid", "kategoriid", "adresid", "ilantipi", "baslik", "aciklama", "fiyat", "durum", "olusturmatarihi"]),
            ("vasita_ilani", ["ilanid", "marka", "model", "modelyili", "kilometre", "yakittipi", "vitestipi", "kasatipi", "motorhacmi", "hasarkayditl"]),
            ("emlak_ilani", ["ilanid", "islemtipi", "metrekarenet", "odasayisi", "binayasi", "bulundugukat", "isitmatipi", "aidat"]),
            ("ikinci_el_ilani", ["ilanid", "urundurumu", "garantivarmi", "kargodesi", "paramguvendeaktifmi"]),
            ("ilan_fotograf", ["ilanid", "sirano", "fotourl", "vitrinmi"]),
            ("fiyat_gecmisi", ["gecmisid", "ilanid", "eskifiyat", "yenifiyat", "degisimtarihi"]),
            ("favori_listesi", ["kullaniciid", "ilanid", "eklenmetarihi"]),
            ("siparis", ["siparisid", "ilanid", "aliciid", "teslimattipi", "toplamtutar", "siparisdurumu", "siparistarihi"]),
            ("havuz_hesabi", ["havuzid", "siparisid", "blokezamani", "cozulmezamani", "durum"]),
            ("kargo_takip", ["kargoid", "siparisid", "kargofirmasi", "takipkodu", "kargodurumu", "gonderimtarihi", "teslimtarihi"]),
            ("cuzdan_hareketi", ["hareketid", "cuzdanid", "siparisid", "harekettipi", "tutar", "islemzamani"]),
            ("bildirim", ["bildirimid", "kullaniciid", "ilanid", "bildirimtipi", "mesaj", "olusturmazamani", "okundumu"]),
            ("mesaj", ["mesajid", "ilanid", "gondericiid", "aliciid", "icerik", "gonderimzamani", "okundumu"]),
            ("ilan_goruntulenme_log", ["logid", "ilanid", "kullaniciid", "cihaztipi", "goruntulenmezamani"]),
        ]}
        self.users = []          # (id, adresid, kayit, rol, il)
        self.user_addr_il = {}
        self.wallet = {}         # user id -> cuzdan id
        self.listings: list[Listing] = []
        self.movements = []      # (user, siparis|None, tip, tutar, time)
        self.phone = itertools.count(5_320_000_001)
        self.tax_no = itertools.count(3_100_000_001)
        self.emails = set()

    def next_id(self, table):
        self.ids[table] += 1
        return self.ids[table]

    def add(self, table, row):
        self.t[table].rows.append(row)

    # ------------------------------------------------------------------ addresses
    def pick_il(self):
        x = random.uniform(0, self.il_weights[-1])
        return self.provinces[bisect.bisect_left(self.il_weights, x)]

    def new_address(self, il=None):
        il = il if il in self.by_il else self.pick_il()
        _, ilce, mah = random.choice(self.by_il[il])
        acik = f"{random.choice(STREETS)} Sk. No:{random.randint(1, 180)}"
        if random.random() < 0.7:
            acik += f" D:{random.randint(1, 30)}"
        aid = self.next_id("adres")
        self.add("adres", (aid, il, ilce, mah, acik))
        return aid, il

    # ------------------------------------------------------------------ users
    def gen_users(self):
        n = self.a.users
        n_store = max(3, n // 50)
        pw = password_hash(SEED_PASSWORD)
        demo = [("Demo", "Alıcı", "demo.alici@pazartr.com", "Bireysel"),
                ("Demo", "Satıcı", "demo.satici@pazartr.com", "Bireysel"),
                ("Demo", "Mağaza", "demo.magaza@pazartr.com", "Magaza")]
        for i in range(n):
            if i < len(demo):
                ad, soyad, email, rol = demo[i]
            else:
                ad, soyad = random.choice(FIRST_NAMES), random.choice(LAST_NAMES)
                rol = "Magaza" if i < n_store + len(demo) else "Bireysel"
                base = f"{ascii_slug(ad)}.{ascii_slug(soyad)}"
                email = f"{base}{random.randint(1, 999)}@{random.choice(EMAIL_DOMAINS)}"
                while email in self.emails:
                    email = f"{base}{random.randint(1, 99999)}@{random.choice(EMAIL_DOMAINS)}"
            self.emails.add(email)
            aid, il = self.new_address()
            uid = self.next_id("kullanici")
            kayit = self.now - timedelta(days=random.uniform(400, 900)) if i < len(demo) \
                else self.now - timedelta(days=random.uniform(20, 900))
            self.add("kullanici", (uid, aid, ad, soyad, email, f"0{next(self.phone)}", pw, kayit, rol))
            self.users.append((uid, aid, kayit, rol, il))
            self.user_addr_il[uid] = (aid, il)
            if rol == "Magaza":
                mid = self.next_id("magaza")
                unvan = f"{soyad} {random.choice(['Otomotiv', 'Emlak', 'Elektronik', 'Ticaret', 'Mobilya', 'Teknoloji'])} " \
                        f"{random.choice(['Ltd. Şti.', 'A.Ş.', 'Tic.'])}"
                self.add("magaza", (mid, uid, unvan, str(next(self.tax_no)), f"{il} Vergi Dairesi",
                                    random.choice(["Temel", "Standart", "Standart", "Premium"]),
                                    (kayit + timedelta(days=random.uniform(0, 10))).date()))
        self.buyers = [u for u in self.users if u[3] == "Bireysel"]
        self.demo_buyer = self.users[0][0]

    # ------------------------------------------------------------------ listings
    def gen_listings(self):
        sellers = [u for u in self.users if u[0] != self.demo_buyer]
        weights = list(itertools.accumulate(10 if u[3] == "Magaza" else 1 for u in sellers))
        mix = [("Vasita", 0.30), ("Emlak", 0.25), ("IkinciEl", 0.45)]
        year_start = self.now - timedelta(days=365)
        for _ in range(self.a.listings):
            seller = sellers[bisect.bisect_left(weights, random.uniform(0, weights[-1]))]
            uid, uaddr, kayit, rol, uil = seller
            tip = random.choices([m[0] for m in mix], [m[1] for m in mix])[0]
            kat = random.choice(list(LEAF_CATEGORIES[tip]))
            created = rand_between(max(kayit, year_start), self.now - timedelta(hours=2))
            if tip == "Emlak" or random.random() < 0.4:
                adres_id, il = self.new_address(uil if random.random() < 0.7 else None)
            else:
                adres_id, il = uaddr, uil
            lid = self.next_id("ilan")
            title, desc, price = self.subtype(lid, tip, kat, il)
            L = Listing(lid, uid, tip, kat, created, price, self.now)
            if tip == "IkinciEl":
                L.pg = self.t["ikinci_el_ilani"].rows[-1][4]
            self.listings.append(L)
            self.add("ilan", [lid, uid, kat, adres_id, tip, title, desc, None, "Yayinda", created])
            for s in range(1, random.choice([1, 2, 3, 3, 4, 5]) + 1):
                self.add("ilan_fotograf", (lid, s, f"https://picsum.photos/seed/pazartr-{lid}-{s}/800/600", s == 1))

    def subtype(self, lid, tip, kat, il):
        if tip == "Vasita":
            src = MOTORS if kat == 15 else VANS if kat == 16 else CARS
            marka = random.choice(list(src))
            model, base, cc = random.choice(src[marka])
            year = random.randint(2008, self.now.year)
            age = self.now.year - year
            km = max(0, int(random.gauss(17_000, 6_000) * age)) if age else random.randint(0, 3_000)
            hasar = 0 if random.random() < 0.55 else random.choice([5_000, 12_000, 25_000, 40_000, 80_000])
            price = base * (0.9 ** age) * (1 - min(km, 300_000) / 1_500_000) - hasar * 0.6
            yakit = random.choice(["Benzin", "Dizel", "Dizel", "LPG", "Hibrit"]) if kat != 15 else "Benzin"
            vites = random.choice(["Manuel", "Otomatik", "Otomatik", "Yarı Otomatik"]) if kat != 15 else "Manuel"
            kasa = LEAF_CATEGORIES["Vasita"][kat]
            self.add("vasita_ilani", (lid, marka, model, year, km, yakit, vites, kasa,
                                      cc if random.random() < 0.9 else None, money(hasar)))
            title = f"{'Sahibinden' if random.random() < .5 else 'Galeriden'} {year} {marka} {model} {vites}"
            desc = (f"{year} model {marka} {model}, {km:,} km. {yakit} / {vites}. "
                    + ("Hasar kaydı yok, boyasız. " if hasar == 0 else f"{hasar:,} TL hasar kaydı mevcut. ")
                    + "Bakımları yetkili serviste yapıldı.").replace(",", ".")
            return title, desc, round_price(max(price, base * 0.15))
        if tip == "Emlak":
            islem = "Kiralik" if random.random() < 0.35 else "Satilik"
            factor = {"İstanbul": 2.2, "Ankara": 1.2, "İzmir": 1.6, "Antalya": 1.5, "Muğla": 1.8}.get(il, 0.9)
            if kat == 27:   # arsa
                m2, oda, yas, katno, isitma = random.randint(250, 2500), "Yok", 0, "Yok", "Yok"
                base = m2 * random.uniform(2_000, 9_000) * factor
                aidat = None
            else:
                m2 = random.randint(55, 400) if kat in (22, 23) else random.randint(45, 220)
                oda = "1+0" if kat in (25, 26) else random.choice(["1+1", "2+1", "2+1", "3+1", "3+1", "3+1", "4+1", "5+1"])
                yas = random.randint(0, 40)
                katno = random.choice(["Bahçe Katı", "Giriş", "1", "2", "3", "4", "5", "7", "10", "Çatı Katı"])
                isitma = random.choice(HEATING)
                base = m2 * random.uniform(25_000, 55_000) * factor * (1 - yas / 120)
                aidat = money(random.choice([0, 250, 500, 750, 1_000, 1_500, 2_500])) if kat in (21, 25, 26) else None
            price = base if islem == "Satilik" else max(4_000, base / 230)
            self.add("emlak_ilani", (lid, islem, m2, oda, yas, katno, isitma, aidat))
            word = LEAF_CATEGORIES["Emlak"][kat]
            title = f"{il}'de {islem.replace('Satilik', 'Satılık').replace('Kiralik', 'Kiralık')} {oda if oda != 'Yok' else ''} {m2} m² {word}".replace("  ", " ")
            desc = f"{m2} m² net, {oda} {word.lower()}. Bina yaşı {yas}. Isıtma: {isitma}. Ulaşıma yakın, temiz kullanılmış."
            return title, desc, round_price(price)
        name, base, desi = random.choice(SECOND_HAND[kat])
        durum = "Sifir" if random.random() < 0.15 else "IkinciEl"
        pg = random.random() < 0.85
        self.add("ikinci_el_ilani", (lid, durum, durum == "Sifir" or random.random() < 0.3, money(desi), pg))
        price = base * (1.0 if durum == "Sifir" else random.uniform(0.55, 0.9))
        title = f"{'Sıfır ' if durum == 'Sifir' else 'Temiz '}{name}"
        desc = f"{name}. {'Kutusu açılmamış, faturalı.' if durum == 'Sifir' else 'Az kullanıldı, sorunsuz çalışıyor.'}" \
               f"{' Param Güvende ile satın alabilirsiniz.' if pg else ' Sadece elden satış.'}"
        return title, desc, round_price(price)

    # ------------------------------------------------------------------ fate: orders, sold, passive
    def gen_fates_and_orders(self):
        buyers = [u for u in self.buyers]
        for L in self.listings:
            r = random.random()
            if L.tip == "IkinciEl" and L.pg and r < 0.32 and self.now - L.created > timedelta(hours=8):
                self.make_order(L, random.choice(buyers))
            elif L.tip != "IkinciEl" and r < 0.12:
                L.durum = "Satildi"
                L.end = L.sold_at = rand_between(L.created + timedelta(days=1), self.now)
            elif r > 0.93:
                L.durum = "Pasif"
                L.end = rand_between(L.created + timedelta(days=1), self.now)
        # demo buyer: a few orders in the interesting states
        open_pg = [L for L in self.listings if L.tip == "IkinciEl" and L.pg and L.order_state is None
                   and L.durum == "Yayinda" and L.owner != self.demo_buyer]
        for state in ["Odendi_TeslimBekliyor", "Kargolandi", "TeslimEdildi", "Tamamlandi"]:
            if open_pg:
                L = open_pg.pop()
                self.make_order(L, next(u for u in self.users if u[0] == self.demo_buyer), forced=state)

    def make_order(self, L: Listing, buyer, forced=None):
        if buyer[0] == L.owner:
            return
        start = max(L.created + timedelta(hours=6), buyer[2])
        if start >= self.now - timedelta(hours=1):
            return
        sip = rand_between(start, self.now - timedelta(hours=1)) if not forced else \
            self.now - timedelta(days={"Odendi_TeslimBekliyor": 1, "Kargolandi": 3, "TeslimEdildi": 6, "Tamamlandi": 20}[forced])
        if sip < start:
            return
        teslimat = "Kargo" if (random.random() < 0.75 or forced in ("Kargolandi", "TeslimEdildi")) else "Elden"
        state = forced or random.choices(["Tamamlandi", "Iptal", "Kargolandi", "TeslimEdildi", "Odendi_TeslimBekliyor"],
                                         [60, 8, 10, 6, 16])[0]
        if teslimat == "Elden" and state in ("Kargolandi", "TeslimEdildi"):
            state = "Tamamlandi"
        gonderim = sip + timedelta(hours=random.uniform(2, 72)) if teslimat == "Kargo" else None
        teslim = gonderim + timedelta(days=random.uniform(1, 4)) if gonderim else None
        if state == "Tamamlandi":
            cozulme = (teslim if teslim else sip) + timedelta(hours=random.uniform(1, 60))
        elif state == "Iptal":
            cozulme = sip + timedelta(days=random.uniform(1, 10))
        else:
            cozulme = None
        # downgrade states whose events would be in the future
        if state == "Tamamlandi" and cozulme > self.now:
            state, cozulme = ("TeslimEdildi" if teslimat == "Kargo" else "Odendi_TeslimBekliyor"), None
        if state == "Iptal" and cozulme > self.now:
            state, cozulme = "Odendi_TeslimBekliyor", None
        if state == "TeslimEdildi" and teslim > self.now:
            state = "Kargolandi"
        if state == "Kargolandi" and gonderim > self.now:
            state = "Odendi_TeslimBekliyor"

        sid = self.next_id("siparis")
        self.add("siparis", (sid, L.id, buyer[0], teslimat, L.price, state, sip))
        havuz = {"Tamamlandi": "SaticiyaAktarildi", "Iptal": "AliciyaIadeEdildi"}.get(state, "Blokede")
        self.add("havuz_hesabi", (self.next_id("havuz_hesabi"), sid, sip, cozulme, havuz))
        shipped = state in ("Kargolandi", "TeslimEdildi", "Tamamlandi") or (state == "Iptal" and random.random() < 0.4)
        if teslimat == "Kargo" and shipped and gonderim <= self.now:
            firm = random.choice(list(CARGO_FIRMS))
            if state in ("TeslimEdildi", "Tamamlandi"):
                kd, td = "TeslimEdildi", min(teslim, cozulme or teslim)
            else:
                kd, td = random.choice(["Yolda", "DagitimaCikti"]), None
            kid = self.next_id("kargo_takip")
            self.add("kargo_takip", (kid, sid, firm, f"{CARGO_FIRMS[firm]}{7_000_000_000 + kid}", kd, gonderim, td))
        self.movements.append((buyer[0], sid, "Bloke", L.price, sip))
        if state == "Tamamlandi":
            self.movements.append((L.owner, sid, "SaticiyaAktarim", L.price, cozulme))
        if state == "Iptal":
            self.movements.append((buyer[0], sid, "Iade", L.price, cozulme))
        L.order_state = state
        L.sold_at = sip
        if state != "Iptal":
            L.durum, L.end = "Satildi", sip
        # the buyer looked at it before buying
        for _ in range(random.randint(1, 4)):
            self.views_extra.append((L.id, buyer[0], rand_between(max(L.created, sip - timedelta(days=5)), sip)))

    # ------------------------------------------------------------------ price history
    def gen_price_history(self):
        for L in self.listings:
            k = random.choices([0, 1, 2, 3], [70, 19, 8, 3])[0]
            if k == 0:
                continue
            latest = L.sold_at or L.end
            if latest - L.created < timedelta(days=2):
                continue
            times = sorted(rand_between(L.created + timedelta(days=1), latest - timedelta(hours=1)) for _ in range(k))
            # walk backwards from the current price
            prices = [L.price]
            for _ in times:
                drop = random.random() < 0.8
                f = random.uniform(1.03, 1.18) if drop else random.uniform(0.88, 0.97)
                prev = round_price(float(prices[0]) * f)
                if prev == prices[0]:
                    prev = prices[0] + Decimal("5.00")
                prices.insert(0, prev)
            for t, old, new in zip(times, prices, prices[1:]):
                L.changes.append((t, old, new))
                self.add("fiyat_gecmisi", (self.next_id("fiyat_gecmisi"), L.id, old, new, t))

    # ------------------------------------------------------------------ favourites + notifications
    def gen_favorites(self):
        by_id = {L.id: L for L in self.listings}
        ids = [L.id for L in self.listings]
        for (uid, _, kayit, rol, _) in self.users:
            n = random.choice([0, 0, 1, 2, 3, 5, 8, 12]) if uid != self.demo_buyer else 15
            for lid in set(random.sample(ids, min(n, len(ids)))):
                L = by_id[lid]
                if L.owner == uid:
                    continue
                t = rand_between(max(L.created, kayit), L.end)
                self.add("favori_listesi", (uid, lid, t))
                for (ct, old, new) in L.changes:
                    if ct > t:
                        verb = "düştü" if new < old else "yükseldi"
                        self.notify(uid, lid, "FiyatDegisti",
                                    f'"{self.title(lid)[:120]}" ilanının fiyatı {old} TL\'den {new} TL\'ye {verb}.', ct)
                if L.sold_at and L.sold_at > t:
                    self.notify(uid, lid, "IlanSatildi", f'Favorinizdeki "{self.title(lid)[:150]}" ilanı satıldı.', L.sold_at)
                if L.durum == "Pasif" and L.end > t:
                    self.notify(uid, lid, "IlanYayindanKalkti",
                                f'Favorinizdeki "{self.title(lid)[:150]}" ilanı yayından kaldırıldı.', L.end)

    def title(self, lid):
        return self._titles[lid]

    def notify(self, uid, lid, tip, msg, t):
        read = (self.now - t) > timedelta(days=random.uniform(1, 20))
        self.add("bildirim", (self.next_id("bildirim"), uid, lid, tip, msg, t, read))

    # ------------------------------------------------------------------ wallets
    def gen_wallets(self):
        per_user = {}
        for (u, sid, tip, amt, t) in self.movements:
            per_user.setdefault(u, []).append((u, sid, tip, amt, t))
        top_ups = []
        for (uid, _, kayit, rol, _) in self.users:
            mv = sorted(per_user.get(uid, []), key=lambda m: m[4])
            # top up before each purchase so the balance never goes negative
            bal = Decimal("0")
            for (u, sid, tip, amt, t) in mv:
                if tip == "Bloke" and bal < amt:
                    need = amt - bal + round_price(random.uniform(0, 3_000))
                    tt = rand_between(max(kayit, t - timedelta(days=3)), t - timedelta(minutes=5))
                    top_ups.append((uid, None, "Yukleme", need, tt))
                    bal += need
                bal += -amt if tip == "Bloke" else amt
            if not mv and random.random() < 0.35:
                amt = round_price(random.uniform(200, 20_000))
                top_ups.append((uid, None, "Yukleme", amt, rand_between(kayit, self.now)))
        if self.demo_buyer:
            top_ups.append((self.demo_buyer, None, "Yukleme", Decimal("250000.00"), self.now - timedelta(days=30)))
        all_mv = sorted(self.movements + top_ups, key=lambda m: m[4])
        balance = {}
        for (uid, _, _, _, _) in self.users:
            self.wallet[uid] = self.next_id("kullanici_cuzdan")
        for (u, sid, tip, amt, t) in all_mv:
            balance[u] = balance.get(u, Decimal("0")) + (-amt if tip == "Bloke" else amt)
            assert balance[u] >= 0, (u, tip, amt)
            self.add("cuzdan_hareketi", (self.next_id("cuzdan_hareketi"), self.wallet[u], sid, tip, amt, t))
        last = {u: t for (u, _, _, _, t) in all_mv}
        for (uid, _, kayit, _, _) in self.users:
            self.add("kullanici_cuzdan", (self.wallet[uid], uid, balance.get(uid, Decimal("0.00")), last.get(uid, kayit)))

    # ------------------------------------------------------------------ messages
    def gen_messages(self):
        users = [u for u in self.users]
        for _ in range(self.a.conversations):
            L = random.choice(self.listings)
            buyer = random.choice(users)
            if buyer[0] == L.owner:
                continue
            t = rand_between(max(L.created, buyer[2]), L.end)
            for k in range(random.randint(1, 6)):
                frm, to = (buyer[0], L.owner) if k % 2 == 0 else (L.owner, buyer[0])
                text = random.choice(MESSAGES_BUYER if k % 2 == 0 else MESSAGES_SELLER)
                t = t + timedelta(minutes=random.uniform(3, 600))
                if t > self.now:
                    break
                self.add("mesaj", (self.next_id("mesaj"), L.id, frm, to, text, t, (self.now - t) > timedelta(hours=12)))

    # ------------------------------------------------------------------ view log (>= 250k rows)
    def gen_views(self):
        n = self.a.log_rows
        user_ids = [u[0] for u in self.users]
        # popularity: heavy tailed, scaled by how long the listing was visible
        w = []
        for L in self.listings:
            days = max(0.2, (L.end - L.created).total_seconds() / 86400)
            pop = random.lognormvariate(0, 1.0) * (1.6 if L.changes else 1.0)
            w.append(pop * days ** 0.8)
        cum = list(itertools.accumulate(w))
        picks = random.choices(range(len(self.listings)), cum_weights=cum, k=n - len(self.views_extra))
        devices = ["Mobil"] * 6 + ["Masaustu"] * 3 + ["Tablet"]
        rows = self.t["ilan_goruntulenme_log"].rows
        drops = {L.id: [c[0] for c in L.changes if c[2] < c[1]] for L in self.listings if L.changes}
        for i in picks:
            L = self.listings[i]
            uid = random.choice(user_ids)
            if uid == L.owner:
                uid = user_ids[(user_ids.index(uid) + 1) % len(user_ids)]
            t = rand_between(L.created, L.end)
            d = drops.get(L.id)
            if d and random.random() < 0.35:       # price drops attract views for ~7 days
                dt = random.choice(d)
                t = min(L.end, dt + timedelta(days=random.triangular(0, 7, 0.5)))
            rows.append((self.next_id("ilan_goruntulenme_log"), L.id, uid, random.choice(devices), t))
        for (lid, uid, t) in self.views_extra:
            rows.append((self.next_id("ilan_goruntulenme_log"), lid, uid, random.choice(devices), t))

    # ------------------------------------------------------------------ run
    def run(self):
        self.views_extra = []
        t0 = time.time()
        self.gen_users()
        self.gen_listings()
        self._titles = {r[0]: r[5] for r in self.t["ilan"].rows}
        self.gen_fates_and_orders()
        self.gen_price_history()
        by_id = {L.id: L for L in self.listings}
        for row in self.t["ilan"].rows:        # final price + status
            L = by_id[row[0]]
            row[7] = L.price
            row[8] = L.durum
        self.t["ilan"].rows = [tuple(r) for r in self.t["ilan"].rows]
        self.gen_favorites()
        self.gen_wallets()
        self.gen_messages()
        self.gen_views()
        # a handful of random offsets (favourites / notifications / views after a late event) can land
        # a few hours after "now"; min(t, now) is monotonic, so every before/after relation still holds
        for t in self.t.values():
            t.rows = [tuple(min(v, self.now) if isinstance(v, datetime) and v > self.now else v for v in r)
                      for r in t.rows]
        print(f"generated in {time.time() - t0:.1f}s:", file=sys.stderr)
        for t in self.t.values():
            print(f"  {t.name:<24}{len(t.rows):>9,}", file=sys.stderr)
        return self.t


# ----------------------------------------------------------------------------- output
LOAD_ORDER = ["adres", "kullanici", "magaza", "kullanici_cuzdan", "ilan", "vasita_ilani", "emlak_ilani",
              "ikinci_el_ilani", "ilan_fotograf", "fiyat_gecmisi", "favori_listesi", "siparis", "havuz_hesabi",
              "kargo_takip", "cuzdan_hareketi", "bildirim", "mesaj", "ilan_goruntulenme_log"]
ID_COLS = {"adres": "adresid", "kullanici": "kullaniciid", "magaza": "magazaid", "kullanici_cuzdan": "cuzdanid",
           "ilan": "ilanid", "fiyat_gecmisi": "gecmisid", "siparis": "siparisid", "havuz_hesabi": "havuzid",
           "kargo_takip": "kargoid", "cuzdan_hareketi": "hareketid", "bildirim": "bildirimid", "mesaj": "mesajid",
           "ilan_goruntulenme_log": "logid"}


def emit_csv(tables, out: Path, anchor: datetime | None = None, gz: bool = False):
    """One CSV per table (NN_table.csv[.gz]) + manifest.properties with the time anchor."""
    import gzip
    import io
    out.mkdir(parents=True, exist_ok=True)
    for i, name in enumerate(LOAD_ORDER):
        t = tables[name]
        path = out / f"{i:02d}_{name}.csv{'.gz' if gz else ''}"
        raw = gzip.GzipFile(str(path), "wb", compresslevel=9, mtime=0) if gz else path.open("wb")
        with raw, io.TextIOWrapper(raw, encoding="utf-8", newline="") as f:
            w = csv.writer(f, lineterminator="\n")
            w.writerow(t.columns)
            for r in t.rows:
                w.writerow(["" if v is None else v.isoformat() if isinstance(v, datetime) else v for v in r])
    if anchor is not None:
        (out / "manifest.properties").write_text(
            "# Written by seed/generate.py. anchor = the generator's 'now'.\n"
            f"anchor={anchor.isoformat()}\n"
            f"tables={','.join(LOAD_ORDER)}\n"
            f"gzip={'true' if gz else 'false'}\n", encoding="utf-8")
    print(f"CSV files written to {out}", file=sys.stderr)


def connect():
    try:
        import psycopg
    except ImportError:
        sys.exit("psycopg is not installed: pip install -r seed/requirements.txt  (or use docker compose)")
    env = os.environ
    return psycopg.connect(host=env.get("PGHOST", "localhost"), port=env.get("PGPORT", "5432"),
                           dbname=env.get("PGDATABASE", "pazartr"), user=env.get("PGUSER", "pazartr"),
                           password=env.get("PGPASSWORD", "pazartr"),
                           autocommit=True)   # conn.transaction() below is then a real BEGIN ... COMMIT


def current_max_ids(conn):
    with conn.cursor() as cur:
        out = {}
        for t, c in ID_COLS.items():
            cur.execute(f"SELECT coalesce(max({c}), 0) FROM {t}")
            out[t] = cur.fetchone()[0]
        cur.execute("SELECT count(*) FROM ilan")
        if cur.fetchone()[0] > 0:
            sys.exit("Database already has listings. Reset first:  docker compose down -v && docker compose up -d db")
        return out


def load(conn, tables):
    t0 = time.time()
    with conn.transaction():          # one transaction: the deferred "total specialization" check passes at COMMIT
        with conn.cursor() as cur:
            for name in LOAD_ORDER:
                t = tables[name]
                t1 = time.time()
                with cur.copy(f"COPY {name} ({', '.join(t.columns)}) FROM STDIN") as cp:
                    for r in t.rows:
                        cp.write_row(r)
                print(f"  COPY {name:<24}{len(t.rows):>9,} rows  {time.time() - t1:6.2f}s", file=sys.stderr)
            for name, col in ID_COLS.items():
                cur.execute(f"SELECT setval(pg_get_serial_sequence('{name}', '{col}'), "
                            f"(SELECT coalesce(max({col}), 1) FROM {name}))")
    conn.execute("ANALYZE")
    print(f"loaded + analyzed in {time.time() - t0:.1f}s", file=sys.stderr)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--data-dir", default=str(Path(__file__).resolve().parent.parent / "data"))
    p.add_argument("--users", type=int, default=3000)
    p.add_argument("--listings", type=int, default=6000)
    p.add_argument("--conversations", type=int, default=2500)
    p.add_argument("--log-rows", type=int, default=300_000)
    p.add_argument("--seed", type=int, default=42)
    p.add_argument("--emit-csv", metavar="DIR", help="write CSV files instead of loading into PostgreSQL")
    p.add_argument("--gzip", action="store_true", help="with --emit-csv: write .csv.gz files")
    p.add_argument("--now", metavar="ISO", help="pretend 'now' is this time, e.g. 2026-12-01T12:00:00+03:00")
    a = p.parse_args()
    if a.log_rows < 250_000 and not a.emit_csv:
        print("warning: report requires >= 250,000 log rows", file=sys.stderr)
    random.seed(a.seed)
    addresses, src = load_addresses(Path(a.data_dir))
    print(f"addresses: {len(addresses):,} rows from {src}", file=sys.stderr)

    if a.emit_csv:
        # matches db/04_reference_data.sql: admin uses adres 1 / kullanici 1 / cuzdan 1
        start = {t: 0 for t in ID_COLS} | {"adres": 1, "kullanici": 1, "kullanici_cuzdan": 1}
        g = Generator(a, addresses, start)
        emit_csv(g.run(), Path(a.emit_csv), g.now, a.gzip)
        return
    with connect() as conn:
        start = current_max_ids(conn)
        tables = Generator(a, addresses, start).run()
        load(conn, tables)
    print(f"done. Demo logins (password {SEED_PASSWORD}): demo.alici@pazartr.com, demo.satici@pazartr.com, "
          f"demo.magaza@pazartr.com · admin@pazartr.com / Admin123!", file=sys.stderr)


if __name__ == "__main__":
    main()
