package cinema.client;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.Image;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.border.LineBorder;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;



public class UI {
	public static final Color COLOR_BG = new Color(244, 246, 249); // 모든 창 배경 색
	public static final Color COLOR_PRIMARY = new Color(220, 53, 69);
	public static final Color COLOR_BORDER = new Color(224, 227, 234);
	public static final Color COLOR_NAV_BG = new Color(24, 33, 49); // 검은색, nav 배경색, 추천 상영작 좌측 색
	public static final Color COLOR_NAV_DARK_BTN = new Color(52, 61, 78);
	
	public static final Color COLOR_RED_BTN = new Color(184, 37, 62); // 빨간색, 버튼 색
	public static final Color COLOR_DARK_BTN = new Color(44, 55, 75); // nav 버튼 색
	public static final Color COLOR_SELECTED_BTN = new Color(255, 235, 239); // 버튼 선택 색
	public static final Color COLOR_DISABLED_BTN = new Color(233, 236, 242); // 비활성화된 버튼 색
	
	public static final Color COLOR_TEXT_MAIN = new Color(33, 37, 41);
	public static final Color COLOR_TEXT_SUB = new Color(132, 140, 155); // 글씨 색
	
	public static final Color COLOR_SELECTED_SEAT = new Color(255, 152, 171); // 좌석 선택 색, "추천 상영작" 글씨 색
	public static final Color COLOR_OCCUPIED_SEAT = new Color(63, 76, 99); // 예매된 좌석 색
	public static final Color COLOR_OCCUPIED_SEAT_FG = new Color(115, 125, 142); // 예매된 좌석 번호 색
	public static final Color COLOR_SCREEN_BAR_BG = new Color(60, 78, 105); // 예매 창 스크린 색
    
    public static final Color COLOR_BADGE_SHOWING_BG = new Color(220, 245, 231); // 상영 중 배지 배경색
	public static final Color COLOR_BADGE_SHOWING_FG = new Color(22, 128, 72); // 상영 중 배지 글씨색
	public static final Color COLOR_BADGE_UPCOMING_BG = new Color(224, 238, 255); // 개봉 예정 배지 배경색
	public static final Color COLOR_BADGE_UPCOMING_FG = new Color(29, 98, 201); // 개봉 예정 배지 글씨색
	public static final Color COLOR_BADGE_ENDED_BG = new Color(233, 236, 242); // 종영/판매 중지 배지 배경색
	public static final Color COLOR_BADGE_ENDED_FG = new Color(95, 105, 120); // 종영/판매 중지 배지 글씨색
	
	public static final Color COLOR_SCHEDULE_BLOCK_BG = new Color(254, 242, 244); // 상영 시간표 회차 블록/활성 토글 배경색
	public static final Color COLOR_SCHEDULE_BLOCK_BORDER = new Color(243, 196, 204); // 상영 시간표 회차 블록/활성 토글 테두리색
	public static final Color COLOR_TABLE_HEADER_BG = new Color(243, 245, 248); // 관리자 시간표 테이블 헤더 배경색
	public static final Color COLOR_READONLY_BG = new Color(241, 243, 246); // 읽기 전용 입력/종료 시각 박스 배경색
	
	public static final Color COLOR_SEAT_DEMO_BG = new Color(235, 238, 244); // 관리자 예매 현황 시연 점유 좌석 배경색
	public static final Color COLOR_SEAT_DEMO_STRIPE = new Color(214, 219, 229); // 관리자 예매 현황 시연 점유 좌석 빗금색
    
    public static final String FONT = "Malgun Gothic";
    public static final Font FONT_TITLE = new Font(FONT, Font.BOLD, 20);
    public static final Font FONT_BANNER_TITLE = new Font(FONT, Font.BOLD, 34);
    public static final Font FONT_SUBTITLE = new Font(FONT, Font.BOLD, 15);
    public static final Font FONT_BODY = new Font(FONT, Font.PLAIN, 12);
    
    // 버튼 추가
    static public void addButton(JPanel panel, JButton button) {
    	button.setFont(new Font(FONT, Font.PLAIN, 12));
    	button.setPreferredSize(new Dimension(120, 40));
    	button.setAlignmentX(Component.LEFT_ALIGNMENT);
    	
    	button.putClientProperty("FlatLaf.style", "arc: 12");
    	
    	Dimension buttonSize = new Dimension(420, 30);
        button.setPreferredSize(buttonSize);
        button.setMinimumSize(buttonSize);
        button.setMaximumSize(buttonSize);
        
        panel.add(button);
        panel.add(Box.createVerticalStrut(10));
    }
    
    // 배너용 가로 배치 버튼 생성 (FlatLaf 둥근 모서리 적용)
    public static JButton createBannerButton(String text, Color bgColor) {
        JButton button = new JButton(text);
        button.setFont(new Font(FONT, Font.BOLD, 12));
        button.setBackground(bgColor);
        button.setForeground(Color.WHITE);
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setPreferredSize(new Dimension(95, 34));
        button.putClientProperty("FlatLaf.style", "arc: 10");
        return button;
    }
    
