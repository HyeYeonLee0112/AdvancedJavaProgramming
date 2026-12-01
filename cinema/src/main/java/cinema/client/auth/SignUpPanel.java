package cinema.client.auth;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.Font;
import java.awt.Container;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Component;
import java.awt.Image;
import java.awt.GridBagConstraints;
import java.awt.Insets;

import java.util.Arrays;
import java.util.concurrent.ExecutionException;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;

import cinema.client.transport.AuthClient;
import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.auth.SignUpResult;

/**
 * 가입 정보를 확인하고, 가입이 끝나면 로그인 화면으로 돌아갑니다.
 */
public final class SignUpPanel extends JPanel {
    private final AuthClient authClient;
    private final AuthPanel screens;

    private final JTextField name = new JTextField(26);
    private final JTextField email = new JTextField(26);
    private final JPasswordField password = new JPasswordField(26);
    private final JPasswordField passwordConfirm = new JPasswordField(26);
    
    private final JButton submitButton = new JButton("가입하기");
    private final JButton backButton = new JButton("로그인으로");
    private final JTextArea message = new JTextArea(3, 26);
    
    // 가입 폼을 만들고 제출과 로그인 화면으로 돌아가기 동작을 연결합니다.
    SignUpPanel(AuthClient authClient, AuthPanel screens) {
        super(new BorderLayout(0, 20));
//    	super(new GridBagLayout());
        setPreferredSize(new Dimension(900, 650));
        setBorder(BorderFactory.createEmptyBorder(24, 60, 24, 60));
        
        this.authClient = authClient;
        this.screens = screens;
        
        // 상단 글씨 영역
        JPanel textPanel = new JPanel();
        textPanel.setLayout(new BoxLayout(textPanel, BoxLayout.Y_AXIS));
        textPanel.setOpaque(false);
        
        /* 글씨 밑 패널과 분리 필요 */
        JLabel title = new JLabel("회원가입");
        title.setFont(new Font("Malgun Gothic", Font.BOLD, 24));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        textPanel.add(title);
        /**/
        
        // 좌측 현재 상영작 진회색 패널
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
        
        // 우측 회원가입 패널
        JPanel rightPanel = new JPanel(new GridBagLayout());
        rightPanel.setBackground(Color.WHITE);
        rightPanel.setPreferredSize(new Dimension(0, 0));
        
        // -> 회원가입 패널 안에 정보 기입 칸들
        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.PAGE_AXIS));
        form.setBackground(Color.WHITE);
        form.setPreferredSize(new Dimension(360, 460));
        form.setMinimumSize(new Dimension(360, 460));
//        rightPanel.add(form, new GridBagConstraints());
//        form.add(Box.createVerticalStrut(12));

//        // 세 컴포넌트 정렬
//        add(textPanel, BorderLayout.NORTH);
//        add(leftPanel, BorderLayout.WEST);
//        add(rightPanel, BorderLayout.CENTER);
        
    	addField(form, "이름", name);
		addField(form, "이메일", email);
		addField(form, "비밀번호", password);
		addField(form, "비밀번호 확인", passwordConfirm);
		
		// 버튼
		submitButton.setBackground(new Color(184, 37, 62));
		submitButton.setForeground(Color.WHITE);
		addButton(form, submitButton);
		
		backButton.setFont(new Font("Malgun Gothic", Font.BOLD, 12));
		addButton(form, backButton);
		
//		add(leftPanel, new GridBagConstraints());
//		add(rightPanel, new GridBagConstraints());

