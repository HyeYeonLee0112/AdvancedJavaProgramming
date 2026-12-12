package cinema.client.auth;

import javax.swing.*;
import javax.swing.border.EmptyBorder;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;


public class NavBarPanel extends JPanel {

    private static final Color COLOR_NAV_BG = new Color(24, 30, 44);
    private static final Color COLOR_PRIMARY = new Color(220, 53, 69);
    private static final Color COLOR_DARK_BTN = new Color(52, 61, 78);

    private final Map<String, JButton> navButtons = new LinkedHashMap<>();
    private final Consumer<String> onNavigate;
    private final Runnable onLogout;

    private final JLabel userNameLabel = new JLabel();
    private JButton loginButton;
    private JButton signupButton;
    private JButton logoutButton;

    /**
     * @param onNavigate 메뉴 클릭 시 이동할 화면 키("HOME", "MOVIES" 등)를 전달받는 콜백
     */
    public NavBarPanel(Consumer<String> onNavigate, Runnable onLogout) {
        this.onNavigate = onNavigate;
        this.onLogout = onLogout;

        setLayout(new BorderLayout());
        setBackground(COLOR_NAV_BG);
        setPreferredSize(new Dimension(0, 60));
        setBorder(new EmptyBorder(0, 40, 0, 40));

        // 좌측 로고 & 주요 메뉴
        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 14));
        leftPanel.setOpaque(false);

        JLabel logoLabel = new JLabel("영화 예매");
        logoLabel.setForeground(Color.WHITE);
        logoLabel.setFont(new Font("맑은 고딕", Font.BOLD, 18));
        logoLabel.setCursor(new Cursor(Cursor.HAND_CURSOR));
        logoLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                onNavigate.accept("HOME");
            }
        });

        leftPanel.add(logoLabel);
        leftPanel.add(Box.createHorizontalStrut(15));
        leftPanel.add(createNavButton("홈", "HOME"));
        leftPanel.add(createNavButton("영화", "MOVIES"));
        leftPanel.add(createNavButton("예매", "BOOKING"));

        // 우측 회원/내역 메뉴
        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 14));
        rightPanel.setOpaque(false);

        loginButton = createNavButton("로그인", "AUTH");
        signupButton = createNavButton("회원가입", "SIGN_UP");

        userNameLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        userNameLabel.setForeground(new Color(203, 213, 225));
        userNameLabel.setBorder(new EmptyBorder(0, 6, 0, 4));
        userNameLabel.setVisible(false);

        logoutButton = new JButton("로그아웃");
        logoutButton.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        logoutButton.setForeground(Color.WHITE);
        logoutButton.setBackground(COLOR_DARK_BTN);
        logoutButton.setFocusPainted(false);
        logoutButton.setBorder(new EmptyBorder(6, 14, 6, 14));
        logoutButton.setCursor(new Cursor(Cursor.HAND_CURSOR));
        logoutButton.putClientProperty("JButton.buttonType", "borderless");
        logoutButton.setVisible(false);
        logoutButton.addActionListener(e -> {
            if (this.onLogout != null) {
                this.onLogout.run();
            }
        });
        
        rightPanel.add(createNavButton("관리자 모드", "ADMIN_AUTH"));
        rightPanel.add(createNavButton("예매 내역", "HISTORY"));
        rightPanel.add(loginButton);
        rightPanel.add(signupButton);
        rightPanel.add(userNameLabel);
        rightPanel.add(logoutButton);

        add(leftPanel, BorderLayout.WEST);
        add(rightPanel, BorderLayout.EAST);
    }

    /**
     * 로그인/로그아웃 상태에 따라 우측 Nav 바 UI를 전환
     */
    public void setLoggedInUser(String displayName) {
        boolean loggedIn = displayName != null && !displayName.isBlank();

        loginButton.setVisible(!loggedIn);
        signupButton.setVisible(!loggedIn);

        userNameLabel.setText(loggedIn ? displayName + "님" : "");
        userNameLabel.setVisible(loggedIn);
        logoutButton.setVisible(loggedIn);

        revalidate();
        repaint();
    }

    private JButton createNavButton(String text, String pageKey) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btn.setForeground(Color.WHITE);
        btn.setBackground(COLOR_DARK_BTN);
        btn.setFocusPainted(false);
        btn.setBorder(new EmptyBorder(6, 14, 6, 14));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));

        // FlatLaf 환경에서 테두리가 어색하게 나오는 것을 방지
        btn.putClientProperty("JButton.buttonType", "borderless");

        btn.addActionListener(e -> onNavigate.accept(pageKey));

        // 로그인/회원가입이 같은 AUTH 화면을 쓰므로 첫 번째 등록된 버튼을 기준으로 관리하거나 각각 저장
        navButtons.put(text, btn);
        return btn;
    }

    /**
     * 외부(ClientMain)에서 화면이 바뀔 때 활성 버튼 색상을 동기화하는 메서드
     */
    public void setActivePage(String pageKey) {
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            String btnText = entry.getKey();
            JButton btn = entry.getValue();
            
            boolean isActive = switch (pageKey) {
	            case "HOME" -> btnText.equals("홈");
	            case "MOVIES" -> btnText.equals("영화");
	            case "BOOKING" -> btnText.equals("예매");
	            case "ADMIN_AUTH", "ADMIN_HOME" -> btnText.equals("관리자 모드");
	            case "HISTORY" -> btnText.equals("예매 내역");
	            case "AUTH" -> btnText.equals("로그인");
	            case "SIGN_UP" -> btnText.equals("회원가입");
	            default -> false;
            };

            btn.setBackground(isActive ? COLOR_PRIMARY : COLOR_DARK_BTN);
        }
    }
}