package cinema.client.home;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.Image;

public class HomePanel extends JPanel {

    private static final Color COLOR_BG = new Color(244, 246, 249);
    private static final Color COLOR_PRIMARY = new Color(220, 53, 69);
    private static final Color COLOR_DARK_BTN = new Color(52, 61, 78);
    private static final Color COLOR_TEXT_MAIN = new Color(33, 37, 41);
    private static final Color COLOR_TEXT_SUB = new Color(108, 117, 125);

    public HomePanel() {
        setLayout(new BorderLayout());
        setBackground(COLOR_BG);

        // 메인 스크롤 콘텐츠 영역
        JPanel mainContainer = new JPanel();
        mainContainer.setLayout(new BoxLayout(mainContainer, BoxLayout.Y_AXIS));
        mainContainer.setBackground(COLOR_BG);
        mainContainer.setBorder(new EmptyBorder(20, 40, 30, 40));

        // 1. 상단 추천 상영작 배너 (듄)
        mainContainer.add(createHeroBanner());
        mainContainer.add(Box.createVerticalStrut(20));

        // 2. 빠른예매 영역
        mainContainer.add(createQuickBookingBar());
        mainContainer.add(Box.createVerticalStrut(25));

        // 3. 현재 상영작 헤더 및 5개 영화 카드 목록
        mainContainer.add(createMovieListSection());

        JScrollPane scrollPane = new JScrollPane(mainContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        add(scrollPane, BorderLayout.CENTER);
    }

    private JPanel createHeroBanner() {
    	ImageIcon heroIcon = new ImageIcon("src/main/resources/movies/dune-hero.jpg");
        Image heroImg = heroIcon.getImage();

        RoundedPanel banner = new RoundedPanel(16, Color.WHITE) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

                Shape clip = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 16, 16);
                g2.setClip(clip);

                // 1. 원본 사진 먼저 그리기
                if (heroIcon.getIconWidth() > 0) {
                    g2.drawImage(heroImg, 0, 0, getWidth(), getHeight(), this);
                }

                // 2. 왼쪽(불투명 하얀색) -> 오른쪽(투명) 그라데이션 덮기
                GradientPaint whiteOverlay = new GradientPaint(
                        0, 0, new Color(24, 33, 49),
                        getWidth() * 0.65f, 0, new Color(255, 255, 255, 0)
                );
                g2.setPaint(whiteOverlay);
                g2.fill(clip);

                g2.dispose();
            }
        };
    	
        banner.setLayout(new BorderLayout());
        banner.setMaximumSize(new Dimension(Integer.MAX_VALUE, 240));
        banner.setPreferredSize(new Dimension(1050, 240));
        banner.setBorder(new EmptyBorder(28, 35, 28, 35));

        JPanel infoBox = new JPanel();
        infoBox.setLayout(new BoxLayout(infoBox, BoxLayout.Y_AXIS));
        infoBox.setOpaque(false);

        JLabel badgeLabel = new JLabel("추천 상영작");
        badgeLabel.setForeground(new Color(226, 137, 156));
        badgeLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 12));

        JLabel titleLabel = new JLabel("듄");
        titleLabel.setForeground(Color.WHITE);
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 34));

        JLabel metaLabel = new JLabel("12세 관람가  /  SF  /  155분");
        metaLabel.setForeground(new Color(200, 205, 215));
        metaLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));

        JLabel descLabel = new JLabel("사막 행성 아라키스에서 폴이 자신의 운명과 마주한다.");
        descLabel.setForeground(new Color(225, 230, 235));
        descLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btnRow.setOpaque(false);
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        btnRow.add(createStyledButton("듄 예매", COLOR_PRIMARY, Color.WHITE));
        btnRow.add(createStyledButton("영화 상세", COLOR_DARK_BTN, Color.WHITE));

        infoBox.add(badgeLabel);
        infoBox.add(Box.createVerticalStrut(6));
        infoBox.add(titleLabel);
        infoBox.add(Box.createVerticalStrut(6));
        infoBox.add(metaLabel);
        infoBox.add(Box.createVerticalStrut(8));
        infoBox.add(descLabel);
        infoBox.add(Box.createVerticalStrut(18));
        infoBox.add(btnRow);

        banner.add(infoBox, BorderLayout.WEST);
        return banner;
    }

    private JPanel createQuickBookingBar() {
        RoundedPanel quickBar = new RoundedPanel(12, Color.WHITE);
        quickBar.setLayout(new BorderLayout(20, 0));
        quickBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 82));
        quickBar.setPreferredSize(new Dimension(1050, 82));
        quickBar.setBorder(new EmptyBorder(14, 25, 14, 25));

        JLabel title = new JLabel("빠른예매");
        title.setFont(new Font("Malgun Gothic", Font.BOLD, 16));
        title.setForeground(COLOR_TEXT_MAIN);
        quickBar.add(title, BorderLayout.WEST);

        JPanel centerFields = new JPanel(new GridLayout(1, 3, 15, 0));
        centerFields.setOpaque(false);

        JComboBox<String> movieCombo = new JComboBox<>(new String[]{
                "듄", "극장판 치이카와: 인어 섬의 비밀", "폴2: 데드포인트", "최종면접", "라라랜드"
        });
        JComboBox<String> dateCombo = new JComboBox<>(new String[]{
                "11월 27일 (금)", "11월 28일 (토)", "11월 29일 (일)"
        });
        JComboBox<String> timeCombo = new JComboBox<>(new String[]{
                "전체", "조조 (06:00~)", "일반 (10:00~)", "심야 (23:00~)"
        });

        centerFields.add(createLabeledCombo("영화", movieCombo));
        centerFields.add(createLabeledCombo("관람일", dateCombo));
        centerFields.add(createLabeledCombo("시간대", timeCombo));

        quickBar.add(centerFields, BorderLayout.CENTER);

        JPanel rightBtnBox = new JPanel(new GridBagLayout());
        rightBtnBox.setOpaque(false);
        JButton searchBtn = createStyledButton("회차 조회", COLOR_PRIMARY, Color.WHITE);
        searchBtn.setPreferredSize(new Dimension(110, 38));
        searchBtn.addActionListener(e -> {
            String msg = String.format("선택 조건: [%s / %s / %s]",
                    movieCombo.getSelectedItem(), dateCombo.getSelectedItem(), timeCombo.getSelectedItem());
            JOptionPane.showMessageDialog(this, msg, "회차 조회", JOptionPane.INFORMATION_MESSAGE);
        });
        rightBtnBox.add(searchBtn);

        quickBar.add(rightBtnBox, BorderLayout.EAST);
        return quickBar;
    }

    private JPanel createLabeledCombo(String labelText, JComboBox<String> comboBox) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);

        JLabel label = new JLabel(labelText);
        label.setFont(new Font("Malgun Gothic", Font.PLAIN, 11));
        label.setForeground(COLOR_TEXT_SUB);

        comboBox.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));
        comboBox.setBackground(Color.WHITE);

        panel.add(label, BorderLayout.NORTH);
        panel.add(comboBox, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createMovieListSection() {
        JPanel section = new JPanel(new BorderLayout(0, 14));
        section.setOpaque(false);

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel sectionTitle = new JLabel("현재 상영작");
        sectionTitle.setFont(new Font("Malgun Gothic", Font.BOLD, 18));
        sectionTitle.setForeground(COLOR_TEXT_MAIN);

        JButton allMoviesBtn = new JButton("전체 영화");
        allMoviesBtn.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
        allMoviesBtn.setBackground(Color.WHITE);
        allMoviesBtn.setFocusPainted(false);
        allMoviesBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));

        header.add(sectionTitle, BorderLayout.WEST);
        header.add(allMoviesBtn, BorderLayout.EAST);
        section.add(header, BorderLayout.NORTH);

        JPanel cardsGrid = new JPanel(new GridLayout(1, 5, 16, 0));
        cardsGrid.setOpaque(false);

        Object[][] movies = {
                {"12세", "듄", "SF / 155분", "src/main/resources/movies/dune.jpg"},
                {"전체", "극장판 치이카와: 인어 섬의 비밀", "애니메이션 / 99분", "src/main/resources/movies/chiikawa.jpg"},
                {"15세", "폴2: 데드포인트", "스릴러 / 98분", "src/main/resources/movies/fall2.jpg"},
                {"15세", "최종면접", "미스터리 / 107분", "src/main/resources/movies/final-interview.jpg"},
                {"12세", "라라랜드", "뮤지컬 / 128분", "src/main/resources/movies/lalaland.jpg"}
        };

        for (Object[] m : movies) {
        	cardsGrid.add(createMovieCard((String) m[0], (String) m[1], (String) m[2], (String) m[3]));
        }

        section.add(cardsGrid, BorderLayout.CENTER);
        return section;
    }

    private JPanel createMovieCard(String ageRating, String title, String meta, String imagePath) {
        RoundedPanel card = new RoundedPanel(12, Color.WHITE);
        card.setLayout(new BorderLayout());
        card.setBorder(new EmptyBorder(10, 10, 12, 10));
        
        // 이미지 로드
        ImageIcon icon = new ImageIcon(imagePath);
        Image posterImg = icon.getImage();

        JPanel posterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

                // 둥근 모서리 영역 설정
                Shape clip = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 8, 8);
                g2.setClip(clip);

                // 이미지가 정상 로드되었으면 꽉 차게 그리기, 아니면 회색 배경
                if (icon.getIconWidth() > 0) {
                    g2.drawImage(posterImg, 0, 0, getWidth(), getHeight(), this);
                } else {
                    g2.setColor(new Color(220, 224, 230));
                    g2.fill(clip);
                }
                g2.dispose();
            }
        };
        posterPanel.setOpaque(false);
        posterPanel.setPreferredSize(new Dimension(0, 230));

        JLabel ageBadge = new JLabel(ageRating);
        ageBadge.setOpaque(true);
        ageBadge.setBackground(new Color(30, 35, 45, 210));
        ageBadge.setForeground(Color.WHITE);
        ageBadge.setFont(new Font("Malgun Gothic", Font.BOLD, 11));
        ageBadge.setBorder(new EmptyBorder(3, 7, 3, 7));
        posterPanel.add(ageBadge);

        JPanel infoPanel = new JPanel();
        infoPanel.setLayout(new BoxLayout(infoPanel, BoxLayout.Y_AXIS));
        infoPanel.setOpaque(false);
        infoPanel.setBorder(new EmptyBorder(10, 2, 10, 2));

        JLabel titleLabel = new JLabel("<html><div style='width:145px;'>" + title + "</div></html>");
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 13));
        titleLabel.setForeground(COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel metaLabel = new JLabel(meta);
        metaLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 11));
        metaLabel.setForeground(COLOR_TEXT_SUB);
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        infoPanel.add(titleLabel);
        infoPanel.add(Box.createVerticalStrut(4));
        infoPanel.add(metaLabel);

        JButton bookBtn = new JButton("예매");
        bookBtn.setFont(new Font("Malgun Gothic", Font.BOLD, 12));
        bookBtn.setForeground(COLOR_TEXT_MAIN);
        bookBtn.setBackground(new Color(248, 249, 250));
        bookBtn.setFocusPainted(false);
        bookBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        bookBtn.addActionListener(e ->
                JOptionPane.showMessageDialog(this, "[" + title + "] 예매 화면으로 이동합니다.")
        );

        card.add(posterPanel, BorderLayout.NORTH);
        card.add(infoPanel, BorderLayout.CENTER);
        card.add(bookBtn, BorderLayout.SOUTH);

        return card;
    }

    private JButton createStyledButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("Malgun Gothic", Font.BOLD, 12));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setBorder(new EmptyBorder(8, 16, 8, 16));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        return btn;
    }

    static class RoundedPanel extends JPanel {
    	private final int radius;
        private Color bgColor;
        private ImageIcon bgImage;

        // 기존 색깔 배경용 생성자
        public RoundedPanel(int radius, Color bgColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            setOpaque(false);
        }

        // 사진 배경용 생성자 추가
        public RoundedPanel(int radius, ImageIcon bgImage) {
            this.radius = radius;
            this.bgImage = bgImage;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            Shape clip = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), radius, radius);
            g2.setClip(clip);

            if (bgImage != null && bgImage.getIconWidth() > 0) {
                g2.drawImage(bgImage.getImage(), 0, 0, getWidth(), getHeight(), this);
            } else if (bgColor != null) {
                g2.setColor(bgColor);
                g2.fill(clip);
            }

            g2.dispose();
            super.paintComponent(g);
        }
    }
}
