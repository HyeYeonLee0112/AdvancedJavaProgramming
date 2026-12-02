package cinema.client;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.util.Map;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.formdev.flatlaf.FlatLightLaf;

import cinema.client.auth.AuthPanel;
import cinema.client.home.HomePanel;
import cinema.client.home.NavBarPanel;
import cinema.client.transport.AuthClient;
import cinema.client.transport.SocketAuthClient;

public class ClientMain extends JFrame {
	private static CardLayout cardLayout;
    private static JPanel contentPanel;
    private static NavBarPanel navBarPanel;
	
    // Java 프로그램이 시작되면 Swing이 화면을 처리하는 곳에서 창을 엽니다.
    public static void main(String[] args) {
        SwingUtilities.invokeLater(ClientMain::showWindow);
    }

    // FlatLaf를 적용하고 앱을 열었을 때 보일 첫 화면을 정합니다.
    private static void showWindow() {
        if (!FlatLightLaf.setup()) {
            throw new IllegalStateException("FlatLaf 설정에 실패했습니다.");
        }

        JFrame frame = new JFrame("영화 예매");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        
        JPanel rootPanel = new JPanel(new BorderLayout());
        
        navBarPanel = new NavBarPanel(ClientMain::showPage);
        rootPanel.add(navBarPanel, BorderLayout.NORTH);
        
        cardLayout = new CardLayout();
        contentPanel = new JPanel(cardLayout);

        AuthClient authClient = new SocketAuthClient();

        // 앱의 다음 화면을 만들면 로그인 성공 알림을 띄우는 이 부분에서 연결합니다.
        AuthPanel authPanel = new AuthPanel(authClient, result -> {
        	JOptionPane.showMessageDialog(frame, result.displayName() + "님, 로그인됐어요.");
        	showPage("HOME");
        });
        
        // 각 화면 등록
        contentPanel.add(new HomePanel(), "HOME");
        contentPanel.add(authPanel, "AUTH");
        contentPanel.add(createPlaceholderPanel("영화 목록 화면"), "MOVIES");
        contentPanel.add(createPlaceholderPanel("예매 화면"), "BOOKING");
        contentPanel.add(createPlaceholderPanel("예매 내역 화면"), "HISTORY");
        
        rootPanel.add(contentPanel, BorderLayout.CENTER);
        
        showPage("HOME");
        
//        HomePanel homePanel = new HomePanel();
//        frame.setContentPane(authPanel);
        frame.setContentPane(rootPanel);
        frame.pack();
        frame.setMinimumSize(new Dimension(1000, 800));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    public static void showPage(String pageKey) {
        cardLayout.show(contentPanel, pageKey);
        navBarPanel.setActivePage(pageKey);
    }

    private static JPanel createPlaceholderPanel(String title) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(new Color(244, 246, 249));
        JLabel label = new JLabel(title);
        label.setFont(new Font("Malgun Gothic", Font.BOLD, 22));
        panel.add(label);
        return panel;
    }
}
