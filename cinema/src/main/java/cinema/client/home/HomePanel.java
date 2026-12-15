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
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.Rectangle;
import javax.swing.Scrollable;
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
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;

import cinema.client.UI;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import cinema.dto.movie.TimeBand;

public class HomePanel extends JPanel {
	private final List<MovieSummary> heroMovies = new ArrayList<>();
    private final java.util.Map<Long, MovieDetail> heroDetails = new java.util.concurrent.ConcurrentHashMap<>();
    private int currentHeroIndex = 0;
    private Timer heroSlideTimer;
    
    @FunctionalInterface
    public interface QuickSearchHandler {
        void onQuickSearch(MovieSummary movie, LocalDate date, TimeBand timeBand);
    }

    private final List<MovieSummary> movies = new ArrayList<>();
    private final Consumer<MovieSummary> onBookMovie;
    private final QuickSearchHandler onQuickSearch;
    private final Runnable onNavigateToAllMovies;
    private final Function<MovieSummary, MovieDetail> detailFetcher;

    private static final int MAX_CONTENT_WIDTH = 1140;
    private static final int COMPACT_WIDTH_THRESHOLD = 680;

    private HeroBannerPanel heroBanner;
    private JComboBox<String> quickMovieCombo;
    private JPanel cardsGrid;
    private JScrollPane cardsScrollPane;
    private int currentColumns = -1;

    public HomePanel(
            List<MovieSummary> movies,
            Function<MovieSummary, MovieDetail> detailFetcher,
            Consumer<MovieSummary> onBookMovie,
            QuickSearchHandler onQuickSearch,
            Runnable onNavigateToAllMovies
    ) {
        if (movies != null) {
            this.movies.addAll(movies);
        }

        this.detailFetcher = detailFetcher;
        this.onBookMovie = onBookMovie;
        this.onQuickSearch = onQuickSearch;
        this.onNavigateToAllMovies = onNavigateToAllMovies;

        createPanel();
    }

