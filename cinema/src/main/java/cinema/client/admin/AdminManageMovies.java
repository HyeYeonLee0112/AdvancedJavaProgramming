package cinema.client.admin;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;

import cinema.client.UI;

public final class AdminManageMovies extends JPanel {

    private static final String[] RATINGS = {
            "전체 관람가", "12세 이상", "15세 이상", "청소년 관람불가"
    };

    private static final class MovieItem {
        final long movieId;
        String title;
        String genre;
        String rating;
        int runtimeMinutes;
        LocalDate releaseDate;
        LocalDate endDate;
        String status; // SHOWING, UPCOMING, ENDED, SUSPENDED
        String synopsis;

        MovieItem(
                long movieId,
                String title,
                String genre,
                String rating,
                int runtimeMinutes,
                LocalDate releaseDate,
                LocalDate endDate,
                String status,
                String synopsis
        ) {
            this.movieId = movieId;
            this.title = title;
            this.genre = genre;
            this.rating = rating;
            this.runtimeMinutes = runtimeMinutes;
            this.releaseDate = releaseDate;
            this.endDate = endDate;
            this.status = status;
            this.synopsis = synopsis;
        }
    }

    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;

    private final List<MovieItem> movies = new ArrayList<>();
    private long nextTempId = 100L;

    private final JPanel movieListContainer = new JPanel();

    // 우측 등록 폼 컴포넌트
    private final JTextField titleField = new JTextField();
    private final JTextField genreField = new JTextField();
    private final JComboBox<String> ratingCombo = new JComboBox<>(RATINGS);
    private final JTextField runtimeField = new JTextField();
    private final JTextField releaseDateField = new JTextField();
    private final JTextField endDateField = new JTextField();
    private final JTextArea synopsisArea = new JTextArea(4, 20);
    private final JButton registerButton = new JButton("영화 등록");

    public AdminManageMovies(Consumer<String> onSelectTab, Runnable onAdminLogout) {
        super(new BorderLayout(0, 16));
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        initDummyMovies();

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createMainContent(), BorderLayout.CENTER);

