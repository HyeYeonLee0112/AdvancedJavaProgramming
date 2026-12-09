package cinema.client.home;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Window;
import java.awt.geom.RoundRectangle2D;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;

import cinema.client.auth.UI;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;

public class HomePanel extends JPanel {
    private final List<MovieSummary> movies = new ArrayList<>();
    private final Consumer<MovieSummary> onBookMovie;
    private final Runnable onNavigateToAllMovies;
    private final Function<MovieSummary, MovieDetail> detailFetcher;

    private HeroBannerPanel heroBanner;

    public HomePanel(
            List<MovieSummary> movies,
            Function<MovieSummary, MovieDetail> detailFetcher,
            Consumer<MovieSummary> onBookMovie,
            Runnable onNavigateToAllMovies
    ) {
        if (movies != null) {
            this.movies.addAll(movies);
        }

        this.detailFetcher = detailFetcher;
        this.onBookMovie = onBookMovie;
        this.onNavigateToAllMovies = onNavigateToAllMovies;

        createPanel();
    }
    
    private void createPanel() {
    	setLayout(new BorderLayout());
        setBackground(UI.COLOR_BG);

        JPanel mainContainer = new JPanel();
        mainContainer.setLayout(new BoxLayout(mainContainer, BoxLayout.Y_AXIS));
        mainContainer.setBackground(UI.COLOR_BG);
        mainContainer.setBorder(new EmptyBorder(20, 40, 30, 40));

        // 1. 상단 추천 상영작 배너 (기본순 1번 영화 또는 전달받은 featuredDetail 사용)
        mainContainer.add(createHeroBanner());
        mainContainer.add(Box.createVerticalStrut(20));

        // 2. 빠른예매 영역
        mainContainer.add(createQuickBookingBar());
        mainContainer.add(Box.createVerticalStrut(25));

        // 3. 현재 상영작 헤더 및 최대 5개 영화 카드 목록
        mainContainer.add(createMovieListSection());

        JScrollPane scrollPane = new JScrollPane(mainContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        add(scrollPane, BorderLayout.CENTER);
    }
    
    private JPanel createHeroBanner() {
        heroBanner = new HeroBannerPanel();
        
        // 예매 버튼이나 상세 버튼 이벤트 연결
//        heroBanner.getReserveButton().addActionListener(e -> { ... });
        
        return heroBanner;
    }

//    // 나중에 로그인하거나 예매 내역 알고리즘이 돌았을 때 호출
//    public void refreshBanner(Movie recommendedMovie) {
//        heroBanner.updateBannerWithFade(recommendedMovie);
//    }

    private JPanel createQuickBookingBar() {
        RoundedPanel quickBar = new RoundedPanel(12, Color.WHITE);
        quickBar.setLayout(new BorderLayout(20, 0));
        quickBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 82));
        quickBar.setPreferredSize(new Dimension(1050, 82));
        quickBar.setBorder(new EmptyBorder(14, 25, 14, 25));

        JLabel title = new JLabel("빠른예매");
        title.setFont(new Font("Malgun Gothic", Font.BOLD, 16));
        title.setForeground(UI.COLOR_TEXT_MAIN);
        quickBar.add(title, BorderLayout.WEST);

        JPanel centerFields = new JPanel(new GridLayout(1, 3, 15, 0));
        centerFields.setOpaque(false);

        String[] movieTitles = movies.stream()
                .map(MovieSummary::title)
                .toArray(String[]::new);
        JComboBox<String> movieCombo = new JComboBox<>(movieTitles);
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
        JButton searchBtn = createStyledButton("회차 조회", UI.COLOR_PRIMARY, Color.WHITE);
        searchBtn.setPreferredSize(new Dimension(110, 38));
        searchBtn.addActionListener(e -> {
            int idx = movieCombo.getSelectedIndex();
            if (idx >= 0 && idx < movies.size()) {
                triggerBookMovie(movies.get(idx));
            }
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
        label.setForeground(UI.COLOR_TEXT_SUB);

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
        sectionTitle.setFont(new Font("맑은 고딕", Font.BOLD, 18));
        sectionTitle.setForeground(UI.COLOR_TEXT_MAIN);

        JButton allMoviesBtn = new JButton("전체 영화");
        allMoviesBtn.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        allMoviesBtn.setBackground(Color.WHITE);
        allMoviesBtn.setFocusPainted(false);
        allMoviesBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));

        allMoviesBtn.addActionListener(e -> {
            if (onNavigateToAllMovies != null) {
                onNavigateToAllMovies.run();
            }
        });

        header.add(sectionTitle, BorderLayout.WEST);
        header.add(allMoviesBtn, BorderLayout.EAST);

        section.add(header, BorderLayout.NORTH);

        JPanel cardsGrid = new JPanel(new GridLayout(1, 5, 20, 0));
        cardsGrid.setOpaque(false);

