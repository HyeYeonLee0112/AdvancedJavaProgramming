package cinema.client;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.formdev.flatlaf.FlatLightLaf;

import cinema.client.auth.AuthPanel;
import cinema.client.auth.HomePanel;
import cinema.client.auth.MoviePanel;
import cinema.client.auth.NavBarPanel;
import cinema.client.transport.AuthClient;
import cinema.client.transport.SocketAuthClient;

public class ClientMain extends JFrame {
    private static CardLayout cardLayout;
    private static JPanel contentPanel;
    private static NavBarPanel navBarPanel;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(ClientMain::showWindow);
    }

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

        AuthPanel authPanel = new AuthPanel(authClient, result -> {
            JOptionPane.showMessageDialog(frame, result.displayName() + "님, 로그인됐어요.");
            showPage("HOME");
        });

        MoviePanel moviePanel = new MoviePanel(selectedMovie -> {
            // 회차 선택 패널에 선택된 영화 세팅 후 화면 전환
            // bookingPanel.selectMovie(selectedMovie.title);
            showPage("BOOKING");
        });

        // 각 화면 등록 (중복 없이 한 번씩만 등록)
        contentPanel.add(new HomePanel(), "HOME");
        contentPanel.add(authPanel, "AUTH");
        contentPanel.add(moviePanel, "MOVIES");
        contentPanel.add(createPlaceholderPanel("예매 화면"), "BOOKING");
        contentPanel.add(createPlaceholderPanel("예매 내역 화면"), "HISTORY");

        rootPanel.add(contentPanel, BorderLayout.CENTER);

        showPage("HOME");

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