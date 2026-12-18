package tr.pazartr.service;

import java.util.ArrayList;
import java.util.List;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.Models.Category;

/** Category tree (shared by wizard, search and admin). */
public final class CategoryService {

    private final Database db;

    public CategoryService(Database db) {
        this.db = db;
    }

    /** Whole tree in depth-first order, each node with its root id and full path. */
    public List<Category> tree() {
        TableData t = db.table("""
                WITH RECURSIVE agac AS (
                    SELECT kategoriid, ustkategoriid, kategoriadi, kategoriid AS kok,
                           kategoriadi::text AS yol, 0 AS derinlik, ARRAY[kategoriadi::text] AS sira
                    FROM kategori WHERE ustkategoriid IS NULL
                    UNION ALL
                    SELECT k.kategoriid, k.ustkategoriid, k.kategoriadi, a.kok,
                           a.yol || ' > ' || k.kategoriadi, a.derinlik + 1, a.sira || k.kategoriadi::text
                    FROM kategori k JOIN agac a ON k.ustkategoriid = a.kategoriid
                )
                SELECT kategoriid, ustkategoriid, kategoriadi, kok, yol, derinlik
                FROM agac ORDER BY sira
                """);
        List<Category> out = new ArrayList<>(t.size());
        for (Object[] r : t.rows()) {
            out.add(new Category((Integer) r[0], (Integer) r[1], (String) r[2], (Integer) r[3], (String) r[4],
                    (Integer) r[5]));
        }
        return out;
    }

    /** Menu 4.1: new main (parentId == null) or sub category. */
    public int add(Integer parentId, String name) {
        if (Models.blank(name)) throw new BusinessException("Kategori adı boş olamaz.");
        return db.read(c -> Database.queryInt(c,
                "INSERT INTO kategori (ustkategoriid, kategoriadi) VALUES (?, ?) RETURNING kategoriid",
                parentId, name.strip()));
    }
}
