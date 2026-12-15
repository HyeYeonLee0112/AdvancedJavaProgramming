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
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
import javax.swing.SwingWorker;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;

import cinema.client.UI;
import cinema.client.transport.AdminClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningConflict;

public final class AdminManageMovies extends JPanel {

    private static final String[] RATINGS = {
            "전체 관람가", "12세 이상", "15세 이상", "청소년 관람불가"
    };
    private static final DateTimeFormatter CONFLICT_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    
    private final AdminClient adminClient;
    private final Supplier<String> adminTokenSupplier;
    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;
    private final Runnable onSessionInvalid;
    private final Runnable onMoviesChanged;

    private final List<AdminMovieSummary> movies = new ArrayList<>();
    private final Map<Long, List<ScreeningConflict>> cardConflicts = new LinkedHashMap<>();
    private final Map<Long, String> pendingEndDateInputs = new LinkedHashMap<>();

    private boolean isLoadingList = false;
    private boolean isSubmittingRegister = false;
    private Long savingMovieId = null;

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

    public AdminManageMovies(
            AdminClient adminClient,
            Supplier<String> adminTokenSupplier,
            Consumer<String> onSelectTab,
            Runnable onAdminLogout,
            Runnable onSessionInvalid
    ) {
        this(adminClient, adminTokenSupplier, onSelectTab, onAdminLogout, onSessionInvalid, () -> {});
    }

    public AdminManageMovies(
            AdminClient adminClient,
            Supplier<String> adminTokenSupplier,
            Consumer<String> onSelectTab,
            Runnable onAdminLogout,
            Runnable onSessionInvalid,
            Runnable onMoviesChanged
    ) {
        super(new BorderLayout(0, 16));
        this.adminClient = Objects.requireNonNull(adminClient, "adminClient");
        this.adminTokenSupplier = Objects.requireNonNull(adminTokenSupplier, "adminTokenSupplier");
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");
        this.onSessionInvalid = Objects.requireNonNull(onSessionInvalid, "onSessionInvalid");
        this.onMoviesChanged = onMoviesChanged != null ? onMoviesChanged : () -> {};

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createMainContent(), BorderLayout.CENTER);

