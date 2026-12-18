package tr.pazartr.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

import tr.pazartr.service.Models.Rol;
import tr.pazartr.ui.admin.AnalyticsPanel;
import tr.pazartr.ui.admin.EscrowPanel;
import tr.pazartr.ui.admin.ModerationPanel;
import tr.pazartr.ui.common.LoginFrame;
import tr.pazartr.ui.common.MessagesPanel;
import tr.pazartr.ui.common.NotificationsPanel;
import tr.pazartr.ui.common.WalletPanel;
import tr.pazartr.ui.customer.FavoritesPanel;
import tr.pazartr.ui.customer.MyOrdersPanel;
import tr.pazartr.ui.customer.SearchPanel;
import tr.pazartr.ui.seller.IncomingOrdersPanel;
import tr.pazartr.ui.seller.MyListingsPanel;
import tr.pazartr.ui.seller.NewListingWizard;
import tr.pazartr.ui.seller.StoreStatsPanel;

/**
 * Role-based main window (report section 4):
 * Bireysel -> Ortak + Müşteri + Satıcı, Magaza -> Ortak + Satıcı/Mağaza, Admin -> Ortak + Yönetici.
 * This is the only UI file both workflows touch (one line per tab).
 */
public final class MainFrame extends JFrame {

    public MainFrame(AppContext ctx) {
        super("PazarTR - " + ctx.user.displayName() + " (" + ctx.user.rol() + ")");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);     // the control panel owns the application
        Rol rol = ctx.user.rol();

        JTabbedPane top = new JTabbedPane();

        if (rol != Rol.Admin) {
            // "Bireysel kullanıcılar hem Müşteri hem Satıcı panelini kullanabilir" (report 4)
            if (rol == Rol.Bireysel) {
                JTabbedPane musteri = new JTabbedPane();
                musteri.addTab("İlan Keşfi", new SearchPanel(ctx));              // 2.1 + 2.2  (Kaan)
                musteri.addTab("Siparişlerim", new MyOrdersPanel(ctx));         // 2.3        (Nuh)
                musteri.addTab("Favorilerim", new FavoritesPanel(ctx));         // 2.4        (Kaan)
                top.addTab("Müşteri Paneli", musteri);
            }

            JTabbedPane satici = new JTabbedPane();
            satici.addTab("Yeni İlan", new NewListingWizard(ctx));              // 3.1 (Nuh)
            satici.addTab("İlanlarım", new MyListingsPanel(ctx));               // 3.2 (Nuh)
            satici.addTab("Gelen Siparişler", new IncomingOrdersPanel(ctx));    // 3.3 (Nuh)
            satici.addTab("Performans", new StoreStatsPanel(ctx));              // 3.4 (Kaan)
            top.addTab(rol == Rol.Magaza ? "Mağaza Paneli" : "Satıcı Paneli", satici);
        } else {
            JTabbedPane admin = new JTabbedPane();
            admin.addTab("İlan & Kategori Denetimi", new ModerationPanel(ctx)); // 4.1 (Nuh)
            admin.addTab("Escrow Havuzu", new EscrowPanel(ctx));                 // 4.2 (Nuh)
            admin.addTab("Analitik & İndeks", new AnalyticsPanel(ctx));         // 4.3 (Kaan)
            top.addTab("Yönetici Paneli", admin);
        }

        JTabbedPane ortak = new JTabbedPane();
        ortak.addTab("Mesajlar", new MessagesPanel(ctx));                       // 1.2 (Kaan)
        ortak.addTab("Bildirimler", new NotificationsPanel(ctx));               // 1.3 (Kaan)
        ortak.addTab("Cüzdan & Hesap", new WalletPanel(ctx));                   // 1.4 (Nuh)
        top.addTab("Hesabım", ortak);

        JLabel who = new JLabel(ctx.user.displayName() + " · " + ctx.user.email() + " · " + rol
                + "   |   veritabanı kullanıcısı: " + ctx.db.user());
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        header.add(who, BorderLayout.WEST);
        header.add(Ui.button("Çıkış", () -> {
            dispose();
            new LoginFrame(ctx.loginContext()).setVisible(true);
        }), BorderLayout.EAST);

        this.top = top;
        JPanel root = new JPanel(new BorderLayout());
        root.add(header, BorderLayout.NORTH);
        root.add(top, BorderLayout.CENTER);
        setContentPane(root);
        setPreferredSize(new Dimension(1280, 800));
        pack();
        setLocationRelativeTo(null);
    }

    private final JTabbedPane top;

    /** Opens the top-level tab with this title (e.g. "Satıcı Paneli"), if the role has it. */
    public void showTab(String title) {
        int i = top.indexOfTab(title);
        if (i >= 0) top.setSelectedIndex(i);
    }
}
