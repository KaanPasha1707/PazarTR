package tr.pazartr.ui.common;

import java.awt.BorderLayout;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.MainFrame;
import tr.pazartr.ui.Ui;

/** Menu 1.1: e-mail + password login; the role decides which panels open. (Nuh, A4) */
public final class LoginFrame extends JFrame {

    public LoginFrame(AppContext ctx) {
        super("PazarTR - Giriş");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);     // the control panel owns the application

        JTextField email = new JTextField(24);
        JPasswordField password = new JPasswordField(24);
        Ui.Form form = new Ui.Form().add("E-posta:", email).add("Parola:", password);

        Runnable login = () -> Ui.attempt(this, () -> {
            var u = ctx.auth.login(email.getText(), new String(password.getPassword()));
            new MainFrame(ctx.forUser(u)).setVisible(true);      // connects with the role's DB user
            dispose();
        });
        password.addActionListener(e -> login.run());

        JLabel head = new JLabel("<html><center><b style='font-size:20px'>PazarTR</b><br>"
                + "İlan ve Param Güvende alışveriş platformu</center></html>", SwingConstants.CENTER);
        head.setBorder(BorderFactory.createEmptyBorder(14, 10, 4, 10));

        JPanel south = Ui.row(Ui.button("Giriş Yap", login),
                Ui.button("Kayıt Ol", () -> new RegisterDialog(this, ctx).setVisible(true)));
        JLabel src = new JLabel("Adres listesi: " + ctx.addresses.source(), SwingConstants.CENTER);
        src.setFont(src.getFont().deriveFont(10f));

        JPanel root = new JPanel(new BorderLayout());
        root.add(head, BorderLayout.NORTH);
        root.add(form, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(south, BorderLayout.CENTER);
        bottom.add(src, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(null);
        pack();
        setLocationRelativeTo(null);
    }
}