        refreshMovieList();
    }

    /** 관리자 로그아웃 또는 세션 만료 시 목록과 오류 상태를 비움 */
    public void clearMovies() {
        movies.clear();
        cardConflicts.clear();
        pendingEndDateInputs.clear();
        refreshMovieList();
    }

    /** 영화 관리 탭 진입 및 저장 성공 후 전체 영화 목록을 서버에서 조회함 */
    public void loadMovies() {
        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearMovies();
            return;
        }
        if (isLoadingList) {
            return;
        }
        isLoadingList = true;

        new SwingWorker<AdminMovieListResult, Void>() {
            @Override
            protected AdminMovieListResult doInBackground() {
                return adminClient.listMovies(token);
            }

            @Override
            protected void done() {
                isLoadingList = false;
                AdminMovieListResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = AdminMovieListResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = AdminMovieListResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (!result.success()) {
                    handleCommonError(result.errorCode(), "영화 목록을 불러오지 못했습니다.");
                    return;
                }

                movies.clear();
                movies.addAll(result.movies());
                cardConflicts.clear();
                pendingEndDateInputs.clear();
                refreshMovieList();
            }
        }.execute();
    }

    private JPanel createTopHeaderAndTabs() {
        JPanel topWrapper = new JPanel(new BorderLayout(0, 16));
        topWrapper.setOpaque(false);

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
        } else {
            tab.addActionListener(e -> loadMovies());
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
        JPanel card = UI.createCardPanel();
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
                AdminMovieSummary item = movies.get(i);
                movieListContainer.add(createMovieRowPanel(item, i < movies.size() - 1));
            }
        }

        movieListContainer.revalidate();
        movieListContainer.repaint();
    }

    private JPanel createMovieRowPanel(AdminMovieSummary item, boolean hasBottomDivider) {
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

        JLabel titleLabel = new JLabel(item.title());
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 14));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        topLine.add(titleLabel, BorderLayout.CENTER);

        JLabel badge = createStatusBadge(item.status());
        JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        badgeWrap.setOpaque(false);
        badgeWrap.add(badge);
        topLine.add(badgeWrap, BorderLayout.EAST);

        row.add(topLine);
        row.add(Box.createVerticalStrut(4));

        // 2행: 장르 · 상영시간 · 관람등급 (명세서 ⑤ 형식)
        String info = item.genre() + " · " + item.runtimeMinutes() + "분 · " + item.rating();
        JLabel metaLabel = new JLabel(info);
        metaLabel.setFont(UI.FONT_BODY);
        metaLabel.setForeground(UI.COLOR_TEXT_SUB);
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(metaLabel);
        row.add(Box.createVerticalStrut(3));

        // 3행: 개봉일
        JLabel releaseLabel = new JLabel("개봉일 " + item.releaseDate());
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

        String displayEndDate = pendingEndDateInputs.containsKey(item.movieId())
                ? pendingEndDateInputs.get(item.movieId())
                : (item.endDate() != null ? item.endDate().toString() : "");

        JTextField itemEndField = new JTextField(11);
        itemEndField.setText(displayEndDate);
        itemEndField.putClientProperty("JTextField.placeholderText", "연도-월-일");
        itemEndField.putClientProperty("FlatLaf.style", "arc: 8");
        itemEndField.setPreferredSize(new Dimension(130, 30));

        boolean isBusyThisMovie = (savingMovieId != null && savingMovieId == item.movieId());

        JButton saveDateBtn = new JButton("날짜 저장");
        styleSmallOutlineButton(saveDateBtn);
        saveDateBtn.setEnabled(!isBusyThisMovie);
        saveDateBtn.addActionListener(e -> handleSaveEndDate(item, itemEndField.getText().strip()));

        JButton retireBtn = new JButton("즉시 종영");
        styleSmallOutlineButton(retireBtn);
        boolean canRetire = item.status() != MovieStatus.SUSPENDED && item.status() != MovieStatus.ENDED;
        retireBtn.setEnabled(canRetire && !isBusyThisMovie);
        retireBtn.addActionListener(e -> handleRetireMovie(item));

        controlLine.add(itemEndField);
        controlLine.add(saveDateBtn);
        controlLine.add(retireBtn);
        row.add(controlLine);

        // 6행: 날짜 저장 거절(ACTIVE_BOOKINGS) 시 카드 아래 충돌 회차 표시 (명세서 ⑰)
        List<ScreeningConflict> conflicts = cardConflicts.get(item.movieId());
        if (conflicts != null && !conflicts.isEmpty()) {
            row.add(Box.createVerticalStrut(6));
            String conflictSummary = formatConflictsLine(conflicts);
            JLabel conflictLabel = new JLabel(
                    "<html>이미 예매된 미종료 회차가 있습니다. " + conflictSummary + "</html>"
            );
            conflictLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
            conflictLabel.setForeground(UI.COLOR_RED_BTN);
            conflictLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.add(conflictLabel);
        }

        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private String formatConflictsLine(List<ScreeningConflict> conflicts) {
        List<String> parts = new ArrayList<>();
        for (ScreeningConflict c : conflicts) {
            parts.add(c.startsAt().format(CONFLICT_TIME_FMT) + " " + c.auditoriumName());
        }
        return String.join(", ", parts);
    }

    private JLabel createStatusBadge(MovieStatus status) {
        String labelText;
        Color bg;
        Color fg;

        switch (status) {
            case UPCOMING -> {
                labelText = "개봉 예정";
                bg = UI.COLOR_BADGE_UPCOMING_BG;
                fg = UI.COLOR_BADGE_UPCOMING_FG;
            }
            case ENDED -> {
                labelText = "종영";
                bg = UI.COLOR_BADGE_ENDED_BG;
                fg = UI.COLOR_BADGE_ENDED_FG;
            }
            case SUSPENDED -> {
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

    private void handleSaveEndDate(AdminMovieSummary item, String rawEndDate) {
        if (savingMovieId != null) {
            return;
        }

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
            if (parsedEnd.isBefore(item.releaseDate())) {
                JOptionPane.showMessageDialog(
                        this,
                        "종영일은 개봉일(" + item.releaseDate() + ") 당일 또는 이후여야 합니다.",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            onSessionInvalid.run();
            return;
        }

        savingMovieId = item.movieId();
        pendingEndDateInputs.put(item.movieId(), rawEndDate);
        refreshMovieList();

        final LocalDate targetEndDate = parsedEnd;
        new SwingWorker<AdminMovieSaveResult, Void>() {
            @Override
            protected AdminMovieSaveResult doInBackground() {
                return adminClient.updateEndDate(token, item.movieId(), targetEndDate);
            }

            @Override
            protected void done() {
                savingMovieId = null;
                AdminMovieSaveResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (result.success()) {
                    cardConflicts.remove(item.movieId());
                    pendingEndDateInputs.remove(item.movieId());
                    JOptionPane.showMessageDialog(AdminManageMovies.this, "종영일을 저장했습니다.");
                    loadMovies();
                    onMoviesChanged.run();
                    return;
                }

                if (result.errorCode() == AdminErrorCode.ACTIVE_BOOKINGS) {
                    cardConflicts.put(item.movieId(), result.conflicts());
                    refreshMovieList();
                    return;
                }

                refreshMovieList();
                handleSaveError(result.errorCode(), "종영일을 저장하지 못했습니다.");
            }
        }.execute();
    }

    private void handleRetireMovie(AdminMovieSummary item) {
        if (savingMovieId != null) {
            return;
        }

        // 명세서 ⑯: 상영 중인 카드에서 확인 창을 먼저 열고, 확정 시 서버에 즉시 종영 요청
        Object[] options = { "즉시 종영 확정", "닫기" };
        int choice = JOptionPane.showOptionDialog(
                this,
                "이 영화를 즉시 종영할까요?\n\n"
                        + item.title() + "의 신규 예매를 즉시 중지합니다.\n"
                        + "기존 예매와 예정된 종영일은 유지됩니다.\n"
                        + "이후 종영일을 변경해도 판매는 재개되지 않습니다.",
                "즉시 종영",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[1]
        );
        if (choice != 0) {
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            onSessionInvalid.run();
            return;
        }

        savingMovieId = item.movieId();
        refreshMovieList();

        new SwingWorker<AdminMovieSaveResult, Void>() {
            @Override
            protected AdminMovieSaveResult doInBackground() {
                return adminClient.retireMovie(token, item.movieId());
            }

            @Override
            protected void done() {
                savingMovieId = null;
                AdminMovieSaveResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (result.success()) {
                    cardConflicts.remove(item.movieId());
                    JOptionPane.showMessageDialog(AdminManageMovies.this, "영화를 즉시 종영 처리했습니다.");
                    loadMovies();
                    onMoviesChanged.run();
                    return;
                }

                refreshMovieList();

                // 명세서 ⑱·⑳: ACTIVE_BOOKINGS 거절 시 확정 버튼 없이 닫기만 있는 안내 창 표시
                if (result.errorCode() == AdminErrorCode.ACTIVE_BOOKINGS) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("즉시 종영할 수 없어요.\n아직 끝나지 않은 확정 예매가 있습니다.\n\n");
                    for (ScreeningConflict c : result.conflicts()) {
                        sb.append("• ")
                          .append(c.startsAt().format(CONFLICT_TIME_FMT))
                          .append(" ")
                          .append(c.auditoriumName())
                          .append("\n");
                    }
                    Object[] closeOnly = { "닫기" };
                    JOptionPane.showOptionDialog(
                            AdminManageMovies.this,
                            sb.toString().strip(),
                            "즉시 종영 불가",
                            JOptionPane.DEFAULT_OPTION,
                            JOptionPane.WARNING_MESSAGE,
                            null,
                            closeOnly,
                            closeOnly[0]
                    );
                    return;
                }

                handleSaveError(result.errorCode(), "즉시 종영 처리에 실패했습니다.");
            }
        }.execute();
    }

    private JPanel createRightRegisterCard() {
        JPanel card = UI.createCardPanel();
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

        // 2. 장르 / 관람등급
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

        // 4. 개봉일 / 종영일 선택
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

        // 6. 영화 등록 버튼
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
        if (isSubmittingRegister) {
            return;
        }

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

        RegisterMovieRequest request = new RegisterMovieRequest(
                title, genre, rating, runtimeMinutes, releaseDate, endDate, synopsis
        );
        if (!request.isValid()) {
            JOptionPane.showMessageDialog(this, "입력값을 다시 확인해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            onSessionInvalid.run();
            return;
        }

        isSubmittingRegister = true;
        registerButton.setEnabled(false);

        new SwingWorker<AdminMovieSaveResult, Void>() {
            @Override
            protected AdminMovieSaveResult doInBackground() {
                return adminClient.registerMovie(token, request);
            }

            @Override
            protected void done() {
                isSubmittingRegister = false;
                registerButton.setEnabled(true);

                AdminMovieSaveResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                // 명세서 ⑬: 성공일 때만 입력을 비우고 목록을 다시 조회함
                if (result.success()) {
                    titleField.setText("");
                    genreField.setText("");
                    ratingCombo.setSelectedIndex(0);
                    runtimeField.setText("");
                    releaseDateField.setText("");
                    endDateField.setText("");
                    synopsisArea.setText("");

                    JOptionPane.showMessageDialog(AdminManageMovies.this, "영화가 등록되었습니다.");
                    loadMovies();
                    onMoviesChanged.run();
                    return;
                }

                // 실패하면 입력값 유지
                handleSaveError(result.errorCode(), "영화를 등록하지 못했습니다.");
            }
        }.execute();
    }

    /** 명세서 6. 공통 오류 처리 (목록 조회용) */
    private void handleCommonError(AdminErrorCode errorCode, String defaultMessage) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearMovies();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearMovies();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 접근할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        String msg = switch (errorCode) {
            case NETWORK_ERROR -> "서버와 연결할 수 없습니다. 네트워크 상태를 확인한 뒤 다시 조회해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답 대기 시간이 초과되었습니다. 다시 조회해 주세요.";
            default -> defaultMessage;
        };
        JOptionPane.showMessageDialog(this, msg, "조회 오류", JOptionPane.WARNING_MESSAGE);
    }

    /** 명세서 6. 공통 오류 처리 (등록/수정/즉시 종영 저장용) */
    private void handleSaveError(AdminErrorCode errorCode, String defaultMessage) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearMovies();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearMovies();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 요청을 처리할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.MOVIE_NOT_FOUND) {
            JOptionPane.showMessageDialog(this, "대상 영화 정보를 찾을 수 없습니다. 목록을 다시 조회합니다.", "영화 없음", JOptionPane.WARNING_MESSAGE);
            loadMovies();
            return;
        }
        if (errorCode == AdminErrorCode.NETWORK_ERROR || errorCode == AdminErrorCode.REQUEST_TIMEOUT) {
            JOptionPane.showMessageDialog(
                    this,
                    "서버 응답이 끊겼거나 시간 초과되었습니다.\n중복 요청 방지를 위해 자동 재전송하지 않았으니 영화 목록에서 반영 여부를 먼저 확인해 주세요.",
                    "통신 지연",
                    JOptionPane.WARNING_MESSAGE
            );
            loadMovies();
            return;
        }
        String msg = (errorCode == AdminErrorCode.INVALID_INPUT)
                ? "입력값이 올바르지 않습니다. 내용을 다시 확인해 주세요."
                : defaultMessage;
        JOptionPane.showMessageDialog(this, msg, "요청 실패", JOptionPane.WARNING_MESSAGE);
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