        List<MovieSummary> topMovies = movies.stream()
                .limit(5)
                .collect(Collectors.toList());

        for (MovieSummary movie : topMovies) {
            cardsGrid.add(createMovieCard(movie));
        }

        section.add(cardsGrid, BorderLayout.CENTER);

        return section;
    }

    private JPanel createMovieCard(MovieSummary movie) {
        RoundedPanel card = new RoundedPanel(14, Color.WHITE);
        card.setLayout(new BorderLayout());

        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(224, 227, 234), 1, true),
                new EmptyBorder(0, 0, 14, 0)
        ));

        // 포스터 이미지
        URL posterUrl = movie.posterRef() == null
                ? null
                : getClass().getResource(movie.posterRef());

        ImageIcon posterIcon = posterUrl != null
                ? new ImageIcon(posterUrl)
                : new ImageIcon();

        JPanel posterPanel = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 10, 10)
        ) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);

                Graphics2D g2 = (Graphics2D) g.create();

                g2.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );

                g2.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR
                );

                Shape clip = new RoundRectangle2D.Double(
                        0, 0, getWidth(), getHeight(), 14, 14
                );

                g2.clip(clip);

                if (posterIcon.getIconWidth() > 0) {
                    Image image = posterIcon.getImage();

                    int imageWidth = posterIcon.getIconWidth();
                    int imageHeight = posterIcon.getIconHeight();

                    double scale = Math.min(
                            (double) getWidth() / imageWidth,
                            (double) getHeight() / imageHeight
                    );

                    int drawWidth = (int) (imageWidth * scale);
                    int drawHeight = (int) (imageHeight * scale);

                    int x = (getWidth() - drawWidth) / 2;
                    int y = (getHeight() - drawHeight) / 2;

                    g2.drawImage(
                            image,
                            x, y,
                            drawWidth, drawHeight,
                            null
                    );
                } else {
                    g2.setColor(new Color(45, 52, 64));
                    g2.fillRect(0, 0, getWidth(), getHeight());

                    g2.setColor(Color.WHITE);
                    g2.setFont(new Font("맑은 고딕", Font.BOLD, 14));
                    g2.drawString(movie.title(), 14, getHeight() / 2);
                }

                g2.dispose();
            }
        };

        posterPanel.setOpaque(false);
        posterPanel.setPreferredSize(new Dimension(160, 240));

        // 관람등급 배지
        RoundedPanel badge = new RoundedPanel(
                6,
                new Color(25, 28, 36, 210)
        );

        badge.setLayout(new GridBagLayout());
        badge.setBorder(new EmptyBorder(3, 8, 3, 8));

        JLabel badgeText = new JLabel(movie.rating());
        badgeText.setFont(new Font("맑은 고딕", Font.BOLD, 11));
        badgeText.setForeground(Color.WHITE);

        badge.add(badgeText);
        posterPanel.add(badge);

        // 영화 정보
        JPanel infoPanel = new JPanel();
        infoPanel.setLayout(new BoxLayout(infoPanel, BoxLayout.Y_AXIS));
        infoPanel.setOpaque(false);
        infoPanel.setBorder(new EmptyBorder(12, 14, 10, 14));

        JLabel titleLabel = new JLabel(
                "<html><div style='width:165px;'>"
                        + movie.title()
                        + "</div></html>"
        );

        titleLabel.setFont(new Font("맑은 고딕", Font.BOLD, 15));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleLabel.setPreferredSize(new Dimension(190, 42));
        titleLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        titleLabel.setVerticalAlignment(SwingConstants.TOP);

        JLabel genreRuntimeLabel = new JLabel(
                movie.genre() + " · " + movie.runtimeMinutes() + "분"
        );

        genreRuntimeLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        genreRuntimeLabel.setForeground(UI.COLOR_TEXT_SUB);
        genreRuntimeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        infoPanel.add(titleLabel);
        infoPanel.add(Box.createVerticalStrut(6));
        infoPanel.add(genreRuntimeLabel);

        // 상세정보 / 예매 버튼
        JPanel btnPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        btnPanel.setOpaque(false);
        btnPanel.setBorder(new EmptyBorder(4, 14, 0, 14));

        JButton detailBtn = createCardButton(
                "상세정보",
                Color.WHITE,
                UI.COLOR_TEXT_MAIN,
                new Color(224, 227, 234)
        );

        detailBtn.addActionListener(e -> {
            String synopsis = "";

            if (detailFetcher != null) {
                MovieDetail detail = detailFetcher.apply(movie);

                if (detail != null) {
                    synopsis = detail.synopsis();
                }
            }

            showHeroDetailDialog(movie, synopsis);
        });

        JButton bookBtn = createCardButton(
                "예매",
                UI.COLOR_RED_BTN,
                Color.WHITE,
                UI.COLOR_RED_BTN
        );

        bookBtn.addActionListener(e -> triggerBookMovie(movie));

        btnPanel.add(detailBtn);
        btnPanel.add(bookBtn);

        JPanel bottomWrapper = new JPanel(new BorderLayout());
        bottomWrapper.setOpaque(false);
        bottomWrapper.add(infoPanel, BorderLayout.CENTER);
        bottomWrapper.add(btnPanel, BorderLayout.SOUTH);

        card.add(posterPanel, BorderLayout.NORTH);
        card.add(bottomWrapper, BorderLayout.CENTER);

        return card;
    }

    private void triggerBookMovie(MovieSummary movie) {
        if (onBookMovie != null) {
            onBookMovie.accept(movie);
        } else {
            JOptionPane.showMessageDialog(this, "[" + movie.title() + "] 예매 화면으로 이동합니다.");
        }
    }

    private void showHeroDetailDialog(MovieSummary movie, String synopsisText) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, movie.title() + " - 상세정보", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(680, 380);
        dialog.setLocationRelativeTo(this);
        dialog.setResizable(false);

        JPanel root = new JPanel(new BorderLayout(28, 0));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(28, 28, 24, 32));

        JPanel leftPanel = new JPanel();
        leftPanel.setLayout(new BoxLayout(leftPanel, BoxLayout.Y_AXIS));
        leftPanel.setOpaque(false);

        URL posterUrl = getClass().getResource(movie.posterRef());

        ImageIcon posterIcon = posterUrl != null
                ? new ImageIcon(posterUrl)
                : new ImageIcon();