        refreshMovieList();
    }

    private void initDummyMovies() {
        movies.add(new MovieItem(1L, "듄", "SF", "12세 이상", 155,
                LocalDate.of(2026, 11, 11), null, "SHOWING", ""));
        movies.add(new MovieItem(2L, "극장판 치이카와: 인어 섬의 비밀", "애니메이션", "전체 관람가", 99,
                LocalDate.of(2026, 9, 30), null, "SHOWING", ""));
        movies.add(new MovieItem(3L, "폴2: 데드포인트", "스릴러", "15세 이상", 98,
                LocalDate.of(2026, 11, 11), null, "SHOWING", ""));
        movies.add(new MovieItem(4L, "최종면접", "미스터리", "15세 이상", 107,
                LocalDate.of(2026, 11, 4), null, "SHOWING", ""));
        movies.add(new MovieItem(5L, "라라랜드", "뮤지컬", "12세 이상", 128,
                LocalDate.of(2026, 11, 11), null, "SHOWING", ""));
    }

    private JPanel createTopHeaderAndTabs() {
        JPanel topWrapper = new JPanel(new BorderLayout(0, 16));
        topWrapper.setOpaque(false);

        // 1. 상단 타이틀 + 관리자 로그아웃 버튼
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);

        JLabel titleLabel = new JLabel("관리자 모드");
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 24));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        titleRow.add(titleLabel, BorderLayout.WEST);

        JButton logoutBtn = UI.createOutlineButton("관리자 로그아웃", 125);
        logoutBtn.setPreferredSize(new Dimension(125, 34));
        logoutBtn.addActionListener(e -> onAdminLogout.run());
        titleRow.add(logoutBtn, BorderLayout.EAST);

        topWrapper.add(titleRow, BorderLayout.NORTH);

        // 2. 탭 4개 바
        JPanel tabBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 24, 0));
        tabBar.setOpaque(false);
        tabBar.setBorder(new MatteBorder(0, 0, 1, 0, UI.COLOR_BORDER));

        tabBar.add(createTabButton("영화 관리", "ADMIN_HOME", true));
        tabBar.add(createTabButton("상영 편성", "ADMIN_SCHEDULE", false));
        tabBar.add(createTabButton("예매 현황", "ADMIN_STATUS", false));
        tabBar.add(createTabButton("통계", "ADMIN_STATS", false));

        topWrapper.add(tabBar, BorderLayout.CENTER);
        return topWrapper;
    }

    private JButton createTabButton(String text, String targetKey, boolean active) {
        JButton tab = new JButton(text);
        tab.setFont(new Font(UI.FONT, active ? Font.BOLD : Font.PLAIN, 13));
        tab.setForeground(active ? UI.COLOR_RED_BTN : UI.COLOR_TEXT_SUB);
        tab.setContentAreaFilled(false);
        tab.setFocusPainted(false);
        tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        tab.setBorder(active
                ? new CompoundBorder(
                        new MatteBorder(0, 0, 2, 0, UI.COLOR_RED_BTN),
                        new EmptyBorder(8, 2, 8, 2))
                : new EmptyBorder(8, 2, 10, 2));

        if (!active) {
            tab.addActionListener(e -> onSelectTab.accept(targetKey));
        }
        return tab;
    }

    private JPanel createMainContent() {
        JPanel split = new JPanel(new GridBagLayout());
        split.setOpaque(false);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;

        // 왼쪽: 영화 목록 카드 (비율 0.58)
        gbc.gridx = 0;
        gbc.weightx = 0.58;
        gbc.insets = new Insets(0, 0, 0, 12);
        split.add(createLeftListCard(), gbc);

        // 오른쪽: 영화 등록 카드 (비율 0.42)
        gbc.gridx = 1;
        gbc.weightx = 0.42;
        gbc.insets = new Insets(0, 12, 0, 0);
        split.add(createRightRegisterCard(), gbc);

        return split;
    }

    private JPanel createLeftListCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        JLabel header = new JLabel("영화 목록");
        header.setFont(new Font(UI.FONT, Font.BOLD, 16));
        header.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(header, BorderLayout.NORTH);

        movieListContainer.setLayout(new BoxLayout(movieListContainer, BoxLayout.Y_AXIS));
        movieListContainer.setBackground(Color.WHITE);

        JScrollPane scrollPane = new JScrollPane(movieListContainer);
        scrollPane.setBorder(null);
        scrollPane.getViewport().setBackground(Color.WHITE);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        card.add(scrollPane, BorderLayout.CENTER);
        return card;
    }

    private void refreshMovieList() {
        movieListContainer.removeAll();

        if (movies.isEmpty()) {
            JLabel emptyLabel = new JLabel("등록된 영화가 없습니다.");
            emptyLabel.setFont(UI.FONT_BODY);
            emptyLabel.setForeground(UI.COLOR_TEXT_SUB);
            emptyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            movieListContainer.add(emptyLabel);
        } else {
            for (int i = 0; i < movies.size(); i++) {
                MovieItem item = movies.get(i);
                movieListContainer.add(createMovieRowPanel(item, i < movies.size() - 1));
            }
        }

        movieListContainer.revalidate();
        movieListContainer.repaint();
    }

    private JPanel createMovieRowPanel(MovieItem item, boolean hasBottomDivider) {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
        row.setBackground(Color.WHITE);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(hasBottomDivider
                ? new CompoundBorder(
                        new MatteBorder(0, 0, 1, 0, UI.COLOR_BORDER),
                        new EmptyBorder(12, 0, 14, 4))
                : new EmptyBorder(12, 0, 6, 4));

        // 1행: 영화 제목 + 우측 상태 배지
        JPanel topLine = new JPanel(new BorderLayout(8, 0));
        topLine.setOpaque(false);
        topLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel titleLabel = new JLabel(item.title);
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 14));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        topLine.add(titleLabel, BorderLayout.CENTER);

        JLabel badge = createStatusBadge(item.status);
        JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        badgeWrap.setOpaque(false);
        badgeWrap.add(badge);
        topLine.add(badgeWrap, BorderLayout.EAST);

        row.add(topLine);
        row.add(Box.createVerticalStrut(4));

        // 2행: 장르 · 상영시간 · 관람등급
        JLabel metaLabel = new JLabel(
                item.genre + " · " + item.runtimeMinutes + "분 · " + item.rating);
        metaLabel.setFont(UI.FONT_BODY);
        metaLabel.setForeground(UI.COLOR_TEXT_SUB);
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(metaLabel);
        row.add(Box.createVerticalStrut(3));

        // 3행: 개봉일
        JLabel releaseLabel = new JLabel("개봉일 " + item.releaseDate);
        releaseLabel.setFont(UI.FONT_BODY);
        releaseLabel.setForeground(UI.COLOR_TEXT_SUB);
        releaseLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(releaseLabel);
        row.add(Box.createVerticalStrut(8));

        // 4행: 종영일 라벨
        JLabel endTitle = new JLabel("종영일");
        endTitle.setFont(new Font(UI.FONT, Font.BOLD, 11));
        endTitle.setForeground(UI.COLOR_TEXT_MAIN);
        endTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(endTitle);
        row.add(Box.createVerticalStrut(4));

        // 5행: 종영일 입력 + 날짜 저장 + 즉시 종영 버튼
        JPanel controlLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        controlLine.setOpaque(false);
        controlLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextField itemEndField = new JTextField(11);
        itemEndField.setText(item.endDate != null ? item.endDate.toString() : "");
        itemEndField.putClientProperty("JTextField.placeholderText", "연도-월-일");
        itemEndField.putClientProperty("FlatLaf.style", "arc: 8");
        itemEndField.setPreferredSize(new Dimension(130, 30));

        JButton saveDateBtn = new JButton("날짜 저장");
        styleSmallOutlineButton(saveDateBtn);
        saveDateBtn.addActionListener(e -> handleSaveEndDate(item, itemEndField.getText().strip()));

        JButton retireBtn = new JButton("즉시 종영");
        styleSmallOutlineButton(retireBtn);
        retireBtn.setEnabled(!"SUSPENDED".equals(item.status) && !"ENDED".equals(item.status));
        retireBtn.addActionListener(e -> handleRetireMovie(item));

        controlLine.add(itemEndField);
        controlLine.add(saveDateBtn);
        controlLine.add(retireBtn);

        row.add(controlLine);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private JLabel createStatusBadge(String status) {
        String labelText;
        Color bg;
        Color fg;

        switch (status) {
            case "UPCOMING" -> {
                labelText = "개봉 예정";
                bg = UI.COLOR_BADGE_UPCOMING_BG;
                fg = UI.COLOR_BADGE_UPCOMING_FG;
            }
            case "ENDED" -> {
                labelText = "종영";
                bg = UI.COLOR_BADGE_ENDED_BG;
                fg = UI.COLOR_BADGE_ENDED_FG;
            }
            case "SUSPENDED" -> {
                labelText = "판매 중지";
                bg = UI.COLOR_BADGE_ENDED_BG;
                fg = UI.COLOR_BADGE_ENDED_FG;
            }
            default -> {
                labelText = "상영 중";
                bg = UI.COLOR_BADGE_SHOWING_BG;
                fg = UI.COLOR_BADGE_SHOWING_FG;
            }
        }

        JLabel badge = new JLabel(labelText, SwingConstants.CENTER);
        badge.setFont(new Font(UI.FONT, Font.BOLD, 11));
        badge.setOpaque(true);
        badge.setBackground(bg);
        badge.setForeground(fg);
        badge.setBorder(new EmptyBorder(3, 8, 3, 8));
        return badge;
    }

    private void handleSaveEndDate(MovieItem item, String rawEndDate) {
        LocalDate parsedEnd = null;
        if (!rawEndDate.isEmpty()) {
            try {
                parsedEnd = LocalDate.parse(rawEndDate);
            } catch (DateTimeParseException ex) {
                JOptionPane.showMessageDialog(
                        this,
                        "종영일은 YYYY-MM-DD 형식으로 입력해 주세요. (예: 2026-12-20)",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            if (parsedEnd.isBefore(item.releaseDate)) {
                JOptionPane.showMessageDialog(
                        this,
                        "종영일은 개봉일(" + item.releaseDate + ") 이후여야 합니다.",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
        }

        // TODO: 백엔드 AdminClient.updateEndDate(adminToken, item.movieId, parsedEnd) 연결
        item.endDate = parsedEnd;
        if (!"SUSPENDED".equals(item.status)) {
            LocalDate today = LocalDate.now();
            if (item.releaseDate.isAfter(today)) {
                item.status = "UPCOMING";
            } else if (item.endDate != null && item.endDate.isBefore(today)) {
                item.status = "ENDED";
            } else {
                item.status = "SHOWING";
            }
        }
        refreshMovieList();
        JOptionPane.showMessageDialog(this, "종영일을 저장했습니다.");
    }

    private void handleRetireMovie(MovieItem item) {
        int choice = JOptionPane.showConfirmDialog(
                this,
                "이 영화를 즉시 종영할까요?\n"
                        + item.title + "의 신규 예매를 즉시 중지합니다. 기존 예매와 예정된 종영일은 유지됩니다.\n"
                        + "이후 종영일을 변경해도 판매는 재개되지 않습니다.",
                "즉시 종영 확인",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        // TODO: 백엔드 AdminClient.retireMovie(adminToken, item.movieId) 연결
        item.status = "SUSPENDED";
        refreshMovieList();
    }

    private JPanel createRightRegisterCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        JLabel header = new JLabel("영화 등록");
        header.setFont(new Font(UI.FONT, Font.BOLD, 16));
        header.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(header, BorderLayout.NORTH);

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBackground(Color.WHITE);

        // 1. 영화 제목
        form.add(createFieldLabel("영화 제목", false));
        form.add(Box.createVerticalStrut(6));
        styleInputField(titleField, "");
        form.add(titleField);
        form.add(Box.createVerticalStrut(12));

        // 2. 장르 / 관람등급 (2열 동적 배치)
        JPanel genreRatingRow = new JPanel(new GridLayout(1, 2, 10, 0));
        genreRatingRow.setOpaque(false);
        genreRatingRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel genreCol = new JPanel();
        genreCol.setLayout(new BoxLayout(genreCol, BoxLayout.Y_AXIS));
        genreCol.setOpaque(false);
        genreCol.add(createFieldLabel("장르", false));
        genreCol.add(Box.createVerticalStrut(6));
        styleInputField(genreField, "");
        genreCol.add(genreField);

        JPanel ratingCol = new JPanel();
        ratingCol.setLayout(new BoxLayout(ratingCol, BoxLayout.Y_AXIS));
        ratingCol.setOpaque(false);
        ratingCol.add(createFieldLabel("관람등급", false));
        ratingCol.add(Box.createVerticalStrut(6));
        ratingCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        ratingCombo.setBackground(Color.WHITE);
        ratingCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        ratingCombo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        ratingCombo.setPreferredSize(new Dimension(100, 34));
        ratingCol.add(ratingCombo);

        genreRatingRow.add(genreCol);
        genreRatingRow.add(ratingCol);
        genreRatingRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        form.add(genreRatingRow);
        form.add(Box.createVerticalStrut(12));

        // 3. 상영시간 (분)
        form.add(createFieldLabel("상영시간 (분)", false));
        form.add(Box.createVerticalStrut(6));
        styleInputField(runtimeField, "");
        form.add(runtimeField);
        form.add(Box.createVerticalStrut(12));

        // 4. 개봉일 / 종영일 선택 (2열 동적 배치)
        JPanel dateRow = new JPanel(new GridLayout(1, 2, 10, 0));
        dateRow.setOpaque(false);
        dateRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel releaseCol = new JPanel();
        releaseCol.setLayout(new BoxLayout(releaseCol, BoxLayout.Y_AXIS));
        releaseCol.setOpaque(false);
        releaseCol.add(createFieldLabel("개봉일", false));
        releaseCol.add(Box.createVerticalStrut(6));
        styleInputField(releaseDateField, LocalDate.now().toString());
        releaseCol.add(releaseDateField);

        JPanel endCol = new JPanel();
        endCol.setLayout(new BoxLayout(endCol, BoxLayout.Y_AXIS));
        endCol.setOpaque(false);
        endCol.add(createFieldLabel("종영일", true));
        endCol.add(Box.createVerticalStrut(6));
        styleInputField(endDateField, "연도-월-일");
        endCol.add(endDateField);

        dateRow.add(releaseCol);
        dateRow.add(endCol);
        dateRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        form.add(dateRow);
        form.add(Box.createVerticalStrut(12));

        // 5. 줄거리 선택
        form.add(createFieldLabel("줄거리", true));
        form.add(Box.createVerticalStrut(6));
        synopsisArea.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        synopsisArea.setLineWrap(true);
        synopsisArea.setWrapStyleWord(true);
        JScrollPane synopsisScroll = new JScrollPane(synopsisArea);
        synopsisScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        synopsisScroll.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        synopsisScroll.setPreferredSize(new Dimension(100, 96));
        synopsisScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 140));
        form.add(synopsisScroll);
        form.add(Box.createVerticalStrut(16));

        // 6. 영화 등록 버튼 (UI.COLOR_RED_BTN)
        registerButton.setFont(new Font(UI.FONT, Font.BOLD, 12));
        registerButton.setBackground(UI.COLOR_RED_BTN);
        registerButton.setForeground(Color.WHITE);
        registerButton.setFocusPainted(false);
        registerButton.setBorderPainted(false);
        registerButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        registerButton.putClientProperty("FlatLaf.style", "arc: 10");
        registerButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        registerButton.setPreferredSize(new Dimension(110, 36));
        registerButton.setMaximumSize(new Dimension(120, 36));
        registerButton.addActionListener(e -> handleRegisterMovie());

        form.add(registerButton);
        form.add(Box.createVerticalGlue());

        JScrollPane formScroll = new JScrollPane(form);
        formScroll.setBorder(null);
        formScroll.getViewport().setBackground(Color.WHITE);
        formScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        card.add(formScroll, BorderLayout.CENTER);
        return card;
    }

    private void handleRegisterMovie() {
        String title = titleField.getText().strip();
        String genre = genreField.getText().strip();
        String rating = (String) ratingCombo.getSelectedItem();
        String runtimeRaw = runtimeField.getText().strip();
        String releaseRaw = releaseDateField.getText().strip();
        String endRaw = endDateField.getText().strip();
        String synopsis = synopsisArea.getText().strip();

        if (title.isEmpty() || title.length() > 160) {
            JOptionPane.showMessageDialog(this, "영화 제목을 1~160자 이내로 입력해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            titleField.requestFocusInWindow();
            return;
        }
        if (genre.isEmpty() || genre.length() > 40) {
            JOptionPane.showMessageDialog(this, "장르를 1~40자 이내로 입력해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            genreField.requestFocusInWindow();
            return;
        }

        int runtimeMinutes;
        try {
            runtimeMinutes = Integer.parseInt(runtimeRaw);
            if (runtimeMinutes < 1 || runtimeMinutes > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "상영시간은 1~65,535 사이의 숫자로 입력해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            runtimeField.requestFocusInWindow();
            return;
        }

        LocalDate releaseDate;
        try {
            releaseDate = LocalDate.parse(releaseRaw);
        } catch (DateTimeParseException ex) {
            JOptionPane.showMessageDialog(this, "개봉일을 YYYY-MM-DD 형식으로 입력해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            releaseDateField.requestFocusInWindow();
            return;
        }

        LocalDate endDate = null;
        if (!endRaw.isEmpty()) {
            try {
                endDate = LocalDate.parse(endRaw);
            } catch (DateTimeParseException ex) {
                JOptionPane.showMessageDialog(this, "종영일은 YYYY-MM-DD 형식으로 입력해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
                endDateField.requestFocusInWindow();
                return;
            }
            if (endDate.isBefore(releaseDate)) {
                JOptionPane.showMessageDialog(this, "종영일은 개봉일 당일 또는 이후여야 합니다.", "입력 오류", JOptionPane.WARNING_MESSAGE);
                endDateField.requestFocusInWindow();
                return;
            }
        }

        if (synopsis.length() > 1500) {
            JOptionPane.showMessageDialog(this, "줄거리는 최대 1,500자까지 입력할 수 있습니다.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            synopsisArea.requestFocusInWindow();
            return;
        }

        // TODO: 백엔드 AdminClient.registerMovie(adminToken, request) 연결
        LocalDate today = LocalDate.now();
        String status = releaseDate.isAfter(today)
                ? "UPCOMING"
                : (endDate != null && endDate.isBefore(today) ? "ENDED" : "SHOWING");

        movies.add(new MovieItem(
                nextTempId++, title, genre, rating, runtimeMinutes,
                releaseDate, endDate, status, synopsis));

        titleField.setText("");
        genreField.setText("");
        ratingCombo.setSelectedIndex(0);
        runtimeField.setText("");
        releaseDateField.setText("");
        endDateField.setText("");
        synopsisArea.setText("");

        refreshMovieList();
        JOptionPane.showMessageDialog(this, "영화가 등록되었습니다.");
    }

    private JPanel createWhiteCardPanel() {
        JPanel panel = new JPanel();
        panel.setBackground(Color.WHITE);
        panel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1),
                new EmptyBorder(20, 22, 20, 22)
        ));
        panel.putClientProperty("FlatLaf.style", "arc: 16");
        return panel;
    }

    private JPanel createFieldLabel(String title, boolean optional) {
        JPanel labelRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        labelRow.setOpaque(false);
        labelRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel main = new JLabel(title);
        main.setFont(new Font(UI.FONT, Font.BOLD, 12));
        main.setForeground(UI.COLOR_TEXT_MAIN);
        labelRow.add(main);

        if (optional) {
            JLabel opt = new JLabel("선택");
            opt.setFont(new Font(UI.FONT, Font.PLAIN, 11));
            opt.setForeground(UI.COLOR_TEXT_SUB);
            labelRow.add(opt);
        }

        labelRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        return labelRow;
    }

    private void styleInputField(JTextField field, String placeholder) {
        field.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        field.putClientProperty("FlatLaf.style", "arc: 10");
        if (!placeholder.isEmpty()) {
            field.putClientProperty("JTextField.placeholderText", placeholder);
        }
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setPreferredSize(new Dimension(100, 34));
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
    }

    private void styleSmallOutlineButton(JButton btn) {
        btn.setFont(new Font(UI.FONT, Font.BOLD, 11));
        btn.setForeground(UI.COLOR_TEXT_MAIN);
        btn.setBackground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setPreferredSize(new Dimension(72, 30));
        btn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
    }
}