package cinema.client.auth;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import cinema.client.auth.MoviePanel.MovieItem;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;

public class HomePanel extends JPanel {
    private static final Color COLOR_BG = new Color(244, 246, 249);
    private static final Color COLOR_PRIMARY = new Color(220, 53, 69);
    private static final Color COLOR_DARK_BTN = new Color(52, 61, 78);
    private static final Color COLOR_TEXT_MAIN = new Color(33, 37, 41);
    private static final Color COLOR_TEXT_SUB = new Color(108, 117, 125);

    private final List<MovieItem> movies = new ArrayList<>();
    private final MovieDetail featuredDetail;
    private final Function<MovieSummary, MovieDetail> detailFetcher;
    private final Consumer<MovieItem> onBookMovie;
    private final Runnable onNavigateToAllMovies;

    // 1. 기존처럼 new HomePanel()로 바로 실행할 때 사용하는 기본 생성자
    public HomePanel() {
        this(null, null, null, null, null);
    }

    // 2. ClientMain에서 화면 전환 콜백만 연결할 때 사용하는 생성자
    public HomePanel(Consumer<MovieItem> onBookMovie, Runnable onNavigateToAllMovies) {
        this(null, null, null, onBookMovie, onNavigateToAllMovies);
    }

    // 3. 팀원 API 데이터(MovieItem 목록, 대표 영화 MovieDetail, 상세 조회 함수)를 모두 연결하는 생성자
    public HomePanel(List<MovieItem> movieList,
                     MovieDetail featuredDetail,
                     Function<MovieSummary, MovieDetail> detailFetcher,
                     Consumer<MovieItem> onBookMovie,
                     Runnable onNavigateToAllMovies) {
        if (movieList != null && !movieList.isEmpty()) {
            this.movies.addAll(movieList);
        } else {
            initDefaultMovies();
        }
        // 홈의 대표 영화와 상영작 카드는 기본순(defaultOrder)을 따름
        this.movies.sort(Comparator.comparingInt(m -> m.defaultOrder));

        this.featuredDetail = featuredDetail;
        this.detailFetcher = detailFetcher;
        this.onBookMovie = onBookMovie;
        this.onNavigateToAllMovies = onNavigateToAllMovies;

        initUI();
    }

    private void initDefaultMovies() {
        movies.add(new MovieItem(
                1, "듄", "DUNE", "12세", "SF", 155,
                LocalDate.of(2026, 11, 11), true, 1654000L, 9.1,
                "src/main/resources/movies/dune.jpg",
                "사막 행성 아라키스에서 폴이 자신의 운명과 마주한다.",
                null
        ));
        movies.add(new MovieItem(
                2, "폴2: 데드포인트", "FALL 2: DEAD POINT", "15세", "스릴러", 98,
                LocalDate.of(2026, 11, 11), false, 842000L, 8.4,
                "src/main/resources/movies/fall2.jpg",
                "해발 3,300미터의 위험한 산을 배경으로, 극한의 높이에서 살아남으려는 인물들의 사투를 그린 스릴러입니다.",
                null
        ));
        movies.add(new MovieItem(
                3, "라라랜드", "LA LA LAND", "12세", "뮤지컬", 128,
                LocalDate.of(2026, 11, 11), true, 3780000L, 9.4,
                "src/main/resources/movies/lalaland.jpg",
                "재즈 연주자 세바스찬과 배우 지망생 미아가 서로의 꿈과 사랑을 함께 그려 가는 뮤지컬 영화입니다.",
                null
        ));
        movies.add(new MovieItem(
                4, "최종면접", "THE FINAL INTERVIEW", "15세", "미스터리", 107,
                LocalDate.of(2026, 11, 4), false, 1120000L, 8.7,
                "src/main/resources/movies/final-interview.jpg",
                "한 명의 합격자를 가려야 하는 최종면접에서 지원자들의 숨겨진 비밀이 드러나는 미스터리 영화입니다.",
                null
        ));
        movies.add(new MovieItem(
                5, "극장판 치이카와: 인어 섬의 비밀", "CHIIKAWA THE MOVIE", "전체", "애니메이션", 99,
                LocalDate.of(2026, 9, 30), false, 1495000L, 9.3,
                "src/main/resources/movies/chiikawa.jpg",
                "수상한 초대장을 받은 치이카와와 친구들이 낯선 섬으로 향하며 벌어지는 모험을 그린 애니메이션입니다.",
                null
        ));
    }

