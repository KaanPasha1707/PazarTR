package tr.pazartr.ui.customer;

import java.awt.BorderLayout;

import javax.swing.JScrollPane;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Customer 2.4 Favorilerim: list, remove, watch price changes. (Kaan, B6) */
public final class FavoritesPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();

    public FavoritesPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        add(Ui.title("Favorilerim"), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        table.onDoubleClick(id -> {
            new ListingDetailDialog(this, ctx, id).setVisible(true);
            Ui.attempt(this, this::refresh);
        });
        add(Ui.row(Ui.button("Favoriden Çıkar", () -> {
            Integer id = table.selectedId();
            if (id != null && Ui.attempt(this, () -> ctx.favorites.remove(ctx.userId(), id))) Ui.attempt(this, this::refresh);
        }), Ui.button("Detay", () -> {
            Integer id = table.selectedId();
            if (id != null) new ListingDetailDialog(this, ctx, id).setVisible(true);
        }), Ui.button("Yenile", () -> Ui.attempt(this, this::refresh))), BorderLayout.SOUTH);
    }

    @Override
    public void refresh() {
        table.setData(ctx.favorites.list(ctx.userId()));
    }
}