    // 패널 추가
    static public JPanel addPanel(JPanel panel, int height) {
    	panel.setBorder(BorderFactory.createCompoundBorder(
    		BorderFactory.createLineBorder(COLOR_BORDER, 1),
    		BorderFactory.createEmptyBorder(20, 20, 20, 20)
    	));
    	panel.setBackground(Color.WHITE);
    	
    	Dimension panelSize = new Dimension(360, height);
    	panel.setPreferredSize(panelSize);
    	panel.setMinimumSize(panelSize);
    	panel.setMaximumSize(panelSize);
    	
    	panel.putClientProperty("FlatLaf.style", "arc: 20");
    	
    	JPanel whitePanel = new JPanel(new GridBagLayout());
    	whitePanel.setBackground(Color.WHITE);
    	whitePanel.setPreferredSize(new Dimension(0, 0)); // 4:6 비율 유지용 초기화
    	whitePanel.add(panel);
        
        return whitePanel;
    }
    
    // 입력칸 추가
    static public void addField(JPanel form, String title, JTextField field) {
    	JLabel label = new JLabel(title);
        label.setFont(new Font(FONT, Font.BOLD, 12));
        label.setLabelFor(field);
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        
        Dimension fieldSize = new Dimension(420, 30);
        field.setPreferredSize(fieldSize);
        field.setMinimumSize(fieldSize);
        field.setMaximumSize(fieldSize);
        
        field.putClientProperty("FlatLaf.style", "arc: 12");
        
        form.add(label);
        form.add(Box.createVerticalStrut(10));
        form.add(field);
        form.add(Box.createVerticalStrut(10));
    }
    
    // 텍스트 추가
    public static JLabel addLabel(String text, Color color, Font font) {
        JLabel label = new JLabel(text);
        label.setFont(font);
        label.setForeground(color);
        return label;
    }
    
 // 이미지 전체가 보이도록 비율 유지 (Contain)
    public static void drawImageContain(
            Graphics2D g2, Image image, int panelWidth, int panelHeight) {

        if (image == null || image.getWidth(null) <= 0 || image.getHeight(null) <= 0) {
            return;
        }

        double scale = Math.min(
            (double) panelWidth / image.getWidth(null),
            (double) panelHeight / image.getHeight(null)
        );

        int imageWidth = (int) (image.getWidth(null) * scale);
        int imageHeight = (int) (image.getHeight(null) * scale);

        int x = (panelWidth - imageWidth) / 2;
        int y = (panelHeight - imageHeight) / 2;

        g2.drawImage(image, x, y, imageWidth, imageHeight, null);
    }


    // 패널을 꽉 채우도록 비율 유지 (Cover)
    public static void drawImageCover(
            Graphics2D g2, Image image, int panelWidth, int panelHeight) {

        if (image == null || image.getWidth(null) <= 0 || image.getHeight(null) <= 0) {
            return;
        }

        double scale = Math.max(
            (double) panelWidth / image.getWidth(null),
            (double) panelHeight / image.getHeight(null)
        );

        int imageWidth = (int) (image.getWidth(null) * scale);
        int imageHeight = (int) (image.getHeight(null) * scale);

        int x = (panelWidth - imageWidth) / 2;
        int y = (panelHeight - imageHeight) / 2;

        g2.drawImage(image, x, y, imageWidth, imageHeight, null);
    }
    
    public static JComboBox<String> createStyledComboBox(String[] items, int width) {
        JComboBox<String> combo = new JComboBox<>(items);
        combo.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        combo.setForeground(COLOR_TEXT_MAIN);
        combo.setBackground(Color.WHITE);
        combo.setPreferredSize(new Dimension(width, 40));
        combo.setBorder(new LineBorder(COLOR_BORDER, 1, true));
        return combo;
    }
    
    public static JButton createOutlineButton(String text, int width) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btn.setForeground(COLOR_TEXT_MAIN);
        btn.setBackground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setPreferredSize(new Dimension(width, 40));
        btn.setBorder(new LineBorder(COLOR_BORDER, 1, true));
        return btn;
    }
    
    public static JPanel createCardPanel() {
        return createCardPanel(20, 22, 20, 22);
    }

    public static JPanel createCardPanel(int top, int left, int bottom, int right) {
        JPanel panel = new JPanel();
        panel.setBackground(Color.WHITE);
        String hexBorder = String.format("#%02x%02x%02x",
                COLOR_BORDER.getRed(), COLOR_BORDER.getGreen(), COLOR_BORDER.getBlue());
        panel.putClientProperty("FlatLaf.style", "arc: 16; border: 1,1,1,1," + hexBorder);
        panel.setBorder(new javax.swing.border.CompoundBorder(
                panel.getBorder(),
                new EmptyBorder(top, left, bottom, right)
        ));
        return panel;
    }

}
