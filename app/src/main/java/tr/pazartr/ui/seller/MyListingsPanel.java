package tr.pazartr.ui.seller;

import java.awt.BorderLayout;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;

import tr.pazartr.service.ListingService.DeleteResult;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;
import tr.pazartr.ui.customer.ListingDetailDialog;

/** Menu 3.2: passive / re-publish / mark sold / delete / price update. (Nuh, A9) */
public final class MyListingsPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();

    public MyListingsPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        add(Ui.title("İlanlarım"), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        table.onDoubleClick(id -> new ListingDetailDialog(this, ctx, id).setVisible(true));
        add(Ui.row(
                Ui.button("Fiyat Güncelle", this::price),
                Ui.button("Pasife Al", () -> act(id -> ctx.listings.deactivate(ctx.userId(), id))),
                Ui.button("Yeniden Yayına Al", () -> act(id -> ctx.listings.republish(ctx.userId(), id))),
                Ui.button("Satıldı İşaretle", () -> act(id -> ctx.listings.markSold(ctx.userId(), id))),
                Ui.button("Sil", this::delete),
                Ui.button("Detay", () -> act(id -> new ListingDetailDialog(this, ctx, id).setVisible(true))),
                Ui.button("Yenile", () -> Ui.attempt(this, this::refresh))), BorderLayout.SOUTH);
    }

    private interface IdAction {
        void run(int id) throws Exception;
    }

    private void act(IdAction a) {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir ilan seçin.");
            return;
        }
        if (Ui.attempt(this, () -> a.run(id))) Ui.attempt(this, this::refresh);
    }

    private void price() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir ilan seçin.");
            return;
        }
        String s = JOptionPane.showInputDialog(this, "Yeni fiyat (TL):", table.selected("Fiyat"));
        if (s == null) return;
        act(i -> {
            ctx.listings.updatePrice(ctx.userId(), i, Ui.parseMoney(s));
            Ui.info(this, "Fiyat güncellendi. Fiyat geçmişine yazıldı ve favorileyenlere bildirim gönderildi.");
        });
    }

    private void delete() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir ilan seçin.");
            return;
        }
        if (!Ui.confirm(this, "İlan #" + id + " silinsin mi?\nFotoğrafları, fiyat geçmişi, favorileri ve "
                + "görüntülenme kayıtları da silinir.")) return;
        act(i -> {
            DeleteResult r = ctx.listings.delete(ctx.userId(), i);
            Ui.info(this, switch (r) {
                case DELETED -> "İlan ve bağlı kayıtları silindi.";
                case PASSIVATED -> "İlanın sipariş geçmişi olduğu için silinemedi; pasife alındı.";
                case KEPT_SOLD -> "İlan satılmış ve sipariş kaydı var; finansal kayıt olduğu için silinemez.";
            });
        });
    }

    @Override
    public void refresh() {
        table.setData(ctx.listings.myListings(ctx.userId()));
    }
}
