package tr.pazartr.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * İl -> İlçe -> Mahalle lookup for the address dropdowns (report 3.2: names come from the PTT
 * list so "Çankaya" / "Cankaya" spelling differences cannot happen).
 *
 * <p>Source: {@code data/adres.csv} (81 il, 973 ilçe, 73,305 mahalle; PTT-based open dataset, MIT,
 * see data/adres.LICENSE). {@code data/adres_ornek.csv} is a small subset used only if it is missing.
 * Expected CSV: header with columns {@code il, ilce, mahalle} (any order, ';' or ',' separated, UTF-8).
 */
public final class AddressCatalog {

    private static final Collator TR = Collator.getInstance(Locale.of("tr", "TR"));

    private final Map<String, Map<String, List<String>>> tree = new TreeMap<>(TR);
    private final String source;

    private AddressCatalog(String source) {
        this.source = source;
    }

    public static AddressCatalog load() {
        for (String name : List.of("adres.csv", "adres_ornek.csv")) {
            for (Path dir : List.of(Path.of("data"), Path.of("..", "data"))) {
                Path p = dir.resolve(name);
                if (Files.isRegularFile(p)) {
                    try {
                        return parse(p);
                    } catch (IOException | RuntimeException e) {
                        System.err.println("Adres listesi okunamadı (" + p + "): " + e.getMessage());
                    }
                }
            }
        }
        // packed inside PazarTR.jar (the normal case for the portable build)
        for (String name : List.of("adres.csv", "adres_ornek.csv")) {
            try (var in = AddressCatalog.class.getResourceAsStream("/data/" + name)) {
                if (in != null) {
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    return parse(text.lines().toList(), "data/" + name + " (PazarTR.jar içinde)");
                }
            } catch (IOException | RuntimeException e) {
                System.err.println("Adres listesi okunamadı (jar): " + e.getMessage());
            }
        }
        return new AddressCatalog("(adres listesi bulunamadı - serbest giriş)");
    }

    static AddressCatalog parse(Path p) throws IOException {
        return parse(Files.readAllLines(p, StandardCharsets.UTF_8), p.toString());
    }

    static AddressCatalog parse(List<String> lines, String sourceName) throws IOException {
        if (lines.isEmpty()) throw new IOException("boş dosya");
        String header = lines.get(0).replace("﻿", "");
        String sep = header.contains(";") ? ";" : ",";
        List<String> cols = new ArrayList<>();
        for (String h : header.split(sep)) cols.add(normalize(h));
        int il = cols.indexOf("il");
        int ilce = cols.indexOf("ilce");
        int mah = cols.indexOf("mahalle");
        if (il < 0 || ilce < 0 || mah < 0) throw new IOException("başlıkta il/ilce/mahalle sütunları yok: " + header);
        AddressCatalog cat = new AddressCatalog(sourceName);
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] f = line.split(sep, -1);
            int max = Math.max(il, Math.max(ilce, mah));
            if (f.length <= max) continue;
            cat.tree.computeIfAbsent(f[il].strip(), k -> new TreeMap<>(TR))
                    .computeIfAbsent(f[ilce].strip(), k -> new ArrayList<>())
                    .add(f[mah].strip());
        }
        cat.tree.values().forEach(m -> m.values().forEach(l -> l.sort(TR)));
        return cat;
    }

    private static String normalize(String h) {
        return h.strip().toLowerCase(Locale.ROOT).replace("ç", "c").replace("ı", "i").replace("i̇", "i")
                .replace("\"", "");
    }

    public boolean isEmpty() {
        return tree.isEmpty();
    }

    public String source() {
        return source;
    }

    public List<String> iller() {
        return new ArrayList<>(tree.keySet());
    }

    public List<String> ilceler(String il) {
        Map<String, List<String>> m = tree.get(il);
        return m == null ? Collections.emptyList() : new ArrayList<>(m.keySet());
    }

    public List<String> mahalleler(String il, String ilce) {
        Map<String, List<String>> m = tree.get(il);
        if (m == null) return Collections.emptyList();
        return m.getOrDefault(ilce, Collections.emptyList());
    }
}