    private void createPanel() {
        setLayout(new BorderLayout());
        setBackground(UI.COLOR_BG);

        // 홈 전체(배너 + 빠른예매 + 현재 상영작)를 세로로 담는 스크롤 컨테이너
        JPanel pageBody = new ScrollablePagePanel();
        pageBody.setLayout(new BoxLayout(pageBody, BoxLayout.Y_AXIS));
        pageBody.setBackground(UI.COLOR_BG);
        pageBody.setBorder(new EmptyBorder(12, 24, 24, 24));

        JPanel innerContent = new JPanel(new BorderLayout());
        innerContent.setOpaque(false);
        innerContent.setMaximumSize(new Dimension(MAX_CONTENT_WIDTH, Integer.MAX_VALUE));
        innerContent.setAlignmentX(Component.CENTER_ALIGNMENT);

        JPanel topSection = new JPanel(new BorderLayout(0, 10));
        topSection.setOpaque(false);
        topSection.setBorder(new EmptyBorder(0, 0, 14, 0));

        topSection.add(createHeroBanner(), BorderLayout.CENTER);
        topSection.add(createQuickBookingBar(), BorderLayout.SOUTH);

        innerContent.add(topSection, BorderLayout.NORTH);
        innerContent.add(createMovieListSection(), BorderLayout.CENTER);

        pageBody.add(innerContent);

        JScrollPane pageScroll = new JScrollPane(pageBody);
        pageScroll.setBorder(null);
        pageScroll.setOpaque(false);
        pageScroll.getViewport().setOpaque(false);
        pageScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pageScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        pageScroll.getVerticalScrollBar().setUnitIncrement(16);

        add(pageScroll, BorderLayout.CENTER);

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                int w = getWidth();
                if (w > 0) {
                    int desiredCols = (w < COMPACT_WIDTH_THRESHOLD) ? 2 : 5;
                    rebuildMovieCards(desiredCols);
                }
                revalidate();
            }
        });
    }
    
    private JPanel createHeroBanner() {
        heroBanner = new HeroBannerPanel();

        heroBanner.getReserveButton().addActionListener(e -> {
            if (!heroMovies.isEmpty()) {
                MovieSummary current = heroMovies.get(currentHeroIndex % heroMovies.size());
                triggerBookMovie(current);
            }
        });
        heroBanner.getDetailButton().addActionListener(e -> {
            if (!heroMovies.isEmpty()) {
                MovieSummary current = heroMovies.get(currentHeroIndex % heroMovies.size());
                MovieDetail detail = heroDetails.get(current.movieId());
                if (detail == null && detailFetcher != null) {
                    detail = detailFetcher.apply(current);
                    if (detail != null) {
                        heroDetails.put(current.movieId(), detail);
                    }
                }
                showHeroDetailDialog(current, heroSynopsis(detail));
            }
        });

        heroSlideTimer = new Timer(5000, e -> {
            if (heroMovies.size() > 1) {
                int nextIdx = (currentHeroIndex + 1) % heroMovies.size();
                applyHeroMovie(nextIdx);
            }
        });

        rebuildHeroMovies();
        return heroBanner;
    }

    private void preloadHeroDetails() {
        if (detailFetcher == null) return;
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                for (MovieSummary m : heroMovies) {
                    if (!heroDetails.containsKey(m.movieId())) {
                        MovieDetail detail = detailFetcher.apply(m);
                        if (detail != null) {
                            heroDetails.put(m.movieId(), detail);
                        }
                    }
                }
                return null;
            }

            @Override
            protected void done() {
                // 현재 화면에 띄워진 영화의 줄거리도 즉시 반영
                if (!heroMovies.isEmpty()) {
                    applyHeroMovie(currentHeroIndex);
                }
            }
        }.execute();
    }

    private String heroSynopsis(MovieDetail detail) {
        return detail == null || detail.synopsis() == null ? "" : detail.synopsis();
    }

    // 서버가 지정한 배경을 우선하고, 기존 DB에는 포스터와 이름이 같은 가로 이미지를 연결함
    private String heroImagePath(MovieSummary movie, MovieDetail detail) {
        String backdrop = detail == null ? null : detail.backdropRef();
        if (backdrop != null && !backdrop.isBlank() && getClass().getResource(backdrop) != null) {
            return backdrop;
        }
        String poster = movie.posterRef();
        if (poster == null || !poster.startsWith("/movies/")) {
            return null;
        }
        int extension = poster.lastIndexOf('.');
        if (extension <= poster.lastIndexOf('/')) {
            return null;
        }
        String path = poster.substring(0, extension) + "-hero.jpg";
        return getClass().getResource(path) == null ? null : path;
    }

    private void applyHeroMovie(int index) {
        if (heroMovies.isEmpty()) return;
        currentHeroIndex = index;
        MovieSummary movie = heroMovies.get(index);

        String ratingText = movie.rating().endsWith("관람가") || "전체".equals(movie.rating())
                ? ("전체".equals(movie.rating()) ? "전체 관람가" : movie.rating())
                : movie.rating() + " 관람가";
        String runtimeText = movie.runtimeMinutes() + "분";
        MovieDetail detail = heroDetails.get(movie.movieId());

        heroBanner.updateBannerData(
                movie.title(),
                ratingText,
                movie.genre(),
                runtimeText,
                heroSynopsis(detail),
                heroImagePath(movie, detail)
        );
    }

    private JPanel createQuickBookingBar() {
        RoundedPanel quickBar = new RoundedPanel(12, Color.WHITE);
        quickBar.setLayout(new BorderLayout(16, 0));
        quickBar.setPreferredSize(new Dimension(0, 66));
        quickBar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(9, 20, 9, 20)
        ));

        JLabel title = new JLabel("빠른예매");
        title.setFont(new Font(UI.FONT, Font.BOLD, 15));
        title.setForeground(UI.COLOR_TEXT_MAIN);
        quickBar.add(title, BorderLayout.WEST);

        // 시안 비율 반영: 영화(0.46) > 관람일(0.30) > 시간대(0.24)
        JPanel centerFields = new JPanel(new GridBagLayout());
        centerFields.setOpaque(false);

        String[] movieTitles = movies.stream()
                .map(MovieSummary::title)
                .toArray(String[]::new);
        quickMovieCombo = new JComboBox<>(movieTitles);

        // QuickBookingPanel과 동일한 Asia/Seoul 기준 오늘부터 3일 동적 생성
        ZoneId cinemaZone = ZoneId.of("Asia/Seoul");
        DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
        LocalDate today = LocalDate.now(cinemaZone);

        List<LocalDate> dateOptions = new ArrayList<>();
        String[] dateLabels = new String[3];
        for (int i = 0; i < 3; i++) {
            LocalDate d = today.plusDays(i);
            dateOptions.add(d);
            dateLabels[i] = d.format(dateFmt);
        }
        JComboBox<String> dateCombo = new JComboBox<>(dateLabels);

        String[] timeLabels = {"전체", "오전", "오후", "저녁", "심야"};
        TimeBand[] timeBands = {
                TimeBand.ALL, TimeBand.MORNING, TimeBand.AFTERNOON, TimeBand.EVENING, TimeBand.LATE
        };
        JComboBox<String> timeCombo = new JComboBox<>(timeLabels);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;

        gbc.gridx = 0;
        gbc.weightx = 0.46;
        gbc.insets = new Insets(0, 0, 0, 12);
        centerFields.add(createLabeledCombo("영화", quickMovieCombo), gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.30;
        gbc.insets = new Insets(0, 0, 0, 12);
        centerFields.add(createLabeledCombo("관람일", dateCombo), gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.24;
        gbc.insets = new Insets(0, 0, 0, 0);
        centerFields.add(createLabeledCombo("시간대", timeCombo), gbc);

        quickBar.add(centerFields, BorderLayout.CENTER);

        JPanel rightBtnBox = new JPanel(new GridBagLayout());
        rightBtnBox.setOpaque(false);
        JButton searchBtn = createStyledButton("회차 조회", UI.COLOR_RED_BTN, Color.WHITE);
        searchBtn.setPreferredSize(new Dimension(100, 34));
        searchBtn.addActionListener(e -> {
            int movieIdx = quickMovieCombo.getSelectedIndex();
            int dateIdx = dateCombo.getSelectedIndex();
            int timeIdx = timeCombo.getSelectedIndex();

            if (movieIdx >= 0 && movieIdx < movies.size()) {
                MovieSummary chosenMovie = movies.get(movieIdx);
                LocalDate chosenDate = (dateIdx >= 0 && dateIdx < dateOptions.size())
                        ? dateOptions.get(dateIdx) : today;
                TimeBand chosenBand = (timeIdx >= 0 && timeIdx < timeBands.length)
                        ? timeBands[timeIdx] : TimeBand.ALL;

                if (onQuickSearch != null) {
                    onQuickSearch.onQuickSearch(chosenMovie, chosenDate, chosenBand);
                } else {
                    triggerBookMovie(chosenMovie);
                }
            }
        });
        rightBtnBox.add(searchBtn);

        quickBar.add(rightBtnBox, BorderLayout.EAST);
        return quickBar;
    }

    private JPanel createLabeledCombo(String labelText, JComboBox<String> comboBox) {
        JPanel panel = new JPanel(new BorderLayout(0, 2));
        panel.setOpaque(false);
        panel.setMinimumSize(new Dimension(0, 0));

        JLabel label = new JLabel(labelText);
        label.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        label.setForeground(UI.COLOR_TEXT_SUB);

        comboBox.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        comboBox.setBackground(Color.WHITE);
        comboBox.setMinimumSize(new Dimension(0, 26));

        panel.add(label, BorderLayout.NORTH);
        panel.add(comboBox, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createMovieListSection() {
        JPanel section = new JPanel(new BorderLayout(0, 8));
        section.setOpaque(false);
        section.setMinimumSize(new Dimension(0, 0));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel sectionTitle = new JLabel("현재 상영작");
        sectionTitle.setFont(new Font(UI.FONT, Font.BOLD, 16));
        sectionTitle.setForeground(UI.COLOR_TEXT_MAIN);

        JButton allMoviesBtn = new JButton("전체 영화");
        allMoviesBtn.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        allMoviesBtn.setForeground(UI.COLOR_TEXT_MAIN);
        allMoviesBtn.setBackground(Color.WHITE);
        allMoviesBtn.setFocusPainted(false);
        allMoviesBtn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        allMoviesBtn.setPreferredSize(new Dimension(76, 28));
        allMoviesBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));

        allMoviesBtn.addActionListener(e -> {
            if (onNavigateToAllMovies != null) {
                onNavigateToAllMovies.run();
            }
        });

        header.add(sectionTitle, BorderLayout.WEST);
        header.add(allMoviesBtn, BorderLayout.EAST);

        section.add(header, BorderLayout.NORTH);

        cardsGrid = new JPanel();
        cardsGrid.setOpaque(false);
        cardsGrid.setMinimumSize(new Dimension(0, 0));

        rebuildMovieCards(5);

        section.add(cardsGrid, BorderLayout.CENTER);

        return section;
    }

    private void rebuildMovieCards(int columns) {
        if (cardsGrid == null || currentColumns == columns) {
            return;
        }
        currentColumns = columns;
        cardsGrid.removeAll();

        List<MovieSummary> topMovies = movies.stream()
                .limit(10)
                .collect(Collectors.toList());

        if (columns == 5) {
            cardsGrid.setLayout(new GridLayout(0, 5, 14, 14));
        } else {
            cardsGrid.setLayout(new GridLayout(0, 2, 14, 14));
        }

        for (MovieSummary movie : topMovies) {
            JPanel card = createMovieCard(movie);
            card.setPreferredSize(new Dimension(0, 380));
            cardsGrid.add(card);
        }

        cardsGrid.revalidate();
        cardsGrid.repaint();
    }

    private JPanel createMovieCard(MovieSummary movie) {
        RoundedPanel card = new RoundedPanel(12, Color.WHITE, UI.COLOR_BORDER);
        card.setLayout(new BorderLayout());
        card.setMinimumSize(new Dimension(0, 0));

        // 포스터 이미지
        URL posterUrl = movie.posterRef() == null
                ? null
                : getClass().getResource(movie.posterRef());

        ImageIcon posterIcon = posterUrl != null
                ? new ImageIcon(posterUrl)
                : new ImageIcon();

        // 상단 포스터 영역 (BorderLayout.CENTER로 배치해 창 크기에 따라 높이가 유연하게 조절됨)
        JPanel posterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8)) {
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

                int w = getWidth();
                int h = getHeight();

                // 상단 모서리만 둥글게 클리핑
                Shape clip = new RoundRectangle2D.Double(0, 0, w, h + 12, 12, 12);
                g2.clip(clip);

                if (posterIcon.getIconWidth() > 0) {
                    UI.drawImageCover(g2, posterIcon.getImage(), w, h);
                } else {
                    g2.setColor(new Color(45, 52, 64));
                    g2.fillRect(0, 0, w, h);

                    g2.setColor(Color.WHITE);
                    g2.setFont(new Font(UI.FONT, Font.BOLD, 13));
                    g2.drawString(movie.title(), 12, h / 2);
                }

                g2.dispose();
            }
        };

        posterPanel.setOpaque(false);
        posterPanel.setMinimumSize(new Dimension(0, 60));
        posterPanel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        posterPanel.setToolTipText("클릭하여 상세정보 보기");
        posterPanel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                String synopsis = "";
                if (detailFetcher != null) {
                    MovieDetail detail = detailFetcher.apply(movie);
                    if (detail != null) {
                        synopsis = detail.synopsis();
                    }
                }
                showHeroDetailDialog(movie, synopsis);
            }
        });

        // 관람등급 배지
        RoundedPanel badge = new RoundedPanel(6, new Color(25, 28, 36, 215));
        badge.setLayout(new GridBagLayout());
        badge.setBorder(new EmptyBorder(2, 6, 2, 6));

        JLabel badgeText = new JLabel(movie.rating());
        badgeText.setFont(new Font(UI.FONT, Font.BOLD, 10));
        badgeText.setForeground(Color.WHITE);

        badge.add(badgeText);
        posterPanel.add(badge);

        // 하단 고정 정보 + 단일 '예매' 버튼 (절대 잘리지 않도록 BorderLayout.SOUTH에 배치)
        JPanel bottomWrapper = new JPanel();
        bottomWrapper.setLayout(new BoxLayout(bottomWrapper, BoxLayout.Y_AXIS));
        bottomWrapper.setOpaque(false);
        bottomWrapper.setBorder(new EmptyBorder(8, 10, 10, 10));

        JLabel titleLabel = new JLabel(movie.title());
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleLabel.setMinimumSize(new Dimension(0, 18));
        titleLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));

        JLabel genreRuntimeLabel = new JLabel(
                movie.genre() + "  /  " + movie.runtimeMinutes() + "분"
        );
        genreRuntimeLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        genreRuntimeLabel.setForeground(UI.COLOR_TEXT_SUB);
        genreRuntimeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        genreRuntimeLabel.setMinimumSize(new Dimension(0, 16));
        genreRuntimeLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));

        JButton bookBtn = new JButton("예매");
        bookBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        bookBtn.setBackground(Color.WHITE);
        bookBtn.setForeground(UI.COLOR_TEXT_MAIN);
        bookBtn.setFocusPainted(false);
        bookBtn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        bookBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bookBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        bookBtn.setMinimumSize(new Dimension(0, 28));
        bookBtn.setPreferredSize(new Dimension(0, 28));
        bookBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        bookBtn.addActionListener(e -> triggerBookMovie(movie));

        bottomWrapper.add(titleLabel);
        bottomWrapper.add(Box.createVerticalStrut(3));
        bottomWrapper.add(genreRuntimeLabel);
        bottomWrapper.add(Box.createVerticalStrut(8));
        bottomWrapper.add(bookBtn);

        card.add(posterPanel, BorderLayout.CENTER);
        card.add(bottomWrapper, BorderLayout.SOUTH);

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
    
    public void updateMovies(List<MovieSummary> updatedMovies) {
        this.movies.clear();
        if (updatedMovies != null) {
            this.movies.addAll(updatedMovies);
        }
        this.heroDetails.clear();

        // 1. 빠른예매 영화 콤보박스 갱신
        if (quickMovieCombo != null) {
            String[] movieTitles = movies.stream()
                    .map(MovieSummary::title)
                    .toArray(String[]::new);
            quickMovieCombo.setModel(new javax.swing.DefaultComboBoxModel<>(movieTitles));
        }

        // 2. 히어로 배너(추천상영작) 목록 갱신
        rebuildHeroMovies();

        // 3. 현재 상영작 카드 그리드 강제 재구성
        int cols = (currentColumns > 0) ? currentColumns : 5;
        currentColumns = -1;
        rebuildMovieCards(cols);
    }

    private void rebuildHeroMovies() {
        List<String> heroOrder = List.of("듄", "치이카와", "폴2", "최종면접", "라라랜드");
        heroMovies.clear();
        for (String keyword : heroOrder) {
            movies.stream()
                    .filter(m -> m.title() != null && m.title().contains(keyword))
                    .findFirst()
                    .ifPresent(heroMovies::add);
        }
        // 새로 추가된 영화들도 추천상영작 배너 순환에 포함
        for (MovieSummary m : movies) {
            if (!heroMovies.contains(m)) {
                heroMovies.add(m);
            }
        }

        if (!heroMovies.isEmpty()) {
            preloadHeroDetails();
            applyHeroMovie(0);
            if (heroMovies.size() > 1 && heroSlideTimer != null && !heroSlideTimer.isRunning()) {
                heroSlideTimer.start();
            }
        }
    }

    private static class ScrollablePagePanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 60;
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

    static class RoundedPanel extends JPanel {
        private final int radius;
        private Color bgColor;
        private Color borderColor;
        private ImageIcon bgImage;

        public RoundedPanel(int radius, Color bgColor) {
            this(radius, bgColor, null);
        }

        public RoundedPanel(int radius, Color bgColor, Color borderColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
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

            int w = getWidth();
            int h = getHeight();
            Shape clip = new RoundRectangle2D.Double(0, 0, w, h, radius, radius);
            g2.setClip(clip);

            if (bgImage != null && bgImage.getIconWidth() > 0) {
                g2.drawImage(bgImage.getImage(), 0, 0, w, h, this);
            } else if (bgColor != null) {
                g2.setColor(bgColor);
                g2.fill(clip);
            }

            g2.dispose();
            super.paintComponent(g);
        }

        @Override
        protected void paintBorder(Graphics g) {
            if (borderColor == null) {
                super.paintBorder(g);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(borderColor);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.dispose();
        }
    }
}
