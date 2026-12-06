package cinema.client.movie;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;

import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import cinema.client.auth.UI;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;

public class MoviePanel extends JPanel {

    private static final Color COLOR_BG = new Color(246, 247, 250);
    private static final Color COLOR_PRIMARY = new Color(190, 24, 60);
    private static final Color COLOR_TEXT_MAIN = new Color(25, 28, 36);
    private static final Color COLOR_TEXT_SUB = new Color(115, 120, 130);
    private static final Color COLOR_BORDER = new Color(224, 227, 234);
    private static final String PLACEHOLDER_SEARCH = "영화 제목 검색";

    
    public static class MovieItem {
        public final int defaultOrder;
        public final String title;
        public final String englishTitle;
        public final String rating;
        public final String genre;
        public final int runtimeMinutes;
        public final LocalDate releaseDate;
        public final boolean isReRelease;
        public final long audienceCount;
        public final double score;
        public final String posterPath;
        public final String synopsis;
        public final MovieSummary originSummary;

        public MovieItem(int defaultOrder, String title, String englishTitle, String rating, String genre,
                         int runtimeMinutes, LocalDate releaseDate, boolean isReRelease, long audienceCount,
                         double score, String posterPath, String synopsis, MovieSummary originSummary) {
            this.defaultOrder = defaultOrder;
            this.title = title;
            this.englishTitle = englishTitle;
            this.rating = rating;
            this.genre = genre;
            this.runtimeMinutes = runtimeMinutes;
            this.releaseDate = releaseDate;
            this.isReRelease = isReRelease;
            this.audienceCount = audienceCount;
            this.score = score;
            this.posterPath = posterPath;
            this.synopsis = synopsis;
            this.originSummary = originSummary;
        }
    }

    private final List<MovieItem> allMovies = new ArrayList<>();
    private final Function<MovieSummary, MovieDetail> detailFetcher;
    private final Consumer<MovieItem> onBookMovie;

    // UI 필드 선언
    private JTextField searchField;
    private JComboBox<String> genreCombo;
    private JComboBox<String> ratingCombo;
    private JComboBox<String> sortCombo;
    private JLabel countLabel;
    private JPanel gridContainer;
    private int availableGridWidth = 0;
    private int currentGridColumns = 5;
    private Timer resizeTimer;
    private static final int MAX_CARD_WIDTH = 240;
    private static final int CARD_GAP = 20;

    // 기본 더미 데이터 실행용 생성자
    public MoviePanel(Consumer<MovieItem> onBookMovie) {
        this.detailFetcher = null;
        this.onBookMovie = onBookMovie;
        initDummyMovies();
        initUI();
        applyFilterAndSort();
    }

    // API 연동용 생성자
    public MoviePanel(List<MovieSummary> movies,
                      Function<MovieSummary, MovieDetail> detailFetcher,
                      Consumer<MovieItem> onBookMovie) {

        this.detailFetcher = detailFetcher;
        this.onBookMovie = onBookMovie;

        if (movies != null) {
            int order = 0;

            for (MovieSummary movie : movies) {
                this.allMovies.add(new MovieItem(
                        order++,
                        movie.title(),
                        movie.englishTitle(),
                        movie.rating(),
                        movie.genre(),
                        movie.runtimeMinutes(),
                        movie.releaseDate(),
                        movie.rerelease(),
                        movie.audienceCount() != null
                                ? movie.audienceCount() : 0L,
                        movie.score() != null
                                ? movie.score().doubleValue() : 0.0,
                        movie.posterRef(),
                        "",
                        movie
                ));
            }
        }

        initUI();
        applyFilterAndSort();
    }

