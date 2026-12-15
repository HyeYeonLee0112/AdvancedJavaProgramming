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
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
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
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import cinema.client.UI;
import cinema.client.transport.AdminClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.admin.ScreeningResult.Hall;

public final class AdminScreeningSchedule extends JPanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    /** 시간표 카드 본문 클릭 시 예매 현황 탭으로 넘겨줄 선택 정보 */
    public record SelectedScreeningRef(
            long screeningId,
            long movieId,
            String movieTitle,
            LocalDate screeningDate
    ) {}

    private static final class MovieOption {
        final long movieId;
        final String title;
        final int runtimeMinutes;
        final LocalDate releaseDate;
        final LocalDate endDate;
        final MovieStatus status;

        MovieOption(AdminMovieSummary summary) {
            this.movieId = summary.movieId();
            this.title = summary.title();
            this.runtimeMinutes = summary.runtimeMinutes();
            this.releaseDate = summary.releaseDate();
            this.endDate = summary.endDate();
            this.status = summary.status();
        }

        MovieOption(long movieId, String title, int runtimeMinutes) {
            this.movieId = movieId;
            this.title = title;
            this.runtimeMinutes = runtimeMinutes;
            this.releaseDate = null;
            this.endDate = null;
            this.status = MovieStatus.SHOWING;
        }

        boolean isSchedulableOn(LocalDate day) {
            if (status == MovieStatus.SUSPENDED) {
                return false;
            }
            if (releaseDate != null && day.isBefore(releaseDate)) {
                return false;
            }
            if (endDate != null && day.isAfter(endDate)) {
                return false;
            }
            return true;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private static final class HallOption {
        final long hallId;
        final String name;

        HallOption(Hall hall) {
            this.hallId = hall.id();
            this.name = hall.name();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static final class LoadBundle {
        final ScreeningResult screeningResult;
        final AdminMovieListResult movieListResult;

        LoadBundle(ScreeningResult screeningResult, AdminMovieListResult movieListResult) {
            this.screeningResult = screeningResult;
            this.movieListResult = movieListResult;
        }
    }

    private final AdminClient adminClient;
    private final Supplier<String> adminTokenSupplier;
    private final Consumer<String> onSelectTab;
    private final Consumer<SelectedScreeningRef> onOpenBookingStatus;
    private final Runnable onAdminLogout;
    private final Runnable onSessionInvalid;

    private final List<MovieOption> allMovieOptions = new ArrayList<>();
    private final List<Hall> halls = new ArrayList<>();
    private final List<ScreeningCard> cards = new ArrayList<>();

    private LocalDate selectedDate = LocalDate.now();
    private boolean groupByAuditorium = false;
    private ScreeningCard editingCard = null;
    private boolean isSavingOrDeleting = false;
    private boolean isLoadingSchedules = false;
    private String tableEmptyMessage = "해당 편성일에 등록된 상영 회차가 없습니다.";
    private final AtomicLong latestLoadSeq = new AtomicLong(0L);

    // 상단 시간표 카드 컴포넌트
    private final JLabel scheduleSummaryLabel = new JLabel();
    private final JTextField dateField = new JTextField(10);
    private final JButton byMovieBtn = new JButton("영화별");
    private final JButton byAuditoriumBtn = new JButton("상영관별");
    private final JPanel tableWrapper = new JPanel(new BorderLayout());

    // 하단 회차 추가/수정 카드 컴포넌트
    private final JLabel formHeaderLabel = new JLabel("회차 추가");
    private final JComboBox<MovieOption> movieCombo = new JComboBox<>();
    private final JComboBox<HallOption> auditoriumCombo = new JComboBox<>();
    private final JTextField startTimeField = new JTextField();
    private final JLabel endTimeDisplayLabel = new JLabel("시작 시각을 선택해 주세요.");
    private final JButton saveScheduleBtn = new JButton("편성 저장");
    private final JButton closeEditBtn = new JButton("편집 닫기");
    private final JButton deleteScheduleBtn = new JButton("회차 삭제");

    public AdminScreeningSchedule(
            AdminClient adminClient,
            Supplier<String> adminTokenSupplier,
            Consumer<String> onSelectTab,
            Consumer<SelectedScreeningRef> onOpenBookingStatus,
            Runnable onAdminLogout,
            Runnable onSessionInvalid
    ) {
        super(new BorderLayout(0, 16));
        this.adminClient = Objects.requireNonNull(adminClient, "adminClient");
        this.adminTokenSupplier = Objects.requireNonNull(adminTokenSupplier, "adminTokenSupplier");
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onOpenBookingStatus = Objects.requireNonNull(onOpenBookingStatus, "onOpenBookingStatus");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");
        this.onSessionInvalid = Objects.requireNonNull(onSessionInvalid, "onSessionInvalid");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createScrollableBody(), BorderLayout.CENTER);

        updateViewModeButtons();
        refreshScheduleTable();
        updateFormModeUI();
    }

    /** 관리자 로그아웃 또는 세션 만료 시 목록과 편집 상태를 비움 */
    public void clearSchedules() {
        latestLoadSeq.incrementAndGet();
        allMovieOptions.clear();
        halls.clear();
        cards.clear();
        editingCard = null;
        movieCombo.removeAllItems();
        auditoriumCombo.removeAllItems();
        updateFormModeUI();
        refreshScheduleTable();
    }

    /** 상영 편성 탭 진입, 날짜 변경, 저장/삭제 후 최신 영화·상영관·시간표를 조회함 */
    public void loadSchedules() {
        loadSchedulesForDate(selectedDate, null);
    }

    private void loadSchedulesForDate(LocalDate targetDate, Long selectAfterLoadScreeningId) {
        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearSchedules();
            return;
        }

        final long reqSeq = latestLoadSeq.incrementAndGet();
        isLoadingSchedules = true;
        cards.clear();
        editingCard = null;
        tableEmptyMessage = targetDate + " 상영 시간표를 불러오는 중입니다...";
        updateFormModeUI();
        setActionButtonsEnabled(false);
        refreshScheduleTable();

        new SwingWorker<LoadBundle, Void>() {
            @Override
            protected LoadBundle doInBackground() {
                ScreeningResult sr = adminClient.listScreenings(token, targetDate);
                AdminMovieListResult mr = adminClient.listMovies(token);
                return new LoadBundle(sr, mr);
            }

            @Override
            protected void done() {
                // 사용자가 그사이 다른 날짜로 이동했다면 이전 날짜의 늦은 응답은 무시함
                if (reqSeq != latestLoadSeq.get()) {
                    return;
                }

                isLoadingSchedules = false;
                setActionButtonsEnabled(!isSavingOrDeleting);

                LoadBundle bundle;
                try {
                    bundle = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    bundle = new LoadBundle(
                            ScreeningResult.failure(AdminErrorCode.SERVER_ERROR),
                            AdminMovieListResult.failure(AdminErrorCode.SERVER_ERROR)
                    );
                } catch (ExecutionException e) {
                    bundle = new LoadBundle(
                            ScreeningResult.failure(AdminErrorCode.SERVER_ERROR),
                            AdminMovieListResult.failure(AdminErrorCode.SERVER_ERROR)
                    );
                }

                if (!bundle.screeningResult.success()) {
                    tableEmptyMessage = targetDate + " 상영 시간표를 불러오지 못했습니다. 편성일을 다시 확인하거나 탭을 눌러 재조회해 주세요.";
                    refreshScheduleTable();
                    handleScreeningError(bundle.screeningResult.errorCode(), "상영 시간표를 불러오지 못했습니다.");
                    return;
                }

                tableEmptyMessage = "해당 편성일에 등록된 상영 회차가 없습니다.";

                if (bundle.movieListResult.success()) {
                    allMovieOptions.clear();
                    for (AdminMovieSummary m : bundle.movieListResult.movies()) {
                        allMovieOptions.add(new MovieOption(m));
                    }
                }

                halls.clear();
                halls.addAll(bundle.screeningResult.halls());

                cards.clear();
                cards.addAll(bundle.screeningResult.cards());

                rebuildHallCombo();

                if (selectAfterLoadScreeningId != null) {
                    ScreeningCard updated = findCardById(selectAfterLoadScreeningId);
                    if (updated != null && updated.editable()) {
                        editingCard = updated;
                    } else {
                        editingCard = null;
                    }
                } else if (editingCard != null) {
                    ScreeningCard refreshed = findCardById(editingCard.screeningId());
                    if (refreshed != null && refreshed.editable()) {
                        editingCard = refreshed;
                    } else {
                        editingCard = null;
                    }
                }

                rebuildMovieCombo();
                updateFormModeUI();
                updateCalculatedEndTime();
                refreshScheduleTable();
            }
        }.execute();
    }

    private ScreeningCard findCardById(long screeningId) {
        for (ScreeningCard c : cards) {
            if (c.screeningId() == screeningId) {
                return c;
            }
        }
        return null;
    }

    private void rebuildHallCombo() {
        HallOption prev = (HallOption) auditoriumCombo.getSelectedItem();
        Long prevId = prev != null ? prev.hallId : null;

        auditoriumCombo.removeAllItems();
        for (Hall h : halls) {
            auditoriumCombo.addItem(new HallOption(h));
        }
        if (prevId != null) {
            for (int i = 0; i < auditoriumCombo.getItemCount(); i++) {
                if (auditoriumCombo.getItemAt(i).hallId == prevId) {
                    auditoriumCombo.setSelectedIndex(i);
                    break;
                }
            }
        }
    }

    private void rebuildMovieCombo() {
        MovieOption prev = (MovieOption) movieCombo.getSelectedItem();
        Long prevMovieId = prev != null ? prev.movieId : null;

        movieCombo.removeAllItems();

        if (editingCard != null) {
            // 명세서 ⑰: 수정 모드에서는 원래 영화를 고정 표시함
            MovieOption matched = null;
            for (MovieOption opt : allMovieOptions) {
                if (opt.movieId == editingCard.movieId()) {
                    matched = opt;
                    break;
                }
            }
            if (matched == null) {
                int mins = (int) java.time.Duration.between(editingCard.start(), editingCard.end()).toMinutes();
                matched = new MovieOption(editingCard.movieId(), editingCard.title(), Math.max(1, mins));
            }
            movieCombo.addItem(matched);
            movieCombo.setSelectedIndex(0);
            movieCombo.setEnabled(false);
            return;
        }

        // 명세서 ⑫: 편성일이 상영 기간 내이고 SUSPENDED가 아닌 영화만 선택 가능
        movieCombo.setEnabled(true);
        for (MovieOption opt : allMovieOptions) {
            if (opt.isSchedulableOn(selectedDate)) {
                movieCombo.addItem(opt);
            }
        }

        if (prevMovieId != null) {
            for (int i = 0; i < movieCombo.getItemCount(); i++) {
                if (movieCombo.getItemAt(i).movieId == prevMovieId) {
                    movieCombo.setSelectedIndex(i);
                    break;
                }
            }
        }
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

        tabBar.add(createTabButton("영화 관리", "ADMIN_HOME", false));
        tabBar.add(createTabButton("상영 편성", "ADMIN_SCHEDULE", true));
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
            tab.addActionListener(e -> loadSchedules());
        }
        return tab;
    }

    private JScrollPane createScrollableBody() {
        JPanel body = new ScrollableBodyPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        JPanel scheduleCard = createScheduleTableCard();
        scheduleCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(scheduleCard);
        body.add(Box.createVerticalStrut(16));

        JPanel formCard = createScheduleFormCard();
        formCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(formCard);

        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    private static final class ScrollableBodyPanel extends JPanel implements javax.swing.Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return super.getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return Math.max(visibleRect.height - 16, 16);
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



    private JPanel createScheduleTableCard() {
        JPanel card = UI.createCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        // 상단 헤더
        JPanel headerRow = new JPanel(new BorderLayout(12, 0));
        headerRow.setOpaque(false);

        JPanel leftInfo = new JPanel();
        leftInfo.setLayout(new BoxLayout(leftInfo, BoxLayout.Y_AXIS));
        leftInfo.setOpaque(false);

        JLabel titleLabel = new JLabel("상영 시간표");
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 17));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        leftInfo.add(titleLabel);
        leftInfo.add(Box.createVerticalStrut(4));

        scheduleSummaryLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        scheduleSummaryLabel.setForeground(UI.COLOR_TEXT_SUB);
        leftInfo.add(scheduleSummaryLabel);
        leftInfo.add(Box.createVerticalStrut(10));

        JLabel guideLabel = new JLabel("회차 카드를 클릭하면 예매 현황을 보고, 우측 상단 편집 버튼으로 시간을 수정하거나 삭제할 수 있습니다.");
        guideLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        guideLabel.setForeground(UI.COLOR_TEXT_SUB);
        leftInfo.add(guideLabel);

        headerRow.add(leftInfo, BorderLayout.WEST);

        // 우측 컨트롤 영역
        JPanel rightControls = new JPanel(new GridBagLayout());
        rightControls.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.gridx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(0, 0, 4, 8);

        JLabel dateLabel = new JLabel("편성일");
        dateLabel.setFont(new Font(UI.FONT, Font.BOLD, 11));
        dateLabel.setForeground(UI.COLOR_TEXT_MAIN);
        rightControls.add(dateLabel, gbc);

        gbc.gridy = 1;
        gbc.gridx = 0;
        gbc.insets = new Insets(0, 0, 0, 8);
        dateField.setText(selectedDate.toString());
        dateField.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        dateField.putClientProperty("FlatLaf.style", "arc: 8");
        dateField.setPreferredSize(new Dimension(125, 34));
        dateField.addActionListener(e -> applyDateInput(true));
        dateField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                applyDateInput(true);
            }
        });
        dateField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyDateInput(false);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyDateInput(false);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyDateInput(false);
            }
        });
        rightControls.add(dateField, gbc);

        gbc.gridx = 1;
        gbc.insets = new Insets(0, 0, 0, 6);
        styleToggleButton(byMovieBtn);
        byMovieBtn.addActionListener(e -> {
            if (groupByAuditorium) {
                groupByAuditorium = false;
                updateViewModeButtons();
                refreshScheduleTable();
            }
        });
        rightControls.add(byMovieBtn, gbc);

        gbc.gridx = 2;
        gbc.insets = new Insets(0, 0, 0, 0);
        styleToggleButton(byAuditoriumBtn);
        byAuditoriumBtn.addActionListener(e -> {
            if (!groupByAuditorium) {
                groupByAuditorium = true;
                updateViewModeButtons();
                refreshScheduleTable();
            }
        });
        rightControls.add(byAuditoriumBtn, gbc);

        headerRow.add(rightControls, BorderLayout.EAST);
        card.add(headerRow, BorderLayout.NORTH);

        tableWrapper.setOpaque(false);
        card.add(tableWrapper, BorderLayout.CENTER);
        return card;
    }

    private void applyDateInput(boolean showAlertOnInvalid) {
        String raw = dateField.getText().strip();
        try {
            LocalDate parsed = LocalDate.parse(raw);
            if (!parsed.equals(selectedDate)) {
                selectedDate = parsed;
                if (editingCard != null && !editingCard.start().toLocalDate().equals(selectedDate)) {
                    editingCard = null;
                    updateFormModeUI();
                }
                rebuildMovieCombo();
                updateCalculatedEndTime();
                loadSchedulesForDate(selectedDate, null);
            }
        } catch (DateTimeParseException ex) {
            if (showAlertOnInvalid) {
                JOptionPane.showMessageDialog(
                        this,
                        "편성일은 YYYY-MM-DD 형식으로 입력해 주세요. (예: 2026-12-13)",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                dateField.setText(selectedDate.toString());
            }
        }
    }

    private void updateViewModeButtons() {
        applyToggleState(byMovieBtn, !groupByAuditorium);
        applyToggleState(byAuditoriumBtn, groupByAuditorium);
    }

    private void applyToggleState(JButton btn, boolean active) {
        if (active) {
            btn.setBackground(UI.COLOR_SCHEDULE_BLOCK_BG);
            btn.setForeground(UI.COLOR_RED_BTN);
            btn.setFont(new Font(UI.FONT, Font.BOLD, 12));
            btn.setBorder(new LineBorder(UI.COLOR_SCHEDULE_BLOCK_BORDER, 1, true));
        } else {
            btn.setBackground(Color.WHITE);
            btn.setForeground(UI.COLOR_TEXT_MAIN);
            btn.setFont(new Font(UI.FONT, Font.PLAIN, 12));
            btn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        }
    }

    private void refreshScheduleTable() {
        scheduleSummaryLabel.setText(selectedDate + " · " + cards.size() + "개 회차");

        tableWrapper.removeAll();

        if (cards.isEmpty()) {
            JPanel emptyBox = new JPanel(new BorderLayout());
            emptyBox.setBackground(Color.WHITE);
            emptyBox.setBorder(new CompoundBorder(
                    new LineBorder(UI.COLOR_BORDER, 1, true),
                    new EmptyBorder(32, 16, 32, 16)));
            JLabel emptyMsg = new JLabel(tableEmptyMessage, SwingConstants.CENTER);
            emptyMsg.setFont(UI.FONT_BODY);
            emptyMsg.setForeground(UI.COLOR_TEXT_SUB);
            emptyBox.add(emptyMsg, BorderLayout.CENTER);
            tableWrapper.add(emptyBox, BorderLayout.CENTER);
            tableWrapper.revalidate();
            tableWrapper.repaint();
            return;
        }

        // 시간 열 목록 추출 (오름차순 정렬)
        Set<LocalTime> timeColumnsSet = new TreeSet<>();
        for (ScreeningCard c : cards) {
            timeColumnsSet.add(c.start().toLocalTime());
        }
        List<LocalTime> timeColumns = new ArrayList<>(timeColumnsSet);

        // 행 그룹 키 목록 구성 (명세서 ⑥: 영화별은 movieId 기준, 상영관별은 hallId 기준)
        record RowKey(long id, String label) {}
        Map<RowKey, List<ScreeningCard>> rowGroups = new LinkedHashMap<>();

        if (groupByAuditorium) {
            for (Hall h : halls) {
                rowGroups.put(new RowKey(h.id(), h.name()), new ArrayList<>());
            }
            for (ScreeningCard c : cards) {
                rowGroups.computeIfAbsent(new RowKey(c.hallId(), c.hallName()), k -> new ArrayList<>()).add(c);
            }
        } else {
            for (ScreeningCard c : cards) {
                rowGroups.computeIfAbsent(new RowKey(c.movieId(), c.title()), k -> new ArrayList<>()).add(c);
            }
        }

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(Color.WHITE);
        grid.setBorder(new LineBorder(UI.COLOR_BORDER, 1));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridy = 0;

        // 1. 테이블 헤더 행
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        JPanel firstHeader = createHeaderCell(groupByAuditorium ? "상영관" : "영화", true);
        firstHeader.setPreferredSize(new Dimension(170, 38));
        firstHeader.setMinimumSize(new Dimension(170, 38));
        grid.add(firstHeader, gbc);

        int colWidth = 150;
        for (int c = 0; c < timeColumns.size(); c++) {
            gbc.gridx = c + 1;
            gbc.weightx = 1.0;
            JPanel timeHeader = createHeaderCell(timeColumns.get(c).format(TIME_FMT), false);
            timeHeader.setPreferredSize(new Dimension(colWidth, 38));
            timeHeader.setMinimumSize(new Dimension(colWidth, 38));
            grid.add(timeHeader, gbc);
        }

        // 2. 데이터 행
        int rowIdx = 1;
        int totalRows = rowGroups.size();
        for (Map.Entry<RowKey, List<ScreeningCard>> entry : rowGroups.entrySet()) {
            boolean isLastRow = (rowIdx == totalRows);
            gbc.gridy = rowIdx;

            gbc.gridx = 0;
            gbc.weightx = 0.0;
            JPanel rowTitleCell = createRowTitleCell(entry.getKey().label(), isLastRow);
            rowTitleCell.setPreferredSize(new Dimension(170, rowTitleCell.getPreferredSize().height));
            rowTitleCell.setMinimumSize(new Dimension(170, 56));
            grid.add(rowTitleCell, gbc);

            for (int c = 0; c < timeColumns.size(); c++) {
                LocalTime colTime = timeColumns.get(c);
                List<ScreeningCard> matched = new ArrayList<>();
                for (ScreeningCard cardItem : entry.getValue()) {
                    if (cardItem.start().toLocalTime().equals(colTime)) {
                        matched.add(cardItem);
                    }
                }

                gbc.gridx = c + 1;
                gbc.weightx = 1.0;
                JPanel slotCell = createTimeSlotCell(matched, isLastRow);
                slotCell.setMinimumSize(new Dimension(colWidth, 56));
                grid.add(slotCell, gbc);
            }
            rowIdx++;
        }

        JScrollPane tableScroll = new JScrollPane(grid);
        tableScroll.setBorder(null);
        tableScroll.setBackground(Color.WHITE);
        tableScroll.getViewport().setBackground(Color.WHITE);
        tableScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        tableScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
        tableScroll.getHorizontalScrollBar().setUnitIncrement(20);

        tableWrapper.add(tableScroll, BorderLayout.CENTER);
        tableWrapper.revalidate();
        tableWrapper.repaint();
        
        if (tableWrapper.getParent() instanceof JPanel cardPanel) {
            cardPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, cardPanel.getPreferredSize().height));
            cardPanel.revalidate();
        }
    }

    private JPanel createHeaderCell(String text, boolean isFirstCol) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBackground(UI.COLOR_TABLE_HEADER_BG);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, isFirstCol ? 0 : 1, 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(10, 14, 10, 14)
        ));

        JLabel label = new JLabel(text);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        cell.add(label, BorderLayout.WEST);
        return cell;
    }

    private JPanel createRowTitleCell(String title, boolean isLastRow) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBackground(Color.WHITE);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, isLastRow ? 0 : 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(14, 14, 14, 14)
        ));

        JLabel label = new JLabel(title);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        label.setVerticalAlignment(SwingConstants.TOP);
        cell.add(label, BorderLayout.NORTH);
        return cell;
    }

    private JPanel createTimeSlotCell(List<ScreeningCard> items, boolean isLastRow) {
        JPanel cell = new JPanel();
        cell.setLayout(new BoxLayout(cell, BoxLayout.Y_AXIS));
        cell.setBackground(Color.WHITE);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, 1, isLastRow ? 0 : 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(10, 10, 10, 10)
        ));

        if (items.isEmpty()) {
            JLabel dash = new JLabel("—");
            dash.setFont(new Font(UI.FONT, Font.PLAIN, 12));
            dash.setForeground(UI.COLOR_TEXT_SUB);
            dash.setAlignmentX(Component.LEFT_ALIGNMENT);
            cell.add(dash);
        } else {
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    cell.add(Box.createVerticalStrut(6));
                }
                cell.add(createScheduleBlock(items.get(i)));
            }
        }
        return cell;
    }

    private JPanel createScheduleBlock(ScreeningCard card) {
        boolean isSelected = (editingCard != null && editingCard.screeningId() == card.screeningId());

        JPanel block = new JPanel(new BorderLayout(6, 2));
        block.setBackground(UI.COLOR_SCHEDULE_BLOCK_BG);
        block.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        block.setAlignmentX(Component.LEFT_ALIGNMENT);
        block.putClientProperty("FlatLaf.style", "arc: 8");
        block.setBorder(new CompoundBorder(
                new LineBorder(
                        isSelected ? UI.COLOR_RED_BTN : UI.COLOR_SCHEDULE_BLOCK_BORDER,
                        isSelected ? 2 : 1,
                        true),
                new EmptyBorder(8, 10, 8, 10)
        ));

        // 좌측 본문 (상영관/영화명 + 시간 범위 + 편집 불가 시 사유 표시)
        JPanel leftText = new JPanel();
        leftText.setLayout(new BoxLayout(leftText, BoxLayout.Y_AXIS));
        leftText.setOpaque(false);

        String primaryText = groupByAuditorium ? card.title() : card.hallName();
        JLabel primaryLabel = new JLabel(primaryText);
        primaryLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        primaryLabel.setForeground(UI.COLOR_TEXT_MAIN);
        primaryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        String endText = card.overnight()
                ? card.end().toLocalDate() + " " + card.end().toLocalTime().format(TIME_FMT)
                : card.end().toLocalTime().format(TIME_FMT);
        JLabel timeLabel = new JLabel(card.start().toLocalTime().format(TIME_FMT) + "–" + endText);
        timeLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        timeLabel.setForeground(UI.COLOR_TEXT_SUB);
        timeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        leftText.add(primaryLabel);
        leftText.add(Box.createVerticalStrut(3));
        leftText.add(timeLabel);

        // 명세서 ⑨: 편집 불가(started / booked) 제한 사유 표시
        if (!card.editable()) {
            String reason = card.started() ? "상영 시작됨" : "확정 예매 있음";
            JLabel reasonLabel = new JLabel(reason);
            reasonLabel.setFont(new Font(UI.FONT, Font.PLAIN, 10));
            reasonLabel.setForeground(UI.COLOR_TEXT_SUB);
            reasonLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            leftText.add(Box.createVerticalStrut(2));
            leftText.add(reasonLabel);
        }

        block.add(leftText, BorderLayout.CENTER);

        // 우측 상단 편집 버튼 (명세서 ⑨: editable() == true일 때만 활성화)
        JPanel rightTop = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        rightTop.setOpaque(false);

        JButton editBtn = new JButton("편집");
        editBtn.setFont(new Font(UI.FONT, Font.BOLD, 10));
        editBtn.setBackground(Color.WHITE);
        editBtn.setForeground(card.editable() ? UI.COLOR_TEXT_MAIN : UI.COLOR_TEXT_SUB);
        editBtn.setFocusPainted(false);
        editBtn.setEnabled(card.editable());
        editBtn.setCursor(card.editable()
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());
        editBtn.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(2, 7, 2, 7)
        ));
        editBtn.addActionListener(e -> {
            if (!isLoadingSchedules && card.start().toLocalDate().equals(selectedDate)) {
                enterEditMode(card);
            }
        });

        rightTop.add(editBtn);
        block.add(rightTop, BorderLayout.EAST);

        block.setMaximumSize(new Dimension(Integer.MAX_VALUE, block.getPreferredSize().height));

        // 명세서 ⑧: 카드 본문 클릭 시 예매 현황 패널로 이동
        MouseAdapter openStatusListener = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (isLoadingSchedules || !card.start().toLocalDate().equals(selectedDate)) {
                    return;
                }
                onOpenBookingStatus.accept(new SelectedScreeningRef(
                        card.screeningId(),
                        card.movieId(),
                        card.title(),
                        card.start().toLocalDate()
                ));
            }
        };
        block.addMouseListener(openStatusListener);
        leftText.addMouseListener(openStatusListener);

        return block;
    }

    private JPanel createScheduleFormCard() {
        JPanel card = UI.createCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        formHeaderLabel.setFont(new Font(UI.FONT, Font.BOLD, 16));
        formHeaderLabel.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(formHeaderLabel, BorderLayout.NORTH);

        JPanel centerBox = new JPanel();
        centerBox.setLayout(new BoxLayout(centerBox, BoxLayout.Y_AXIS));
        centerBox.setOpaque(false);

        JPanel fieldsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        fieldsRow.setOpaque(false);
        fieldsRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 1) 영화 (고정 너비 240)
        movieCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        movieCombo.setBackground(Color.WHITE);
        setFixedSize(movieCombo, 240, 36);
        movieCombo.addActionListener(e -> updateCalculatedEndTime());
        fieldsRow.add(wrapLabeledControl("영화", movieCombo));

        // 2) 상영관 (고정 너비 120)
        auditoriumCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        auditoriumCombo.setBackground(Color.WHITE);
        setFixedSize(auditoriumCombo, 120, 36);
        fieldsRow.add(wrapLabeledControl("상영관", auditoriumCombo));

        // 3) 시작 시각 (고정 너비 130)
        startTimeField.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        startTimeField.putClientProperty("FlatLaf.style", "arc: 8");
        startTimeField.putClientProperty("JTextField.placeholderText", "예: 14:30");
        setFixedSize(startTimeField, 130, 36);
        startTimeField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }
        });
        fieldsRow.add(wrapLabeledControl("시작 시각", startTimeField));

        // 4) 종료 시각 미리보기 (고정 너비 170)
        JPanel endBox = new JPanel(new BorderLayout());
        endBox.setBackground(UI.COLOR_READONLY_BG);
        endBox.putClientProperty("FlatLaf.style", "arc: 8");
        setFixedSize(endBox, 170, 36);
        endBox.setBorder(new EmptyBorder(0, 12, 0, 12));

        endTimeDisplayLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
        endTimeDisplayLabel.setHorizontalAlignment(SwingConstants.CENTER);
        endBox.add(endTimeDisplayLabel, BorderLayout.CENTER);
        fieldsRow.add(wrapLabeledControl("종료 시각", endBox));

        centerBox.add(fieldsRow);
        centerBox.add(Box.createVerticalStrut(14));

        // 하단 버튼 행 (기존과 동일)
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        saveScheduleBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        saveScheduleBtn.setBackground(UI.COLOR_RED_BTN);
        saveScheduleBtn.setForeground(Color.WHITE);
        saveScheduleBtn.setFocusPainted(false);
        saveScheduleBtn.setBorderPainted(false);
        saveScheduleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        saveScheduleBtn.putClientProperty("FlatLaf.style", "arc: 10");
        saveScheduleBtn.setPreferredSize(new Dimension(96, 36));
        saveScheduleBtn.addActionListener(e -> handleSaveSchedule());

        closeEditBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        closeEditBtn.setBackground(Color.WHITE);
        closeEditBtn.setForeground(UI.COLOR_TEXT_MAIN);
        closeEditBtn.setFocusPainted(false);
        closeEditBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeEditBtn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        closeEditBtn.setPreferredSize(new Dimension(96, 36));
        closeEditBtn.addActionListener(e -> exitEditMode());

        deleteScheduleBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        deleteScheduleBtn.setBackground(Color.WHITE);
        deleteScheduleBtn.setForeground(UI.COLOR_RED_BTN);
        deleteScheduleBtn.setFocusPainted(false);
        deleteScheduleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        deleteScheduleBtn.setBorder(new LineBorder(UI.COLOR_SCHEDULE_BLOCK_BORDER, 1, true));
        deleteScheduleBtn.setPreferredSize(new Dimension(96, 36));
        deleteScheduleBtn.addActionListener(e -> handleDeleteSchedule());

        btnRow.add(saveScheduleBtn);
        btnRow.add(closeEditBtn);
        btnRow.add(deleteScheduleBtn);

        centerBox.add(btnRow);
        card.add(centerBox, BorderLayout.CENTER);
        return card;
    }

    private static void setFixedSize(Component comp, int width, int height) {
        Dimension size = new Dimension(width, height);
        comp.setPreferredSize(size);
        comp.setMinimumSize(size);
        comp.setMaximumSize(size);
    }


    private JPanel wrapLabeledControl(String labelText, Component control) {
        JPanel col = new JPanel(new BorderLayout(0, 6));
        col.setOpaque(false);

        JLabel label = new JLabel(labelText);
        label.setFont(new Font(UI.FONT, Font.BOLD, 11));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        col.add(label, BorderLayout.NORTH);
        col.add(control, BorderLayout.CENTER);
        return col;
    }

    private void updateCalculatedEndTime() {
        String raw = startTimeField.getText().strip();
        MovieOption selectedMovie = (MovieOption) movieCombo.getSelectedItem();

        if (raw.isEmpty() || selectedMovie == null) {
            endTimeDisplayLabel.setText("시작 시각을 선택해 주세요.");
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
            return;
        }

        try {
            LocalTime start = LocalTime.parse(raw, TIME_FMT);
            LocalDateTime startDt = LocalDateTime.of(selectedDate, start);
            LocalDateTime endDt = startDt.plusMinutes(selectedMovie.runtimeMinutes);
            boolean nextDay = !endDt.toLocalDate().equals(selectedDate);

            String text = nextDay
                    ? endDt.toLocalDate() + " " + endDt.toLocalTime().format(TIME_FMT)
                    : endDt.toLocalTime().format(TIME_FMT);
            endTimeDisplayLabel.setText(text);
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_MAIN);
        } catch (DateTimeParseException ex) {
            endTimeDisplayLabel.setText("HH:mm 형식 입력");
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
        }
    }

    private void enterEditMode(ScreeningCard card) {
        if (!card.editable()) {
            return;
        }
        this.editingCard = card;
        rebuildMovieCombo();

        for (int i = 0; i < auditoriumCombo.getItemCount(); i++) {
            if (auditoriumCombo.getItemAt(i).hallId == card.hallId()) {
                auditoriumCombo.setSelectedIndex(i);
                break;
            }
        }
        startTimeField.setText(card.start().toLocalTime().format(TIME_FMT));
        updateCalculatedEndTime();

        updateFormModeUI();
        refreshScheduleTable();
    }

    private void exitEditMode() {
        this.editingCard = null;
        rebuildMovieCombo();
        startTimeField.setText("");
        updateCalculatedEndTime();
        updateFormModeUI();
        refreshScheduleTable();
    }

    private void updateFormModeUI() {
        boolean isEdit = (editingCard != null);
        formHeaderLabel.setText(isEdit ? "회차 수정" : "회차 추가");
        closeEditBtn.setVisible(isEdit);
        deleteScheduleBtn.setVisible(isEdit);
    }

    private void setActionButtonsEnabled(boolean enabled) {
        saveScheduleBtn.setEnabled(enabled);
        closeEditBtn.setEnabled(enabled);
        deleteScheduleBtn.setEnabled(enabled);
    }

    private void handleSaveSchedule() {
    	if (isSavingOrDeleting || isLoadingSchedules) {
            return;
        }

        MovieOption movie = (MovieOption) movieCombo.getSelectedItem();
        HallOption hall = (HallOption) auditoriumCombo.getSelectedItem();
        String rawStart = startTimeField.getText().strip();

        if (movie == null) {
            JOptionPane.showMessageDialog(this, "편성할 수 있는 영화를 선택해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (hall == null) {
            JOptionPane.showMessageDialog(this, "상영관을 선택해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            return;
        }

        LocalTime parsedStart;
        try {
            parsedStart = LocalTime.parse(rawStart, TIME_FMT);
        } catch (DateTimeParseException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "시작 시각을 HH:mm 형식으로 입력해 주세요. (예: 14:30)",
                    "입력 오류",
                    JOptionPane.WARNING_MESSAGE
            );
            startTimeField.requestFocusInWindow();
            return;
        }

        LocalDateTime startDateTime = LocalDateTime.of(selectedDate, parsedStart).withSecond(0).withNano(0);
        ScreeningEdit edit = new ScreeningEdit(hall.hallId, startDateTime, ScreeningEdit.Mode.FORM);
        if (!edit.valid()) {
            JOptionPane.showMessageDialog(this, "입력값을 다시 확인해 주세요.", "입력 오류", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            onSessionInvalid.run();
            return;
        }

        final boolean isUpdate = (editingCard != null);
        final long targetId = isUpdate ? editingCard.screeningId() : movie.movieId;

        isSavingOrDeleting = true;
        setActionButtonsEnabled(false);

        new SwingWorker<ScreeningResult, Void>() {
            @Override
            protected ScreeningResult doInBackground() {
                return isUpdate
                        ? adminClient.updateScreening(token, targetId, edit)
                        : adminClient.createScreening(token, targetId, edit);
            }

            @Override
            protected void done() {
                isSavingOrDeleting = false;
                setActionButtonsEnabled(true);

                ScreeningResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (result.success()) {
                    if (isUpdate) {
                        JOptionPane.showMessageDialog(AdminScreeningSchedule.this, "상영 회차를 수정했습니다.");
                        // 명세서 ⑱: 이동 시 새 번호가 발급되므로 성공 응답의 screeningId()로 갱신
                        loadSchedulesForDate(selectedDate, result.screeningId());
                    } else {
                        startTimeField.setText("");
                        updateCalculatedEndTime();
                        JOptionPane.showMessageDialog(AdminScreeningSchedule.this, "새 상영 회차를 편성했습니다.");
                        loadSchedulesForDate(selectedDate, null);
                    }
                    return;
                }

                // 명세서 ㉓: TIME_CONFLICT 시 겹친 상대 회차 안내 및 기존 시간표·입력값 유지
                if (result.errorCode() == AdminErrorCode.TIME_CONFLICT) {
                    String conflictMsg = formatTimeConflictMessage(result.cards());
                    JOptionPane.showMessageDialog(
                            AdminScreeningSchedule.this,
                            conflictMsg,
                            "편성 시간 충돌",
                            JOptionPane.WARNING_MESSAGE
                    );
                    return;
                }

                handleScreeningError(result.errorCode(), "상영 편성을 저장하지 못했습니다.");
            }
        }.execute();
    }

    private String formatTimeConflictMessage(List<ScreeningCard> conflictCards) {
        if (conflictCards == null || conflictCards.isEmpty()) {
            return "같은 상영관에 시간이 겹치는 상영 회차가 이미 있습니다.";
        }
        StringBuilder sb = new StringBuilder();
        for (ScreeningCard c : conflictCards) {
        	String endStr = c.overnight()
                    ? c.end().toLocalDate() + " " + c.end().toLocalTime().format(TIME_FMT)
                    : c.end().toLocalTime().format(TIME_FMT);
            sb.append(c.hallName())
              .append("의 ")
              .append(c.start().toLocalDate())
              .append(" ")
              .append(c.start().toLocalTime().format(TIME_FMT))
              .append("–")
              .append(endStr)
              .append(" ")
              .append(c.title())
              .append(" 회차와 겹칩니다.\n");
        }
        return sb.toString().strip();
    }

    private void handleDeleteSchedule() {
        if (editingCard == null || isSavingOrDeleting) {
            return;
        }

        // 명세서 ⑳·㉑·㉒: 삭제 확인 창 표시
        Object[] options = { "회차 삭제", "돌아가기" };
        int confirm = JOptionPane.showOptionDialog(
                this,
                "이 회차를 삭제할까요?\n\n"
                        + editingCard.title() + " · "
                        + editingCard.start().toLocalDate() + " "
                        + editingCard.start().toLocalTime().format(TIME_FMT) + " · "
                        + editingCard.hallName(),
                "회차 삭제",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[1]
        );
        if (confirm != 0) {
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            onSessionInvalid.run();
            return;
        }

        final long targetScreeningId = editingCard.screeningId();
        isSavingOrDeleting = true;
        setActionButtonsEnabled(false);

        new SwingWorker<ScreeningResult, Void>() {
            @Override
            protected ScreeningResult doInBackground() {
                return adminClient.deleteScreening(token, targetScreeningId);
            }

            @Override
            protected void done() {
                isSavingOrDeleting = false;
                setActionButtonsEnabled(true);

                ScreeningResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (result.success()) {
                    exitEditMode();
                    JOptionPane.showMessageDialog(AdminScreeningSchedule.this, "상영 회차를 삭제했습니다.");
                    loadSchedulesForDate(selectedDate, null);
                    return;
                }

                handleScreeningError(result.errorCode(), "상영 회차를 삭제하지 못했습니다.");
            }
        }.execute();
    }

    /** 명세서 6. 충돌 및 공통 오류 응답 처리 */
    private void handleScreeningError(AdminErrorCode errorCode, String defaultMessage) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearSchedules();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearSchedules();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 접근할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACTIVE_BOOKINGS || errorCode == AdminErrorCode.ALREADY_STARTED) {
            String msg = (errorCode == AdminErrorCode.ACTIVE_BOOKINGS)
                    ? "확정 예매가 남아 있어 회차를 변경하거나 삭제할 수 없습니다."
                    : "이미 상영이 시작된 회차는 변경하거나 삭제할 수 없습니다.";
            JOptionPane.showMessageDialog(this, msg, "변경 제한", JOptionPane.WARNING_MESSAGE);
            exitEditMode();
            loadSchedulesForDate(selectedDate, null);
            return;
        }
        if (errorCode == AdminErrorCode.SCREENING_NOT_FOUND
                || errorCode == AdminErrorCode.MOVIE_NOT_FOUND
                || errorCode == AdminErrorCode.HALL_NOT_FOUND) {
            JOptionPane.showMessageDialog(this, "선택한 회차·영화·상영관 정보를 찾을 수 없어 목록을 다시 불러옵니다.", "대상 없음", JOptionPane.WARNING_MESSAGE);
            exitEditMode();
            loadSchedulesForDate(selectedDate, null);
            return;
        }
        if (errorCode == AdminErrorCode.NETWORK_ERROR || errorCode == AdminErrorCode.REQUEST_TIMEOUT) {
            JOptionPane.showMessageDialog(
                    this,
                    "서버 응답이 끊겼거나 시간 초과되었습니다.\n중복 요청 방지를 위해 자동 재전송하지 않았으니 시간표를 다시 확인해 주세요.",
                    "통신 지연",
                    JOptionPane.WARNING_MESSAGE
            );
            loadSchedulesForDate(selectedDate, null);
            return;
        }

        String msg = switch (errorCode != null ? errorCode : AdminErrorCode.SERVER_ERROR) {
            case INVALID_MOVE -> "같은 편성일 안에서만 이동할 수 있습니다.";
            case OUT_OF_PERIOD -> "선택한 영화의 상영 기간(개봉일~종영일)을 벗어난 날짜입니다.";
            case INVALID_INPUT -> "입력값이 올바르지 않습니다. 시각과 항목을 다시 확인해 주세요.";
            default -> defaultMessage;
        };
        JOptionPane.showMessageDialog(this, msg, "요청 실패", JOptionPane.WARNING_MESSAGE);
    }

//    private JPanel createWhiteCardPanel() {
//        JPanel panel = new JPanel();
//        panel.setBackground(Color.WHITE);
//        panel.setBorder(new CompoundBorder(
//                new LineBorder(UI.COLOR_BORDER, 1),
//                new EmptyBorder(20, 22, 20, 22)
//        ));
//        panel.putClientProperty("FlatLaf.style", "arc: 16");
//        return panel;
//    }

    private void styleToggleButton(JButton btn) {
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty("FlatLaf.style", "arc: 8");
        btn.setPreferredSize(new Dimension(76, 34));
    }
}