//        Image posterImg = posterIcon.getImage();
        
        JPanel posterBox = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);

                Graphics2D g2 = (Graphics2D) g.create();

                g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
                );

                g2.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR
                );

                int panelWidth = getWidth();
                int panelHeight = getHeight();

                // 배경색
                g2.setColor(new Color(220, 224, 230));
                g2.fillRoundRect(0, 0, panelWidth, panelHeight, 8, 8);

                if (posterIcon.getIconWidth() > 0
                        && posterIcon.getIconHeight() > 0) {

                	UI.drawImageContain(
                		    g2, posterIcon.getImage(), getWidth(), getHeight()
                	);
                }

                g2.dispose();
            }
        };
        posterBox.setPreferredSize(new Dimension(160, 225));
        posterBox.setMaximumSize(new Dimension(160, 225));
        posterBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton bookBtn = createStyledButton("예매", UI.COLOR_RED_BTN, Color.WHITE);
        bookBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        bookBtn.addActionListener(e -> {
            dialog.dispose();
            triggerBookMovie(movie);
        });

        leftPanel.add(posterBox);
        leftPanel.add(Box.createVerticalStrut(14));
        leftPanel.add(bookBtn);

        JPanel rightPanel = new JPanel();
        rightPanel.setLayout(new BoxLayout(rightPanel, BoxLayout.Y_AXIS));
        rightPanel.setOpaque(false);

        JLabel titleLabel = new JLabel(movie.title());
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 24));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel engTitleLabel = new JLabel(movie.englishTitle());
        engTitleLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));
        engTitleLabel.setForeground(UI.COLOR_TEXT_SUB);
        engTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel metaLabel = new JLabel(String.format("%s  /  %s  /  %d분",
                movie.rating(), movie.genre(), movie.runtimeMinutes()));
        metaLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 14));
        metaLabel.setForeground(new Color(45, 50, 60));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextArea synopsisArea = new JTextArea(synopsisText);
        synopsisArea.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));
        synopsisArea.setForeground(new Color(95, 100, 110));
        synopsisArea.setLineWrap(true);
        synopsisArea.setWrapStyleWord(true);
        synopsisArea.setEditable(false);
        synopsisArea.setOpaque(false);
        synopsisArea.setBorder(null);
        synopsisArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        synopsisArea.setMaximumSize(new Dimension(430, 120));

        rightPanel.add(titleLabel);
        rightPanel.add(Box.createVerticalStrut(4));
        rightPanel.add(engTitleLabel);
        rightPanel.add(Box.createVerticalStrut(12));
        rightPanel.add(metaLabel);
        rightPanel.add(Box.createVerticalStrut(20));
        rightPanel.add(synopsisArea);

        root.add(leftPanel, BorderLayout.WEST);
        root.add(rightPanel, BorderLayout.CENTER);

        dialog.setContentPane(root);
        dialog.setVisible(true);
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
    
    private JButton createCardButton(
            String text,
            Color bg,
            Color fg,
            Color borderColor
    ) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setPreferredSize(new Dimension(80, 34));
        btn.setBorder(new LineBorder(borderColor, 1, true));

        return btn;
    }

    static class RoundedPanel extends JPanel {
        private final int radius;
        private Color bgColor;
        private ImageIcon bgImage;

        public RoundedPanel(int radius, Color bgColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            setOpaque(false);
        }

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