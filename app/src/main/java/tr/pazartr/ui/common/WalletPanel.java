package tr.pazartr.ui.common;

import java.awt.BorderLayout;
import java.awt.GridLayout;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

import tr.pazartr.service.AccountService.Profile;
import tr.pazartr.ui.AddressFields;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Menu 1.4: balance, top-up (Tx), statement, profile/address update. (Nuh, A5) */
public final class WalletPanel extends Refreshable {

    private final AppContext ctx;
    private final JLabel balance = new JLabel();
    private final DataTable statement = new DataTable();
    private final JTextField ad = new JTextField(16);
    private final JTextField soyad = new JTextField(16);
    private final JTextField telefon = new JTextField(16);
    private final JLabel email = new JLabel();
    private final AddressFields adres;

    public WalletPanel(AppContext ctx) {
        super(new BorderLayout(8, 8));
        this.ctx = ctx;
        adres = new AddressFields(ctx.addresses, false);
        balance.setFont(balance.getFont().deriveFont(java.awt.Font.BOLD, 18f));

        JTextField amount = new JTextField(10);
        JPanel wallet = new JPanel(new BorderLayout());
        wallet.setBorder(BorderFactory.createTitledBorder("Cüzdan"));
        wallet.add(Ui.row(new JLabel("Bakiye:"), balance, new JLabel("   Yüklenecek tutar (TL):"), amount,
                Ui.button("Bakiye Yükle", () -> Ui.attempt(this, () -> {
                    var yeni = ctx.account.topUp(ctx.userId(), Ui.parseMoney(amount.getText()));
                    amount.setText("");
                    Ui.info(this, "Yükleme tamamlandı. Yeni bakiye: " + Ui.money(yeni));
                    refresh();
                }))), BorderLayout.NORTH);
        wallet.add(new JScrollPane(statement), BorderLayout.CENTER);

        Ui.Form profile = new Ui.Form().add("E-posta:", email).add("Ad:", ad).add("Soyad:", soyad)
                .add("Telefon:", telefon);
        adres.addTo(profile, true);
        profile.full(Ui.row(Ui.button("Profili Kaydet", () -> Ui.attempt(this, () -> {
            ctx.account.updateProfile(ctx.userId(), ad.getText(), soyad.getText(), telefon.getText(), adres.value());
            Ui.info(this, "Profil güncellendi.");
        }))));
        JPanel pWrap = new JPanel(new BorderLayout());
        pWrap.setBorder(BorderFactory.createTitledBorder("Profil ve adres"));
        pWrap.add(profile, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridLayout(1, 2, 8, 8));
        grid.add(wallet);
        grid.add(pWrap);
        add(grid, BorderLayout.CENTER);
    }

    @Override
    public void refresh() {
        balance.setText(Ui.money(ctx.account.balance(ctx.userId())));
        statement.setData(ctx.account.statement(ctx.userId()));
        Profile p = ctx.account.profile(ctx.userId());
        email.setText(p.email());
        ad.setText(p.ad());
        soyad.setText(p.soyad());
        telefon.setText(p.telefon());
        adres.set(p.address());
    }
}
