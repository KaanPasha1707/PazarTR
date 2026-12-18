package tr.pazartr.ui.common;

import java.awt.BorderLayout;
import java.awt.Window;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JTextField;

import tr.pazartr.service.Models.Registration;
import tr.pazartr.service.Models.Rol;
import tr.pazartr.service.Models.StoreInfo;
import tr.pazartr.ui.AddressFields;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.Ui;

/** Menu 1.1 registration: address + user + wallet (+ store) in one transaction. (Nuh, A4) */
public final class RegisterDialog extends JDialog {

    public RegisterDialog(Window owner, AppContext ctx) {
        super(owner, "PazarTR - Kayıt Ol", ModalityType.APPLICATION_MODAL);

        JTextField ad = new JTextField(20);
        JTextField soyad = new JTextField(20);
        JTextField email = new JTextField(20);
        JTextField telefon = new JTextField(20);
        telefon.setToolTipText("05XXXXXXXXX");
        JPasswordField pw = new JPasswordField(20);
        JPasswordField pw2 = new JPasswordField(20);
        AddressFields adres = new AddressFields(ctx.addresses, false);

        JRadioButton bireysel = new JRadioButton("Bireysel", true);
        JRadioButton magaza = new JRadioButton("Kurumsal Mağaza");
        ButtonGroup g = new ButtonGroup();
        g.add(bireysel);
        g.add(magaza);

        JTextField unvan = new JTextField(20);
        JTextField vergiNo = new JTextField(20);
        JTextField vergiDairesi = new JTextField(20);
        JComboBox<String> paket = new JComboBox<>(new String[] {"Temel", "Standart", "Premium"});
        Ui.Form storeForm = new Ui.Form().add("Ticari unvan:", unvan).add("Vergi no:", vergiNo)
                .add("Vergi dairesi:", vergiDairesi).add("Paket:", paket);
        storeForm.setBorder(BorderFactory.createTitledBorder("Mağaza bilgileri"));
        storeForm.setVisible(false);
        magaza.addActionListener(e -> { storeForm.setVisible(true); pack(); });
        bireysel.addActionListener(e -> { storeForm.setVisible(false); pack(); });

        Ui.Form form = new Ui.Form().add("Ad:", ad).add("Soyad:", soyad).add("E-posta:", email)
                .add("Telefon:", telefon).add("Parola:", pw).add("Parola (tekrar):", pw2);
        adres.addTo(form, true);
        form.add("Hesap tipi:", Ui.row(bireysel, magaza));
        form.full(storeForm);

        JPanel root = new JPanel(new BorderLayout());
        root.add(form, BorderLayout.CENTER);
        root.add(Ui.row(Ui.button("Kaydol", () -> Ui.attempt(this, () -> {
            if (!new String(pw.getPassword()).equals(new String(pw2.getPassword()))) {
                Ui.error(this, "Parolalar eşleşmiyor.");
                return;
            }
            Rol rol = magaza.isSelected() ? Rol.Magaza : Rol.Bireysel;
            StoreInfo store = rol == Rol.Magaza ? new StoreInfo(unvan.getText(), vergiNo.getText(),
                    vergiDairesi.getText(), (String) paket.getSelectedItem()) : null;
            ctx.auth.register(new Registration(ad.getText(), soyad.getText(), email.getText(), telefon.getText(),
                    new String(pw.getPassword()), adres.value(), rol, store));
            Ui.info(this, "Kayıt tamamlandı. Giriş yapabilirsiniz.");
            dispose();
        })), Ui.button("Vazgeç", this::dispose)), BorderLayout.SOUTH);
        setContentPane(root);
        pack();
        setLocationRelativeTo(owner);
    }
}