//      add(form, BorderLayout.SOUTH);
		rightPanel.add(form);
		
		// 4. 4 : 6 비율을 유지하는 중앙 분할 컨테이너 (CENTER)
        JPanel splitPanel = new JPanel(new GridBagLayout());
        splitPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.weighty = 1.0; // 세로 100% 채우기
        gbc.fill = GridBagConstraints.BOTH; // 가로·세로 공간 꽉 채우기

        // 왼쪽 패널 (40%)
        gbc.gridx = 0;
        gbc.weightx = 0.4;
        gbc.insets = new Insets(0, 0, 0, 10); // 오른쪽 패널과의 간격
        splitPanel.add(leftPanel, gbc);

        // 오른쪽 패널 (60%)
        gbc.gridx = 1;
        gbc.weightx = 0.6;
        gbc.insets = new Insets(0, 10, 0, 0); // 왼쪽 패널과의 간격
        splitPanel.add(rightPanel, gbc);

        add(textPanel, BorderLayout.NORTH);
        add(splitPanel, BorderLayout.CENTER);
		
        
        message.setEditable(false);
        message.setFocusable(false);
        message.setOpaque(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setFont(UIManager.getFont("Label.font"));
        message.setAlignmentX(LEFT_ALIGNMENT);
        message.getAccessibleContext().setAccessibleName("회원가입 안내");
        form.add(message);
        

        submitButton.addActionListener(event -> submit());
        passwordConfirm.addActionListener(event -> submit());
        backButton.addActionListener(event -> {
            clearPasswords();
            message.setText("");
            screens.showLogin();
        });
    }

    // 입력값을 확인한 뒤 서버에 보낼 회원가입 요청을 만듭니다.
    private void submit() {
        if (!submitButton.isEnabled()) {
            return;
        }

        String enteredName = name.getText().strip();
        String address = email.getText().strip();
        char[] passwordChars = password.getPassword();
        char[] confirmChars = passwordConfirm.getPassword();
        String enteredPassword = new String(passwordChars);
        boolean passwordMatches = Arrays.equals(passwordChars, confirmChars);
        Arrays.fill(passwordChars, '\0');
        Arrays.fill(confirmChars, '\0');

        // 빈칸과 비밀번호 확인은 화면에서 먼저 검사합니다.
        if (enteredName.isEmpty() || address.isEmpty() || enteredPassword.isEmpty()) {
            message.setText("이름, 이메일, 비밀번호를 모두 입력해 주세요.");
            return;
        }
        if (!passwordMatches) {
            message.setText("비밀번호와 비밀번호 확인이 일치하지 않습니다.");
            passwordConfirm.requestFocusInWindow();
            return;
        }

        SignUpRequest request = new SignUpRequest(address, enteredPassword, enteredName);
        setBusy(true);
        message.setText("가입을 처리하고 있어요.");

        new SwingWorker<SignUpResult, Void>() {
            // 가입 요청은 화면 밖에서 처리해 응답을 기다리는 동안에도 창이 멈추지 않게 합니다.
            @Override
            protected SignUpResult doInBackground() {
                return authClient.signUp(request);
            }

            // 요청이 끝나면 가입 결과를 화면에 반영하고 다시 제출할 수 있게 합니다.
            @Override
            protected void done() {
                setBusy(false);
                try {
                    showResult(get(), request.email());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    message.setText("회원가입 요청이 중단됐어요.");
                } catch (ExecutionException exception) {
                    message.setText("회원가입 요청을 처리할 수 없어요.");
                }
            }
        }.execute();
    }

    // 성공하면 로그인 화면으로 돌아가고, 실패하면 받은 오류 코드에 맞춰 안내합니다.
    private void showResult(SignUpResult result, String registeredEmail) {
        if (result.success()) {
            name.setText("");
            email.setText("");
            clearPasswords();
            message.setText("");
            screens.showLoginAfterSignUp(registeredEmail);
            return;
        }

        // 응답이 끊겼다면 가입이 이미 처리됐을 수도 있어 로그인으로 확인을 안내합니다.
        message.setText(switch (result.errorCode()) {
            case EMAIL_ALREADY_EXISTS -> "이미 가입된 이메일이에요.";
            case INVALID_INPUT -> "이메일 형식, 비밀번호 길이(12~128자), 표시 이름(1~50자)을 확인해 주세요.";
            case SERVER_ERROR -> "서버에서 회원가입 요청을 처리하지 못했어요.";
            case NETWORK_ERROR -> "서버에 연결할 수 없어요. 로그인으로 가입 여부를 확인해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답이 늦어지고 있어요. 로그인으로 가입 여부를 확인해 주세요.";
            case null, default -> "회원가입 요청을 처리할 수 없어요.";
        });
        if (result.errorCode() == AuthErrorCode.EMAIL_ALREADY_EXISTS) {
            email.requestFocusInWindow();
        }
    }

    // 화면을 떠날 때 입력한 비밀번호 두 칸을 비웁니다.
    private void clearPasswords() {
        password.setText("");
        passwordConfirm.setText("");
    }

    // 가입 응답을 기다리는 동안 내용을 고치거나 같은 요청을 중복해서 보내지 못하게 합니다.
    private void setBusy(boolean busy) {
        submitButton.setEnabled(!busy);
        backButton.setEnabled(!busy);
        name.setEditable(!busy);
        email.setEditable(!busy);
        password.setEditable(!busy);
        passwordConfirm.setEditable(!busy);
    }

    // 입력칸의 이름과 값을 쓰는 칸을 함께 폼에 추가합니다.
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
    
    private void addButton(JPanel form, JButton button) {
    	button.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
    	button.setPreferredSize(new Dimension(120, 40));
    	button.setAlignmentX(Component.LEFT_ALIGNMENT);
    	
    	Dimension fieldSize = new Dimension(420, 30);
        button.setPreferredSize(fieldSize);
        button.setMinimumSize(fieldSize);
        button.setMaximumSize(fieldSize);
    	
		form.add(button);
        form.add(Box.createVerticalStrut(10));
    }
}
