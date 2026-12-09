package cinema.client.admin;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.util.Arrays;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;

import cinema.client.UI;

public final class AdminLoginPanel extends JPanel {
    private static final String ADMIN_ID = "admin";
    private static final String ADMIN_PW = "CinemaAdmin#16";

    private final Runnable onAdminLoginSuccess;
    private final Runnable onBackToHome;

    private final JTextField adminIdField = new JTextField(26);
    private final JPasswordField passwordField = new JPasswordField(26);

    private final JButton loginButton = new JButton("로그인");
    private final JButton backButton = new JButton("예매 화면으로");
    private final JTextArea message = new JTextArea(2, 26);

    public AdminLoginPanel(Runnable onAdminLoginSuccess, Runnable onBackToHome) {
        super(new GridBagLayout());
        this.onAdminLoginSuccess = Objects.requireNonNull(onAdminLoginSuccess, "onAdminLoginSuccess");
        this.onBackToHome = Objects.requireNonNull(onBackToHome, "onBackToHome");

        setBackground(UI.COLOR_BG);
        setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        // 중앙 흰색 카드 컨테이너 (LoginPanel 우측 카드와 동일한 스타일)
        JPanel cardPanel = new JPanel(new GridBagLayout());
        UI.addPanel(cardPanel, 430);
        cardPanel.setPreferredSize(new Dimension(500, 430));
        cardPanel.setMinimumSize(new Dimension(500, 430));
        cardPanel.setMaximumSize(new Dimension(500, 430));

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.PAGE_AXIS));
        form.setBackground(Color.WHITE);

        JLabel title = new JLabel("관리자 로그인");
        title.setFont(new Font(UI.FONT, Font.BOLD, 24));
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        form.add(title);
        form.add(Box.createVerticalStrut(24));

        UI.addField(form, "관리자 아이디", adminIdField);
        UI.addField(form, "비밀번호", passwordField);

        form.add(Box.createVerticalStrut(6));

        loginButton.setBackground(UI.COLOR_RED_BTN);
        loginButton.setForeground(Color.WHITE);
        loginButton.setFont(new Font(UI.FONT, Font.BOLD, 12));
        UI.addButton(form, loginButton);

        backButton.setFont(new Font(UI.FONT, Font.BOLD, 12));
        UI.addButton(form, backButton);

        message.setEditable(false);
        message.setFocusable(false);
        message.setOpaque(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setForeground(UI.COLOR_PRIMARY);
        message.setFont(UIManager.getFont("Label.font"));
        message.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(message);

        cardPanel.add(form);
        add(cardPanel);

        loginButton.addActionListener(e -> submit());
        passwordField.addActionListener(e -> submit());
        backButton.addActionListener(e -> {
            resetForm();
            onBackToHome.run();
        });
    }

    public void resetForm() {
        adminIdField.setText("");
        passwordField.setText("");
        message.setText("");
    }

    private void submit() {
        String id = adminIdField.getText().strip();
        if (id.isEmpty()) {
            message.setText("관리자 아이디를 입력해 주세요.");
            adminIdField.requestFocusInWindow();
            return;
        }

        char[] pwChars = passwordField.getPassword();
        if (pwChars.length == 0) {
            message.setText("비밀번호를 입력해 주세요.");
            passwordField.requestFocusInWindow();
            return;
        }

        String pw = new String(pwChars);
        Arrays.fill(pwChars, '\0');

        if (ADMIN_ID.equals(id) && ADMIN_PW.equals(pw)) {
            resetForm();
            onAdminLoginSuccess.run();
        } else {
            message.setText("관리자 아이디 또는 비밀번호가 일치하지 않습니다.");
            passwordField.requestFocusInWindow();
        }
    }
}