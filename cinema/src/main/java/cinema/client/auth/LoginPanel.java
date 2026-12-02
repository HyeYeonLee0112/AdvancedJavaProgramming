package cinema.client.auth;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;

import java.util.Arrays;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.UIManager;

import cinema.client.transport.AuthClient;
import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;

/**
 * 이메일과 비밀번호를 확인하고 로그인 결과를 보여 줍니다.
 */
public final class LoginPanel extends JPanel {
    private final AuthClient authClient;
    private final AuthPanel screens;

    private final JTextField email = new JTextField(26);
    private final JPasswordField password = new JPasswordField(26);
    
    private final JButton loginButton = new JButton("로그인");
    private final JButton signUpButton = new JButton("회원가입으로");
    private final JTextArea message = new JTextArea(3, 26);

    // 로그인 폼을 만들고 버튼과 Enter 키에 어떤 동작을 할지 연결합니다.
    LoginPanel(AuthClient authClient, AuthPanel screens) {
        super(new BorderLayout(0, 20));
        setPreferredSize(new Dimension(900, 650));
        setBorder(BorderFactory.createEmptyBorder(24, 60, 24, 60));
        
        this.authClient = authClient;
        this.screens = screens;
        
     // 상단 글씨 영역
//        JPanel textPanel = new JPanel();
//        textPanel.setLayout(new BoxLayout(textPanel, BoxLayout.Y_AXIS));
//        textPanel.setOpaque(false);
        
        JLabel title = new JLabel("로그인");
        title.setFont(new Font("Malgun Gothic", Font.BOLD, 24));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(title, BorderLayout.NORTH);
//        textPanel.add(title);
        /**/
        
        // 좌측 패널
        JPanel leftPanel = new JPanel(new BorderLayout());
        leftPanel.setBorder(BorderFactory.createEmptyBorder(100, 50, 20, 50));
        leftPanel.setBackground(new Color(24, 33, 49));
        leftPanel.setPreferredSize(new Dimension(0, 0)); // 비율로 크기 조절
//        leftPanel.setPreferredSize(new Dimension(300, 600));
        
        // 상영작 이미지
        ImageIcon movieImage = new ImageIcon("sample.jpg");
        JLabel imageLabel = new JLabel(movieImage);
        leftPanel.add(imageLabel, BorderLayout.CENTER);
        
        String movieName = "듄"; // 임시
        JLabel currentMovieText = new JLabel("현재 상영작   " + movieName);
        currentMovieText.setForeground(Color.WHITE);
        currentMovieText.setHorizontalAlignment(JLabel.CENTER);
        leftPanel.add(currentMovieText, BorderLayout.SOUTH);
        
        // 우측 로그인 패널
        JPanel rightPanel = new JPanel(new GridBagLayout());
        AuthPanel.addPanel(rightPanel, 460);
        rightPanel.setPreferredSize(new Dimension(0, 0));
        
        // -> 로그인 패널 안에 정보 기입 칸들
        JPanel loginPanel = new JPanel();
        loginPanel.setLayout(new BoxLayout(loginPanel, BoxLayout.PAGE_AXIS));
        loginPanel.setBackground(Color.WHITE);
//        form.setPreferredSize(new Dimension(360, 460));
//        form.setMinimumSize(new Dimension(360, 460));
//        rightPanel.add(form, new GridBagConstraints());
//        form.add(Box.createVerticalStrut(12));

//        // 세 컴포넌트 정렬
//        add(textPanel, BorderLayout.NORTH);
//        add(leftPanel, BorderLayout.WEST);
//        add(rightPanel, BorderLayout.CENTER);
        
        // 입력칸
		addField(loginPanel, "이메일", email);
		addField(loginPanel, "비밀번호", password);
		
		// 버튼
		loginButton.setBackground(new Color(184, 37, 62));
		loginButton.setForeground(Color.WHITE);
		AuthPanel.addButton(loginPanel, loginButton);
		
		signUpButton.setFont(new Font("Malgun Gothic", Font.BOLD, 12));
		AuthPanel.addButton(loginPanel, signUpButton);
		
//		add(leftPanel, new GridBagConstraints());
//		add(rightPanel, new GridBagConstraints());

//      add(form, BorderLayout.SOUTH);
		rightPanel.add(loginPanel);
		
		// 4. 4 : 6 비율을 유지하는 중앙 분할 컨테이너 (CENTER)
        JPanel splitPanel = new JPanel(new GridBagLayout());
        splitPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.weighty = 1.0; // 세로 100% 채우기
        gbc.fill = GridBagConstraints.BOTH; // 가로·세로 공간 꽉 채우기

        // 왼쪽 패널
        gbc.gridx = 0;
        gbc.weightx = 0.4;
        gbc.insets = new Insets(0, 0, 0, 10); // 오른쪽 패널과의 간격
        splitPanel.add(leftPanel, gbc);

        // 오른쪽 패널
        gbc.gridx = 1;
        gbc.weightx = 0.6;
        gbc.insets = new Insets(0, 10, 0, 0); // 왼쪽 패널과의 간격
        splitPanel.add(rightPanel, gbc);

//        add(textPanel, BorderLayout.NORTH);
        add(splitPanel, BorderLayout.CENTER);
        
        
        message.setEditable(false);
        message.setFocusable(false);
        message.setOpaque(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setFont(UIManager.getFont("Label.font"));
        message.setAlignmentX(LEFT_ALIGNMENT);
        message.getAccessibleContext().setAccessibleName("로그인 안내");
        loginPanel.add(message);

//        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
//        buttons.setAlignmentX(LEFT_ALIGNMENT);
//        buttons.add(signUpButton);
//        buttons.add(loginButton);
//        form.add(buttons);
//        add(form, BorderLayout.NORTH);

        loginButton.addActionListener(event -> submit());
        password.addActionListener(event -> submit());
        signUpButton.addActionListener(event -> {
            password.setText("");
            message.setText("");
            screens.showSignUp();
        });
    }

    // 가입 성공 안내를 보여 주고 비밀번호만 입력하면 로그인할 수 있게 합니다.
    void showSignUpSuccess(String registeredEmail) {
        email.setText(registeredEmail);
        password.setText("");
        message.setText("가입이 완료됐어요. 비밀번호를 입력해 로그인해 주세요.");
        password.requestFocusInWindow();
    }

    // 입력칸이 비어 있는지 확인하고, 값이 있으면 로그인 요청을 시작합니다.
    private void submit() {
        if (!loginButton.isEnabled()) {
            return;
        }

        String address = email.getText().strip();
        if (address.isEmpty()) {
            message.setText("이메일을 입력해 주세요.");
            email.requestFocusInWindow();
            return;
        }

        char[] passwordChars = password.getPassword();
        if (passwordChars.length == 0) {
            message.setText("비밀번호를 입력해 주세요.");
            password.requestFocusInWindow();
            return;
        }

        LoginRequest request = new LoginRequest(address, new String(passwordChars));
        Arrays.fill(passwordChars, '\0');
        setBusy(true);
        message.setText("로그인 중이에요.");

        new SwingWorker<LoginResult, Void>() {
            // 로그인 요청은 화면 밖에서 처리해 서버를 기다리는 동안에도 창이 멈추지 않게 합니다.
            @Override
            protected LoginResult doInBackground() {
                return authClient.login(request);
            }

            // 요청이 끝난 뒤 화면에 결과를 반영하고 버튼과 입력칸을 다시 사용할 수 있게 합니다.
            @Override
            protected void done() {
                setBusy(false);
                try {
                    showResult(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    message.setText("로그인 요청이 중단됐어요.");
                } catch (ExecutionException exception) {
                    message.setText("로그인 요청을 처리할 수 없어요.");
                }
            }
        }.execute();
    }

    // 성공 결과는 창에 알리고, 실패하면 로그인 화면에 이유를 보여 줍니다.
    private void showResult(LoginResult result) {
        if (result.success()) {
            password.setText("");
            message.setText("");
            screens.finishLogin(result);
            return;
        }

        message.setText(switch (result.errorCode()) {
            case INVALID_CREDENTIALS -> "이메일 또는 비밀번호를 확인해 주세요.";
            case INVALID_INPUT -> "이메일 형식과 비밀번호 길이(12~128자)를 확인해 주세요.";
            case SERVER_ERROR -> "서버에서 로그인 요청을 처리하지 못했어요.";
            case NETWORK_ERROR -> "서버에 연결할 수 없어요.";
            case REQUEST_TIMEOUT -> "서버 응답이 늦어지고 있어요.";
            case null, default -> "로그인 요청을 처리할 수 없어요.";
        });
        if (result.errorCode() == AuthErrorCode.INVALID_CREDENTIALS) {
            password.requestFocusInWindow();
        }
    }

    // 요청이 진행 중일 때 중복 제출을 막고, 끝나면 다시 입력할 수 있게 합니다.
    private void setBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        signUpButton.setEnabled(!busy);
        email.setEditable(!busy);
        password.setEditable(!busy);
    }

    // 입력칸에 이름을 붙여 폼에 추가합니다.
    private void addField(JPanel form, String title, JTextField field) {
    	JLabel label = new JLabel(title);
        label.setFont(new Font("Malgun Gothic", Font.BOLD, 12));
        label.setLabelFor(field);
        field.setAlignmentX(LEFT_ALIGNMENT);
        
        Dimension fieldSize = new Dimension(420, 30);
        field.setPreferredSize(fieldSize);
        field.setMinimumSize(fieldSize);
        field.setMaximumSize(fieldSize);
        
        form.add(label);
        form.add(Box.createVerticalStrut(10));
        form.add(field);
        form.add(Box.createVerticalStrut(10));
    }
}
