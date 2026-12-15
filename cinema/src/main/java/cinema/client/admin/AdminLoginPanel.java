package cinema.client.admin;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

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
import javax.swing.SwingWorker;

import cinema.client.transport.AuthClient;
import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.client.UI;

public final class AdminLoginPanel extends JPanel {
    private final AuthClient authClient;
    private final Consumer<LoginResult> onAdminLoginSuccess;
    private final Runnable onBackToHome;

    private final JTextField adminIdField = new JTextField(26);
    private final JPasswordField passwordField = new JPasswordField(26);

    private final JButton loginButton = new JButton("로그인");
    private final JButton backButton = new JButton("홈 화면으로");
    private final JTextArea message = new JTextArea(2, 26);

    public AdminLoginPanel(
            AuthClient authClient,
            Consumer<LoginResult> onAdminLoginSuccess,
            Runnable onBackToHome
    ) {
        super(new GridBagLayout());
        this.authClient = Objects.requireNonNull(authClient, "authClient");
        this.onAdminLoginSuccess = Objects.requireNonNull(onAdminLoginSuccess, "onAdminLoginSuccess");
        this.onBackToHome = Objects.requireNonNull(onBackToHome, "onBackToHome");

        setBackground(UI.COLOR_BG);
        setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        // 중앙 흰색 카드 컨테이너 (LoginPanel 우측 카드와 동일한 스타일)
        JPanel cardPanel = UI.createCardPanel(20, 20, 20, 20);
        cardPanel.setLayout(new GridBagLayout());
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

        UI.addField(form, "관리자 이메일", adminIdField);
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
        if (!loginButton.isEnabled()) {
            return;
        }

        String email = adminIdField.getText().strip();
        if (email.isEmpty()) {
            message.setText("관리자 이메일을 입력해 주세요.");
            adminIdField.requestFocusInWindow();
            return;
        }

        char[] pwChars = passwordField.getPassword();
        if (pwChars.length == 0) {
            message.setText("비밀번호를 입력해 주세요.");
            passwordField.requestFocusInWindow();
            return;
        }

        LoginRequest request = new LoginRequest(email, new String(pwChars));
        Arrays.fill(pwChars, '\0');
        setBusy(true);
        message.setText("관리자 로그인 중이에요.");

        new SwingWorker<LoginResult, Void>() {
            @Override
            protected LoginResult doInBackground() {
                return authClient.loginAdmin(request);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    handleLoginResult(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    message.setText("로그인 요청이 중단됐어요.");
                } catch (ExecutionException e) {
                    message.setText("로그인 요청을 처리할 수 없어요.");
                }
            }
        }.execute();
    }

    private void handleLoginResult(LoginResult result) {
        if (result.success()) {
            resetForm();
            onAdminLoginSuccess.accept(result);
            return;
        }

        message.setText(switch (result.errorCode()) {
	        case ACCESS_DENIED -> "관리자 권한이 없는 계정이에요.";
	        case INVALID_CREDENTIALS -> "이메일 또는 비밀번호를 확인해 주세요.";
	        case INVALID_INPUT -> "이메일 형식과 비밀번호 길이(9~128자)를 확인해 주세요.";
	        case NETWORK_ERROR -> "서버에 연결할 수 없어요.";
            case REQUEST_TIMEOUT -> "서버 응답이 늦어지고 있어요.";
            case SERVER_ERROR -> "서버에서 관리자 로그인을 처리하지 못했어요.";
            case null, default -> "관리자 로그인에 실패했어요.";
        });
        if (result.errorCode() == AuthErrorCode.INVALID_CREDENTIALS) {
            passwordField.requestFocusInWindow();
        }
    }

    private void setBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        backButton.setEnabled(!busy);
        adminIdField.setEditable(!busy);
        passwordField.setEditable(!busy);
    }
}