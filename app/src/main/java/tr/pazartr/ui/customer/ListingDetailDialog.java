package tr.pazartr.ui.customer;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Image;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import tr.pazartr.service.ListingDetailService.Detail;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Ui;

/**
 * Customer 2.2 İlan Detay (Kaan, B5): photos, location, seller, description, attributes, price
 * history. Opening it as a non-owner writes one view-log row. Hosts the "Param Güvende ile Al"
 * button, which calls Nuh's OrderService.purchase transaction.
 */
public final class ListingDetailDialog extends JDialog {

    private final AppContext ctx;
    private final int ilanId;

    public ListingDetailDialog(Component parent, AppContext ctx, int ilanId) {
        super(SwingUtilities.getWindowAncestor(parent), "İlan #" + ilanId, ModalityType.APPLICATION_MODAL);
        this.ctx = ctx;
        this.ilanId = ilanId;
        setPreferredSize(new Dimension(980, 700));
        if (!Ui.attempt(parent, () -> build(ctx.detail.open(ctx.userId(), ilanId, true, "Masaustu")))) {
            dispose();
            return;
        }
        pack();
        setLocationRelativeTo(parent);
    }

    @Override
    public void setVisible(boolean b) {
        if (b && !isDisplayable()) return;      // load failed
        super.setVisible(b);
    }

    private void build(Detail d) {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JLabel head = new JLabel("<html><span style='font-size:16px'><b>" + esc(d.baslik()) + "</b></span><br>"
                + "<span style='font-size:15px;color:#b00020'>" + Ui.money(d.fiyat()) + "</span>  ·  " + d.tip()
                + "  ·  " + d.durum() + "  ·  " + d.viewerCount() + " kişi görüntüledi  ·  " + d.favoriteCount()
                + " favori</html>");
        root.add(head, BorderLayout.NORTH);

        // left: photos
        JPanel photos = new JPanel(new GridLayout(0, 1, 4, 4));
        for (Object[] r : d.photos().rows()) photos.add(photo((String) r[1], (Boolean) r[2]));
        if (d.photos().isEmpty()) photos.add(new JLabel("Fotoğraf yok", SwingConstants.CENTER));
        JScrollPane photoScroll = new JScrollPane(photos);
        photoScroll.setPreferredSize(new Dimension(300, 400));

        // center: info + attributes + description + price history
        JPanel info = new JPanel(new GridLayout(1, 2, 8, 8));
        info.add(kv("İlan bilgileri", d.info()));
        info.add(kv("Özellikler", d.attributes()));
        JTextArea desc = new JTextArea(d.aciklama(), 5, 40);
        desc.setLineWrap(true);
        desc.setWrapStyleWord(true);
        desc.setEditable(false);
        JScrollPane descScroll = new JScrollPane(desc);
        descScroll.setBorder(BorderFactory.createTitledBorder("Açıklama"));
        DataTable history = new DataTable();
        history.setData(d.priceHistory());
        JScrollPane histScroll = new JScrollPane(history);
        histScroll.setBorder(BorderFactory.createTitledBorder("Fiyat geçmişi"));
        histScroll.setPreferredSize(new Dimension(400, 140));

        JPanel center = new JPanel(new BorderLayout(4, 4));
        center.add(info, BorderLayout.NORTH);
        center.add(descScroll, BorderLayout.CENTER);
        center.add(histScroll, BorderLayout.SOUTH);

        root.add(photoScroll, BorderLayout.WEST);
        root.add(center, BorderLayout.CENTER);
        root.add(actions(d), BorderLayout.SOUTH);
        setContentPane(root);
    }