    private void initUI() {
        setLayout(new BorderLayout());
        setBackground(COLOR_BG);

        JPanel mainContainer = new JPanel();
        mainContainer.setLayout(new BoxLayout(mainContainer, BoxLayout.Y_AXIS));
        mainContainer.setBackground(COLOR_BG);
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
        MovieItem featuredMovie = movies.get(0);

        // MovieDetail에 backdropRef가 있으면 우선 사용, 없으면 기본 히어로 이미지 사용
        String bannerImgPath = (featuredDetail != null && featuredDetail.backdropRef() != null && !featuredDetail.backdropRef().isBlank())
                ? featuredDetail.backdropRef()
                : "src/main/resources/movies/dune-hero.jpg";

        String heroTitle = featuredMovie.title;
        String heroMeta = String.format("%s 관람가  /  %s  /  %d분",
                featuredMovie.rating, featuredMovie.genre, featuredMovie.runtimeMinutes);
        String heroSynopsis = (featuredDetail != null && featuredDetail.synopsis() != null)
                ? featuredDetail.synopsis()
                : featuredMovie.synopsis;

        ImageIcon heroIcon = new ImageIcon(bannerImgPath);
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

                if (heroIcon.getIconWidth() > 0) {
                    g2.drawImage(heroImg, 0, 0, getWidth(), getHeight(), this);
                }

                GradientPaint darkOverlay = new GradientPaint(
                        0, 0, new Color(24, 33, 49),
                        getWidth() * 0.65f, 0, new Color(255, 255, 255, 0)
                );
                g2.setPaint(darkOverlay);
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

        JLabel titleLabel = new JLabel(heroTitle);
        titleLabel.setForeground(Color.WHITE);
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 34));

        JLabel metaLabel = new JLabel(heroMeta);
        metaLabel.setForeground(new Color(200, 205, 215));
        metaLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));

        JLabel descLabel = new JLabel(heroSynopsis);
        descLabel.setForeground(new Color(225, 230, 235));
        descLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btnRow.setOpaque(false);
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton bookHeroBtn = createStyledButton(heroTitle + " 예매", COLOR_PRIMARY, Color.WHITE);
        bookHeroBtn.addActionListener(e -> triggerBookMovie(featuredMovie));

        JButton detailHeroBtn = createStyledButton("영화 상세", COLOR_DARK_BTN, Color.WHITE);
        detailHeroBtn.addActionListener(e -> {
            String synopsis = heroSynopsis;
            if (featuredDetail == null && detailFetcher != null && featuredMovie.originSummary != null) {
                MovieDetail fetched = detailFetcher.apply(featuredMovie.originSummary);
                if (fetched != null && fetched.synopsis() != null) {
                    synopsis = fetched.synopsis();
                }
            }
            showHeroDetailDialog(featuredMovie, synopsis);
        });

        btnRow.add(bookHeroBtn);
        btnRow.add(detailHeroBtn);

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

        String[] movieTitles = movies.stream().map(m -> m.title).toArray(String[]::new);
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
        JButton searchBtn = createStyledButton("회차 조회", COLOR_PRIMARY, Color.WHITE);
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
        allMoviesBtn.addActionListener(e -> {
            if (onNavigateToAllMovies != null) {
                onNavigateToAllMovies.run();
            }
        });

        header.add(sectionTitle, BorderLayout.WEST);
        header.add(allMoviesBtn, BorderLayout.EAST);
        section.add(header, BorderLayout.NORTH);

        JPanel cardsGrid = new JPanel(new GridLayout(1, 5, 16, 0));
        cardsGrid.setOpaque(false);

        // 홈의 상영작 카드는 기본순 상위 5편을 표시
        List<MovieItem> topMovies = movies.stream().limit(5).collect(Collectors.toList());
        for (MovieItem m : topMovies) {
            cardsGrid.add(createMovieCard(m));
        }

        section.add(cardsGrid, BorderLayout.CENTER);
        return section;
    }

    private JPanel createMovieCard(MovieItem movie) {
        RoundedPanel card = new RoundedPanel(12, Color.WHITE);
        card.setLayout(new BorderLayout());
        card.setBorder(new EmptyBorder(10, 10, 12, 10));

        ImageIcon icon = new ImageIcon(movie.posterPath);
        Image posterImg = icon.getImage();

        JPanel posterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

                Shape clip = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 8, 8);
                g2.setClip(clip);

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

        JLabel ageBadge = new JLabel(movie.rating);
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

        JLabel titleLabel = new JLabel("<html><div style='width:145px;'>" + movie.title + "</div></html>");
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 13));
        titleLabel.setForeground(COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel metaLabel = new JLabel(movie.genre + " / " + movie.runtimeMinutes + "분");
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
        bookBtn.addActionListener(e -> triggerBookMovie(movie));

        card.add(posterPanel, BorderLayout.NORTH);
        card.add(infoPanel, BorderLayout.CENTER);
        card.add(bookBtn, BorderLayout.SOUTH);

        return card;
    }

    private void triggerBookMovie(MovieItem movie) {
        if (onBookMovie != null) {
            onBookMovie.accept(movie);
        } else {
            JOptionPane.showMessageDialog(this, "[" + movie.title + "] 예매 화면으로 이동합니다.");
        }
    }

    private void showHeroDetailDialog(MovieItem movie, String synopsisText) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, movie.title + " - 상세정보", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(680, 380);
        dialog.setLocationRelativeTo(this);
        dialog.setResizable(false);

        JPanel root = new JPanel(new BorderLayout(28, 0));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(28, 28, 24, 32));

        JPanel leftPanel = new JPanel();
        leftPanel.setLayout(new BoxLayout(leftPanel, BoxLayout.Y_AXIS));
        leftPanel.setOpaque(false);

        ImageIcon posterIcon = new ImageIcon(movie.posterPath);
        JPanel posterBox = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

                if (posterIcon.getIconWidth() > 0) {
                    g2.drawImage(posterIcon.getImage(), 0, 0, getWidth(), getHeight(), this);
                } else {
                    g2.setColor(new Color(45, 52, 64));
                    g2.fillRect(0, 0, getWidth(), getHeight());
                }
                g2.dispose();
            }
        };
        posterBox.setPreferredSize(new Dimension(160, 225));
        posterBox.setMaximumSize(new Dimension(160, 225));
        posterBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton bookBtn = createStyledButton("예매", COLOR_PRIMARY, Color.WHITE);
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

        JLabel titleLabel = new JLabel(movie.title);
        titleLabel.setFont(new Font("Malgun Gothic", Font.BOLD, 24));
        titleLabel.setForeground(COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel engTitleLabel = new JLabel(movie.englishTitle);
        engTitleLabel.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));
        engTitleLabel.setForeground(COLOR_TEXT_SUB);
        engTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel metaLabel = new JLabel(String.format("%s  /  %s  /  %d분",
                movie.rating, movie.genre, movie.runtimeMinutes));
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