    private void initDummyMovies() {
        allMovies.add(new MovieItem(
                1, "듄", "DUNE", "12세", "SF", 155,
                LocalDate.of(2026, 11, 11), true, 1654000L, 9.1,
                "src/main/resources/movies/dune.jpg",
                "ㅁㅁ",
                null
        ));
        allMovies.add(new MovieItem(
                2, "폴2: 데드포인트", "FALL 2: DEAD POINT", "15세", "스릴러", 98,
                LocalDate.of(2026, 11, 11), false, 842000L, 8.4,
                "src/main/resources/movies/fall2.jpg",
                "해발 3,300미터의 위험한 산을 배경으로, 극한의 높이에서 살아남으려는 인물들의 사투를 그린 스릴러입니다.",
                null
        ));
        allMovies.add(new MovieItem(
                3, "라라랜드", "LA LA LAND", "12세", "뮤지컬", 128,
                LocalDate.of(2026, 11, 11), true, 3780000L, 9.4,
                "src/main/resources/movies/lalaland.jpg",
                "재즈 연주자 세바스찬과 배우 지망생 미아가 서로의 꿈과 사랑을 함께 그려 가는 뮤지컬 영화입니다.",
                null
        ));
        allMovies.add(new MovieItem(
                4, "최종면접", "THE FINAL INTERVIEW", "15세", "미스터리", 107,
                LocalDate.of(2026, 11, 4), false, 1120000L, 8.7,
                "src/main/resources/movies/final-interview.jpg",
                "한 명의 합격자를 가려야 하는 최종면접에서 지원자들의 숨겨진 비밀이 드러나는 미스터리 영화입니다.",
                null
        ));
        allMovies.add(new MovieItem(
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

        JPanel contentWrapper = new JPanel();
        contentWrapper.setLayout(new BoxLayout(contentWrapper, BoxLayout.Y_AXIS));
        contentWrapper.setBackground(COLOR_BG);
        contentWrapper.setBorder(new EmptyBorder(32, 48, 36, 48));

        JPanel headerPanel = new JPanel();
        headerPanel.setLayout(new BoxLayout(headerPanel, BoxLayout.Y_AXIS));
        headerPanel.setOpaque(false);
        headerPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel pageTitle = new JLabel("현재 상영작");
        pageTitle.setFont(new Font("맑은 고딕", Font.BOLD, 28));
        pageTitle.setForeground(COLOR_TEXT_MAIN);

        JLabel pageSub = new JLabel("제목, 장르, 관람등급으로 상영작을 찾아보세요.");
        pageSub.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        pageSub.setForeground(COLOR_TEXT_SUB);

        headerPanel.add(pageTitle);
        headerPanel.add(Box.createVerticalStrut(6));
        headerPanel.add(pageSub);

        JPanel searchBar = createSearchBar();
        searchBar.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel sortBar = createSortBar();
        sortBar.setAlignmentX(Component.LEFT_ALIGNMENT);

        gridContainer = new JPanel(
        	    new GridLayout(0, currentGridColumns, 20, 24)
        );
        gridContainer.setBackground(COLOR_BG);
        gridContainer.setBorder(new EmptyBorder(4, 2, 16, 2));

        JPanel gridTopAlignWrapper = new ScrollablePanel(new GridBagLayout());
        gridTopAlignWrapper.setBackground(COLOR_BG);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 1.0;
        gbc.anchor = GridBagConstraints.NORTH;
        gbc.fill = GridBagConstraints.NONE;

        gridTopAlignWrapper.add(gridContainer, gbc);
        
        JScrollPane scrollPane = new JScrollPane(gridTopAlignWrapper);
        scrollPane.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE)
        );
        scrollPane.setBorder(null);
        scrollPane.setBackground(COLOR_BG);
        scrollPane.getViewport().setBackground(COLOR_BG);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.setAlignmentX(Component.LEFT_ALIGNMENT);
        // 창 크기 변경이 잠시 멈춘 뒤 레이아웃 갱신
        resizeTimer = new Timer(80, e -> {
            updateResponsiveGrid(
                    scrollPane.getViewport().getWidth()
            );
        });

        resizeTimer.setRepeats(false);

        scrollPane.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                resizeTimer.restart();
            }
        });

        contentWrapper.add(headerPanel);
        contentWrapper.add(Box.createVerticalStrut(22));
        contentWrapper.add(searchBar);
        contentWrapper.add(Box.createVerticalStrut(22));
        contentWrapper.add(sortBar);
        contentWrapper.add(Box.createVerticalStrut(14));
        contentWrapper.add(scrollPane);

        add(contentWrapper, BorderLayout.CENTER);
        SwingUtilities.invokeLater(() -> {
            updateResponsiveGrid(
                    scrollPane.getViewport().getWidth()
            );
        });
    }

    private JPanel createSearchBar() {
        RoundedPanel bar = new RoundedPanel(14, Color.WHITE);
        bar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(COLOR_BORDER, 1, true),
                new EmptyBorder(16, 20, 16, 20)
        ));
        bar.setLayout(new BorderLayout(16, 0));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));

        searchField = new JTextField(PLACEHOLDER_SEARCH);
        searchField.setFont(new Font("맑은 고딕", Font.PLAIN, 14));
        searchField.setForeground(COLOR_TEXT_SUB);
        searchField.setPreferredSize(new Dimension(520, 42));
        searchField.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(COLOR_BORDER, 1, true),
                new EmptyBorder(0, 14, 0, 14)
        ));

        searchField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                if (searchField.getText().equals(PLACEHOLDER_SEARCH)) {
                    searchField.setText("");
                    searchField.setForeground(COLOR_TEXT_MAIN);
                }
            }

            @Override
            public void focusLost(FocusEvent e) {
                if (searchField.getText().trim().isEmpty()) {
                    searchField.setText(PLACEHOLDER_SEARCH);
                    searchField.setForeground(COLOR_TEXT_SUB);
                }
            }
        });
        searchField.addActionListener(e -> applyFilterAndSort());

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightControls.setOpaque(false);

        genreCombo = createStyledComboBox(new String[]{"전체 장르", "SF", "스릴러", "뮤지컬", "미스터리", "애니메이션"}, 140);
        ratingCombo = createStyledComboBox(new String[]{"전체 등급", "전체", "12세", "15세", "청불"}, 130);

        genreCombo.addActionListener(e -> applyFilterAndSort());
        ratingCombo.addActionListener(e -> applyFilterAndSort());

        JButton searchBtn = createOutlineButton("검색", 74);
        searchBtn.addActionListener(e -> applyFilterAndSort());

        JButton resetBtn = createOutlineButton("초기화", 82);
        resetBtn.addActionListener(e -> resetFilters());

        rightControls.add(genreCombo);
        rightControls.add(ratingCombo);
        rightControls.add(searchBtn);
        rightControls.add(resetBtn);

        bar.add(searchField, BorderLayout.CENTER);
        bar.add(rightControls, BorderLayout.EAST);
        return bar;
    }

    private JPanel createSortBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

        countLabel = new JLabel("검색 결과 5편 / 전체 5편");
        countLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        countLabel.setForeground(COLOR_TEXT_SUB);

        JPanel rightSort = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightSort.setOpaque(false);

        JLabel sortText = new JLabel("정렬");
        sortText.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        sortText.setForeground(COLOR_TEXT_SUB);

        sortCombo = createStyledComboBox(new String[]{"기본순", "개봉일순", "누적관객순", "평점순"}, 135);
        sortCombo.setSelectedItem("개봉일순");
        sortCombo.addActionListener(e -> applyFilterAndSort());

        rightSort.add(sortText);
        rightSort.add(sortCombo);

        bar.add(countLabel, BorderLayout.WEST);
        bar.add(rightSort, BorderLayout.EAST);
        return bar;
    }

    private void resetFilters() {
        searchField.setText(PLACEHOLDER_SEARCH);
        searchField.setForeground(COLOR_TEXT_SUB);
        genreCombo.setSelectedIndex(0);
        ratingCombo.setSelectedIndex(0);
        sortCombo.setSelectedItem("기본순");
        applyFilterAndSort();
    }

    private void applyFilterAndSort() {
        String rawQuery = searchField.getText().trim();
        String query = rawQuery.equals(PLACEHOLDER_SEARCH) ? "" : rawQuery.toLowerCase();
        String selectedGenre = (String) genreCombo.getSelectedItem();
        String selectedRating = (String) ratingCombo.getSelectedItem();
        String selectedSort = (String) sortCombo.getSelectedItem();

        List<MovieItem> filtered = allMovies.stream()
                .filter(m -> query.isEmpty() || m.title.toLowerCase().contains(query))
                .filter(m -> selectedGenre == null || "전체 장르".equals(selectedGenre) || m.genre.equals(selectedGenre))
                .filter(m -> selectedRating == null || "전체 등급".equals(selectedRating) || m.rating.equals(selectedRating))
                .collect(Collectors.toList());

        if ("개봉일순".equals(selectedSort)) {
            filtered.sort(Comparator.comparing((MovieItem m) -> m.releaseDate).reversed()
                    .thenComparingInt(m -> m.defaultOrder));
        } else if ("누적관객순".equals(selectedSort)) {
            filtered.sort(Comparator.comparingLong((MovieItem m) -> m.audienceCount).reversed()
                    .thenComparingInt(m -> m.defaultOrder));
        } else if ("평점순".equals(selectedSort)) {
            filtered.sort(Comparator.comparingDouble((MovieItem m) -> m.score).reversed()
                    .thenComparingInt(m -> m.defaultOrder));
        } else {
            filtered.sort(Comparator.comparingInt(m -> m.defaultOrder));
        }

        countLabel.setText(String.format("검색 결과 %d편 / 전체 %d편", filtered.size(), allMovies.size()));
        gridContainer.removeAll();

        if (filtered.isEmpty()) {
            gridContainer.setLayout(new BorderLayout());
            JLabel emptyLabel = new JLabel("조건에 맞는 상영작이 없습니다.", SwingConstants.CENTER);
            emptyLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 15));
            emptyLabel.setForeground(COLOR_TEXT_SUB);
            emptyLabel.setBorder(new EmptyBorder(80, 0, 80, 0));
            gridContainer.add(emptyLabel, BorderLayout.CENTER);
        } else {
            gridContainer.setLayout(
                    new GridLayout(0, currentGridColumns, CARD_GAP, 24)
            );

            for (MovieItem movie : filtered) {
                gridContainer.add(createMovieCard(movie, selectedSort));
            }

            updatePosterSizes();
        }

        gridContainer.revalidate();
        gridContainer.repaint();
    }
    
    private void updateResponsiveGrid(int width) {
        if (width <= 0) {
            return;
        }

        int newColumns = (width <= 700) ? 2 : 5;

        int maxGridWidth =
                newColumns * MAX_CARD_WIDTH
                + (newColumns - 1) * CARD_GAP
                + 4;

        int newGridWidth = Math.min(width, maxGridWidth);

        // 실제 레이아웃에 변화가 없다면 다시 계산하지 않음
        if (currentGridColumns == newColumns
                && availableGridWidth == newGridWidth) {
            return;
        }

        boolean columnsChanged = currentGridColumns != newColumns;

        currentGridColumns = newColumns;
        availableGridWidth = newGridWidth;

        if (columnsChanged) {
            gridContainer.setLayout(
                    new GridLayout(0, currentGridColumns, CARD_GAP, 24)
            );
        }

        updatePosterSizes();

        gridContainer.revalidate();
        gridContainer.repaint();
    }

    private void updatePosterSizes() {
        if (availableGridWidth <= 0) {
            return;
        }

        int cardWidth = (
                availableGridWidth
                - CARD_GAP * (currentGridColumns - 1)
                - 4
        ) / currentGridColumns;

        int posterWidth = cardWidth - 2;

        for (Component component : gridContainer.getComponents()) {
            if (!(component instanceof JPanel card)) {
                continue;
            }

            JPanel posterPanel =
                    (JPanel) card.getClientProperty("posterPanel");

            if (posterPanel == null) {
                continue;
            }

            ImageIcon icon =
                    (ImageIcon) posterPanel.getClientProperty("posterIcon");

            if (icon == null || icon.getIconWidth() <= 0) {
                continue;
            }

            int posterHeight = (int) (
                    posterWidth
                    * (double) icon.getIconHeight()
                    / icon.getIconWidth()
            );

            Dimension newPosterSize =
                    new Dimension(posterWidth, posterHeight);

            if (!newPosterSize.equals(posterPanel.getPreferredSize())) {
                posterPanel.setPreferredSize(newPosterSize);
            }
        }

        // 실제 레이아웃 기준으로 자연 높이 계산
        Dimension naturalSize =
                gridContainer.getLayout().preferredLayoutSize(gridContainer);

        // 그리드 크기가 달라졌을 때만 갱신
        Dimension newGridSize = new Dimension(
                availableGridWidth,
                naturalSize.height
        );

        if (!newGridSize.equals(gridContainer.getPreferredSize())) {
            gridContainer.setPreferredSize(newGridSize);
        }
    }
    
    private ImageIcon loadPosterIcon(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return new ImageIcon();
        }

        java.net.URL imageUrl = getClass().getResource(posterPath);

        if (imageUrl == null) {
            System.out.println("포스터를 찾을 수 없습니다: " + posterPath);
            return new ImageIcon();
        }

        return new ImageIcon(imageUrl);
    }

    public JPanel createMovieCard(MovieItem movie, String currentSort) {
        RoundedPanel card = new RoundedPanel(14, Color.WHITE);
        card.setLayout(new BorderLayout());
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(COLOR_BORDER, 1, true),
                new EmptyBorder(0, 0, 14, 0)
        ));

        ImageIcon posterIcon = loadPosterIcon(movie.posterPath);
        JPanel posterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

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
                    g2.drawString(movie.title, 14, getHeight() / 2);
                }
                g2.dispose();
            }
        };
        posterPanel.setOpaque(false);
        posterPanel.putClientProperty("posterIcon", posterIcon);
        // 초기 포스터 크기 (창 크기에 따라 이후 자동 조절)
        posterPanel.setPreferredSize(new Dimension(220, 330));
        card.putClientProperty("posterPanel", posterPanel);

        RoundedPanel badge = new RoundedPanel(6, new Color(25, 28, 36, 210));
        badge.setLayout(new GridBagLayout());
        badge.setBorder(new EmptyBorder(3, 8, 3, 8));
        JLabel badgeText = new JLabel(movie.rating);
        badgeText.setFont(new Font("맑은 고딕", Font.BOLD, 11));
        badgeText.setForeground(Color.WHITE);
        badge.add(badgeText);
        posterPanel.add(badge);

        JPanel infoPanel = new JPanel();
        infoPanel.setLayout(new BoxLayout(infoPanel, BoxLayout.Y_AXIS));
        infoPanel.setOpaque(false);
        infoPanel.setBorder(new EmptyBorder(12, 14, 10, 14));

        JLabel titleLabel = new JLabel("<html><div style='width:165px;'>" + movie.title + "</div></html>");
        titleLabel.setFont(new Font("맑은 고딕", Font.BOLD, 15));
        titleLabel.setForeground(COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleLabel.setPreferredSize(new Dimension(190, 42));
        titleLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        titleLabel.setVerticalAlignment(SwingConstants.TOP);

        JLabel genreRuntimeLabel = new JLabel(movie.genre + " · " + movie.runtimeMinutes + "분");
        genreRuntimeLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        genreRuntimeLabel.setForeground(COLOR_TEXT_SUB);
        genreRuntimeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        infoPanel.add(titleLabel);
        infoPanel.add(Box.createVerticalStrut(6));
        infoPanel.add(genreRuntimeLabel);

        String extraInfo = getSortSpecificText(movie, currentSort);
        if (!extraInfo.isEmpty()) {
            JLabel extraLabel = new JLabel(extraInfo);
            extraLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
            extraLabel.setForeground(COLOR_TEXT_SUB);
            extraLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            infoPanel.add(Box.createVerticalStrut(3));
            infoPanel.add(extraLabel);
        }

        JPanel btnPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        btnPanel.setOpaque(false);
        btnPanel.setBorder(new EmptyBorder(4, 14, 0, 14));

        JButton detailBtn = createCardButton("상세정보", Color.WHITE, COLOR_TEXT_MAIN, COLOR_BORDER);
        detailBtn.addActionListener(e -> {
            // API(detailFetcher)가 연결되어 있으면 실제 상세 정보 조회, 없으면 로컬 정보로 표시
            if (detailFetcher != null && movie.originSummary != null) {
                MovieDetail detail = detailFetcher.apply(movie.originSummary);
                if (detail != null) {
                    showMovieDetailDialog(movie, detail.synopsis());
                    return;
                }
            }
            showMovieDetailDialog(movie, movie.synopsis);
        });

        JButton bookBtn = createCardButton("예매", COLOR_PRIMARY, Color.WHITE, COLOR_PRIMARY);
        bookBtn.addActionListener(e -> {
            if (onBookMovie != null) {
                onBookMovie.accept(movie);
            } else {
                JOptionPane.showMessageDialog(this,
                        "[" + movie.title + "] 회차 선택 화면으로 이동합니다.",
                        "예매 이동", JOptionPane.INFORMATION_MESSAGE);
            }
        });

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

    private String getSortSpecificText(MovieItem movie, String sortOption) {
        if ("개봉일순".equals(sortOption)) {
            String dateStr = movie.releaseDate.format(DateTimeFormatter.ofPattern("yyyy.MM.dd"));
            return dateStr + (movie.isReRelease ? " 재개봉" : " 개봉");
        } else if ("누적관객순".equals(sortOption)) {
            DecimalFormat df = new DecimalFormat("#,###");
            return "누적관객 " + df.format(movie.audienceCount) + "명";
        } else if ("평점순".equals(sortOption)) {
            return String.format("평점 ★ %.1f", movie.score);
        }
        return "";
    }

    // 상세정보 JDialog
    private void showMovieDetailDialog(MovieItem movie, String synopsisText) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, movie.title + " - 상세정보", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(680, 380);
        dialog.setLocationRelativeTo(this);
        dialog.setResizable(false);

        JPanel root = new JPanel(new BorderLayout(28, 0));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(28, 28, 24, 32));

        // 왼쪽: 포스터 + 예매 버튼
        JPanel leftPanel = new JPanel();
        leftPanel.setLayout(new BoxLayout(leftPanel, BoxLayout.Y_AXIS));
        leftPanel.setOpaque(false);

        ImageIcon posterIcon = loadPosterIcon(movie.posterPath);
        JPanel posterBox = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

                if (posterIcon.getIconWidth() > 0) {
                	UI.drawImageContain(
                		    g2, posterIcon.getImage(), getWidth(), getHeight()
                	);
                } else {
                    g2.setColor(new Color(45, 52, 64));
                    g2.fillRect(0, 0, getWidth(), getHeight());
                    g2.setColor(Color.WHITE);
                    g2.setFont(new Font("맑은 고딕", Font.BOLD, 13));
                    g2.drawString(movie.title, 12, getHeight() / 2);
                }
                g2.dispose();
            }
        };
        posterBox.setPreferredSize(new Dimension(160, 225));
        posterBox.setMaximumSize(new Dimension(160, 225));
        posterBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton bookBtn = new JButton("예매");
        bookBtn.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        bookBtn.setBackground(COLOR_PRIMARY);
        bookBtn.setForeground(Color.WHITE);
        bookBtn.setFocusPainted(false);
        bookBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bookBtn.setBorder(new EmptyBorder(8, 22, 8, 22));
        bookBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        bookBtn.addActionListener(e -> {
            dialog.dispose();
            if (onBookMovie != null) {
                onBookMovie.accept(movie);
            }
        });

        leftPanel.add(posterBox);
        leftPanel.add(Box.createVerticalStrut(14));
        leftPanel.add(bookBtn);

        // 오른쪽: 제목, 영문 제목, 관람등급/장르/상영시간, 줄거리
        JPanel rightPanel = new JPanel();
        rightPanel.setLayout(new BoxLayout(rightPanel, BoxLayout.Y_AXIS));
        rightPanel.setOpaque(false);

        JLabel titleLabel = new JLabel(movie.title);
        titleLabel.setFont(new Font("맑은 고딕", Font.BOLD, 24));
        titleLabel.setForeground(COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel engTitleLabel = new JLabel(movie.englishTitle);
        engTitleLabel.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        engTitleLabel.setForeground(COLOR_TEXT_SUB);
        engTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel metaLabel = new JLabel(String.format("%s  /  %s  /  %d분",
                movie.rating, movie.genre, movie.runtimeMinutes));
        metaLabel.setFont(new Font("맑은 고딕", Font.BOLD, 14));
        metaLabel.setForeground(new Color(45, 50, 60));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextArea synopsisArea = new JTextArea(synopsisText);
        synopsisArea.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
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

    private JComboBox<String> createStyledComboBox(String[] items, int width) {
        JComboBox<String> combo = new JComboBox<>(items);
        combo.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        combo.setForeground(COLOR_TEXT_MAIN);
        combo.setBackground(Color.WHITE);
        combo.setPreferredSize(new Dimension(width, 40));
        combo.setBorder(new LineBorder(COLOR_BORDER, 1, true));
        return combo;
    }

    private JButton createOutlineButton(String text, int width) {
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

    private JButton createCardButton(String text, Color bg, Color fg, Color borderColor) {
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
        private final Color bgColor;

        public RoundedPanel(int radius, Color bgColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor);
            g2.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), radius, radius));
            g2.dispose();
            super.paintComponent(g);
        }
    }
    
    private static class ScrollablePanel extends JPanel implements Scrollable {

        public ScrollablePanel(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(
                Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(
                Rectangle visibleRect, int orientation, int direction) {
            return 50;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}