    private JPanel actions(Detail d) {
        boolean mine = d.ownerId() == ctx.userId();
        boolean fav = ctx.favorites.isFavorite(ctx.userId(), ilanId);
        JButton favBtn = Ui.button(fav ? "Favorilerden Çıkar" : "Favoriye Ekle ☆", () -> {});
        favBtn.addActionListener(e -> Ui.attempt(this, () -> {
            if (ctx.favorites.isFavorite(ctx.userId(), ilanId)) {
                ctx.favorites.remove(ctx.userId(), ilanId);
                favBtn.setText("Favoriye Ekle ☆");
            } else {
                ctx.favorites.add(ctx.userId(), ilanId);
                favBtn.setText("Favorilerden Çıkar");
            }
        }));
        JButton msg = Ui.button("Satıcıya Mesaj Gönder", () -> {
            String t = JOptionPane.showInputDialog(this, "Mesajınız:", "Satıcıya mesaj", JOptionPane.PLAIN_MESSAGE);
            if (t != null && Ui.attempt(this, () -> ctx.messages.send(ctx.userId(), d.ownerId(), ilanId, t))) {
                Ui.info(this, "Mesaj gönderildi.");
            }
        });
        JButton buy = Ui.button("Param Güvende ile Al", () -> purchase(d));
        boolean canBuy = !mine && d.tip().equals("IkinciEl") && d.paramGuvende() && d.durum().equals("Yayinda");
        buy.setEnabled(canBuy);
        if (!canBuy) buy.setToolTipText(mine ? "Kendi ilanınız" : !d.tip().equals("IkinciEl")
                ? "Vasıta/Emlak satışları platform dışında tamamlanır" : "İlan satışta değil veya Param Güvende kapalı");
        favBtn.setEnabled(!mine);
        msg.setEnabled(!mine);
        return Ui.row(buy, favBtn, msg, Ui.button("Kapat", this::dispose));
    }

    /** Nuh's A6 transaction, triggered from Kaan's dialog. */
    private void purchase(Detail d) {
        JRadioButton kargo = new JRadioButton("Kargo ile (adresime gönderilsin)", true);
        JRadioButton elden = new JRadioButton("Elden teslim (ilanın adresinde)");
        ButtonGroup g = new ButtonGroup();
        g.add(kargo);
        g.add(elden);
        JPanel p = new JPanel(new GridLayout(0, 1));
        p.add(new JLabel("<html><b>" + esc(d.baslik()) + "</b><br>Tutar: " + Ui.money(d.fiyat())
                + "<br>Bakiyeniz: " + Ui.money(ctx.account.balance(ctx.userId()))
                + "<br><br>Tutar, teslimatı onaylayana kadar Param Güvende havuzunda bloke edilir.</html>"));
        p.add(kargo);
        p.add(elden);
        if (JOptionPane.showConfirmDialog(this, p, "Param Güvende ile Al", JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return;
        Ui.attempt(this, () -> {
            int s = ctx.orders.purchase(ctx.userId(), ilanId, kargo.isSelected() ? "Kargo" : "Elden");
            Ui.info(this, "Sipariş #" + s + " oluşturuldu. Tutar havuzda bloke edildi.\n"
                    + "Ürünü teslim alınca 'Siparişlerim' ekranından onaylayın.");
            dispose();
        });
    }

    private static JPanel kv(String title, Map<String, Object> m) {
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 2));
        p.setBorder(BorderFactory.createTitledBorder(title));
        m.forEach((k, v) -> {
            p.add(new JLabel(k + ":"));
            p.add(new JLabel(Ui.format(v)));
        });
        return p;
    }

    private static JLabel photo(String url, boolean vitrin) {
        JLabel l = new JLabel((vitrin ? "★ " : "") + url, SwingConstants.CENTER);
        try {
            if (url.startsWith("file:")) {
                Path p = Path.of(URI.create(url));
                if (Files.isRegularFile(p)) {
                    Image img = new ImageIcon(p.toString()).getImage().getScaledInstance(280, -1, Image.SCALE_SMOOTH);
                    l = new JLabel(new ImageIcon(img));
                    if (vitrin) l.setBorder(BorderFactory.createTitledBorder("Vitrin"));
                }
            }
        } catch (RuntimeException ignored) {
            // show the URL text
        }
        return l;
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
