package cinema.client.admin;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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
import cinema.client.admin.AdminScreeningSchedule.SelectedScreeningRef;
import cinema.client.transport.AdminClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.admin.ScreeningStatusResult;
import cinema.dto.admin.ScreeningStatusResult.Status;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatStatus;

public final class AdminReservationStatus extends JPanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final char[] ROW_LABELS = { 'A', 'B', 'C', 'D', 'E', 'F' };
    private static final int COLS_PER_ROW = 8;
    private static final int DEFAULT_TOTAL_SEATS = ROW_LABELS.length * COLS_PER_ROW; // 48석

    /** 좌석 타일 렌더링용 상태 구분 */
    public enum SeatState {
        AVAILABLE, // 선택 가능
        BOOKED,    // 예매 확정
        DEMO_HELD  // 임시 확보
    }

    private static final class MovieFilterOption {
        final long movieId;
        final String title;
        final String statusLabel;

        MovieFilterOption(AdminMovieSummary summary) {
            this.movieId = summary.movieId();
            this.title = summary.title();
            this.statusLabel = toStatusLabel(summary.status());
        }

        private static String toStatusLabel(MovieStatus status) {
            return switch (status) {
                case UPCOMING -> "개봉 예정";
                case ENDED -> "종영";
                case SUSPENDED -> "판매 중지";
                default -> "상영 중";
            };
        }

        @Override
        public String toString() {
            return title + " · " + statusLabel;
        }
    }

    private static final class ShowtimeOption {
        final boolean emptyPlaceholder;
        final long screeningId;
        final long movieId;
        final String movieTitle;
        final LocalDate date;
        final String timeRangeText;
        final String auditorium;

        ShowtimeOption(ScreeningCard card) {
            this.emptyPlaceholder = false;
            this.screeningId = card.screeningId();
            this.movieId = card.movieId();
            this.movieTitle = card.title();
            this.date = card.start().toLocalDate();
            String endStr = card.overnight()
                    ? card.end().toLocalDate() + " " + card.end().toLocalTime().format(TIME_FMT)
                    : card.end().toLocalTime().format(TIME_FMT);
            this.timeRangeText = card.start().toLocalTime().format(TIME_FMT) + " ~ " + endStr;
            this.auditorium = card.hallName();
        }

        private ShowtimeOption() {
            this.emptyPlaceholder = true;
            this.screeningId = -1L;
            this.movieId = -1L;
            this.movieTitle = "";
            this.date = null;
            this.timeRangeText = "";
            this.auditorium = "";
        }

        static ShowtimeOption empty() {
            return new ShowtimeOption();
        }

        @Override
        public String toString() {
            if (emptyPlaceholder) {
                return "회차 없음";
            }
            return timeRangeText.substring(0, 5) + " · " + auditorium;
        }
    }

    private final AdminClient adminClient;
    private final Supplier<String> adminTokenSupplier;
    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;
    private final Runnable onSessionInvalid;

    private LocalDate selectedDate = LocalDate.now();
    private boolean updatingCombos = false;
    private final AtomicLong filterLoadSeq = new AtomicLong(0L);
    private final AtomicLong statusLoadSeq = new AtomicLong(0L);

    // 상단 필터 컴포넌트
    private final JComboBox<MovieFilterOption> movieCombo = new JComboBox<>();
    private final JTextField dateField = new JTextField(10);
    private final JComboBox<ShowtimeOption> showtimeCombo = new JComboBox<>();

    // 하단 예매 현황 카드 컴포넌트
    private final JLabel showtimeSubtitleLabel = new JLabel();
    private final JLabel confirmedCountValue = new JLabel("-");
    private final JLabel totalSeatsValue = new JLabel("-");
    private final JLabel remainingSeatsValue = new JLabel("-");
    private final JLabel adultCountValue = new JLabel("-");
    private final JLabel youthCountValue = new JLabel("-");
    private final JLabel seniorCountValue = new JLabel("-");
    private final JLabel specialCountValue = new JLabel("-");

    private final JPanel seatGridPanel = new JPanel();
    private final JLabel demoLegendLabel = new JLabel("임시 확보 (0석)");

    public AdminReservationStatus(
            AdminClient adminClient,
            Supplier<String> adminTokenSupplier,
            Consumer<String> onSelectTab,
            Runnable onAdminLogout,
            Runnable onSessionInvalid
    ) {
        super(new BorderLayout(0, 14));
        this.adminClient = Objects.requireNonNull(adminClient, "adminClient");
        this.adminTokenSupplier = Objects.requireNonNull(adminTokenSupplier, "adminTokenSupplier");
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");
        this.onSessionInvalid = Objects.requireNonNull(onSessionInvalid, "onSessionInvalid");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createScrollableBody(), BorderLayout.CENTER);

        setNoShowtimesState("영화를 선택해 주세요.");
    }

    /** 관리자 로그아웃 또는 세션 만료 시 필터와 좌석 현황을 초기화함 */
    public void clearStatus() {
        filterLoadSeq.incrementAndGet();
        statusLoadSeq.incrementAndGet();
        updatingCombos = true;
        try {
            movieCombo.removeAllItems();
            showtimeCombo.removeAllItems();
            showtimeCombo.addItem(ShowtimeOption.empty());
            showtimeCombo.setEnabled(false);
        } finally {
            updatingCombos = false;
        }
        setNoShowtimesState("선택된 회차가 없습니다.");
    }

    /** 예매 현황 탭 직접 진입 시 영화 목록과 현재 관람일의 회차를 조회함 */
    public void loadMoviesAndShowtimes() {
        loadMoviesAndSelect(null, null);
    }

    /** 상영 편성 시간표 카드 본문 클릭 시 해당 영화·날짜·회차를 자동 선택해 조회함 */
    public void openFromSchedule(SelectedScreeningRef ref) {
        if (ref == null) {
            loadMoviesAndShowtimes();
            return;
        }
        selectedDate = ref.screeningDate();
        updatingCombos = true;
        try {
            dateField.setText(selectedDate.toString());
        } finally {
            updatingCombos = false;
        }
        loadMoviesAndSelect(ref.movieId(), ref.screeningId());
    }

    private void loadMoviesAndSelect(Long targetMovieId, Long targetScreeningId) {
        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearStatus();
            return;
        }

        final long reqSeq = filterLoadSeq.incrementAndGet();

        new SwingWorker<AdminMovieListResult, Void>() {
            @Override
            protected AdminMovieListResult doInBackground() {
                return adminClient.listMovies(token);
            }

            @Override
            protected void done() {
                if (reqSeq != filterLoadSeq.get()) {
                    return;
                }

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
                    handleMovieListError(result.errorCode());
                    return;
                }

                MovieFilterOption prevSelected = (MovieFilterOption) movieCombo.getSelectedItem();
                Long desiredMovieId = targetMovieId != null
                        ? targetMovieId
                        : (prevSelected != null ? prevSelected.movieId : null);

                updatingCombos = true;
                try {
                    movieCombo.removeAllItems();
                    for (AdminMovieSummary m : result.movies()) {
                        movieCombo.addItem(new MovieFilterOption(m));
                    }
                    if (desiredMovieId != null) {
                        for (int i = 0; i < movieCombo.getItemCount(); i++) {
                            if (movieCombo.getItemAt(i).movieId == desiredMovieId) {
                                movieCombo.setSelectedIndex(i);
                                break;
                            }
                        }
                    }
                } finally {
                    updatingCombos = false;
                }

                loadShowtimesForCurrentSelection(targetScreeningId);
            }
        }.execute();
    }

    private void loadShowtimesForCurrentSelection(Long targetScreeningId) {
        statusLoadSeq.incrementAndGet();

        ShowtimeOption prevShowtime = (ShowtimeOption) showtimeCombo.getSelectedItem();
        final Long preservedScreeningId = targetScreeningId != null
                ? targetScreeningId
                : (prevShowtime != null && !prevShowtime.emptyPlaceholder ? prevShowtime.screeningId : null);

        updatingCombos = true;
        try {
            showtimeCombo.removeAllItems();
            showtimeCombo.addItem(ShowtimeOption.empty());
            showtimeCombo.setEnabled(false);
        } finally {
            updatingCombos = false;
        }

        MovieFilterOption selectedMovie = (MovieFilterOption) movieCombo.getSelectedItem();
        if (selectedMovie == null) {
            setNoShowtimesState("등록된 영화가 없습니다.");
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearStatus();
            return;
        }

        final long reqSeq = filterLoadSeq.incrementAndGet();
        final LocalDate queryDate = selectedDate;
        final long queryMovieId = selectedMovie.movieId;
        final String queryMovieTitle = selectedMovie.title;

        setNoShowtimesState(queryMovieTitle + " · " + queryDate + " · 회차 목록을 불러오는 중입니다...");

        new SwingWorker<ScreeningResult, Void>() {
            @Override
            protected ScreeningResult doInBackground() {
                return adminClient.listScreenings(token, queryDate);
            }

            @Override
            protected void done() {
                if (reqSeq != filterLoadSeq.get()) {
                    return;
                }

                ScreeningResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (!result.success()) {
                    handleScreeningListError(result.errorCode());
                    return;
                }

                List<ShowtimeOption> matched = new ArrayList<>();
                for (ScreeningCard card : result.cards()) {
                    if (card.movieId() == queryMovieId) {
                        matched.add(new ShowtimeOption(card));
                    }
                }

                updatingCombos = true;
                try {
                    showtimeCombo.removeAllItems();
                    if (matched.isEmpty()) {
                        showtimeCombo.addItem(ShowtimeOption.empty());
                        showtimeCombo.setEnabled(false);
                    } else {
                        for (ShowtimeOption opt : matched) {
                            showtimeCombo.addItem(opt);
                        }
                        showtimeCombo.setEnabled(true);
                        if (preservedScreeningId != null) {
                            for (int i = 0; i < showtimeCombo.getItemCount(); i++) {
                                if (showtimeCombo.getItemAt(i).screeningId == preservedScreeningId) {
                                    showtimeCombo.setSelectedIndex(i);
                                    break;
                                }
                            }
                        }
                    }
                } finally {
                    updatingCombos = false;
                }

                if (matched.isEmpty()) {
                    statusLoadSeq.incrementAndGet();
                    setNoShowtimesState(
                            queryMovieTitle + " · " + queryDate + " · 해당 날짜에 표시할 회차가 없습니다."
                    );
                } else {
                    refreshStatusDisplay();
                }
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

        tabBar.add(createTabButton("영화 관리", "ADMIN_HOME", false));
        tabBar.add(createTabButton("상영 편성", "ADMIN_SCHEDULE", false));
        tabBar.add(createTabButton("예매 현황", "ADMIN_STATUS", true));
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
            tab.addActionListener(e -> loadMoviesAndShowtimes());
        }
        return tab;
    }

    private JScrollPane createScrollableBody() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        // 1. 상단 '← 상영 시간표로 돌아가기' 링크
        JPanel backRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        backRow.setOpaque(false);
        backRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel backLink = new JLabel("<html><u>← 상영 시간표로 돌아가기</u></html>");
        backLink.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        backLink.setForeground(UI.COLOR_TEXT_SUB);
        backLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        backLink.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                onSelectTab.accept("ADMIN_SCHEDULE");
            }
        });
        backRow.add(backLink);

        body.add(backRow);
        body.add(Box.createVerticalStrut(12));

        // 2. 상단 필터 카드 (영화 / 관람일 / 회차)
        JPanel filterCard = createFilterCard();
        filterCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(filterCard);
        body.add(Box.createVerticalStrut(16));

        // 3. 하단 회차별 예매 현황 + 좌석 배치도 카드
        JPanel statusCard = createStatusDetailCard();
        statusCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(statusCard);

        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    private JPanel createFilterCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new GridBagLayout());

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;

        // 1) 영화 콤보박스
        gbc.gridx = 0;
        gbc.weightx = 0.36;
        gbc.insets = new Insets(0, 0, 0, 12);
        movieCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        movieCombo.setBackground(Color.WHITE);
        movieCombo.setPreferredSize(new Dimension(140, 36));
        movieCombo.addActionListener(e -> {
            if (!updatingCombos) {
                loadShowtimesForCurrentSelection(null);
            }
        });
        card.add(wrapLabeledControl("영화", movieCombo), gbc);

        // 2) 관람일 텍스트필드
        gbc.gridx = 1;
        gbc.weightx = 0.32;
        gbc.insets = new Insets(0, 0, 0, 12);
        dateField.setText(selectedDate.toString());
        dateField.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        dateField.putClientProperty("FlatLaf.style", "arc: 8");
        dateField.setPreferredSize(new Dimension(130, 36));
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
                if (!updatingCombos) {
                    applyDateInput(false);
                }
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                if (!updatingCombos) {
                    applyDateInput(false);
                }
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                if (!updatingCombos) {
                    applyDateInput(false);
                }
            }
        });
        card.add(wrapLabeledControl("관람일", dateField), gbc);

        // 3) 회차 콤보박스
        gbc.gridx = 2;
        gbc.weightx = 0.32;
        gbc.insets = new Insets(0, 0, 0, 0);
        showtimeCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        showtimeCombo.setBackground(Color.WHITE);
        showtimeCombo.setPreferredSize(new Dimension(130, 36));
        showtimeCombo.addActionListener(e -> {
            if (!updatingCombos) {
                refreshStatusDisplay();
            }
        });
        card.add(wrapLabeledControl("회차", showtimeCombo), gbc);

        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
        return card;
    }

    private void applyDateInput(boolean showAlertOnInvalid) {
        String raw = dateField.getText().strip();
        try {
            LocalDate parsed = LocalDate.parse(raw);
            if (!parsed.equals(selectedDate)) {
                selectedDate = parsed;
                loadShowtimesForCurrentSelection(null);
            }
        } catch (DateTimeParseException ex) {
            if (showAlertOnInvalid) {
                JOptionPane.showMessageDialog(
                        this,
                        "관람일은 YYYY-MM-DD 형식으로 입력해 주세요. (예: 2026-12-13)",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                updatingCombos = true;
                try {
                    dateField.setText(selectedDate.toString());
                } finally {
                    updatingCombos = false;
                }
            }
        }
    }

    private JPanel createStatusDetailCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        // 1. 제목 및 선택 회차 서브텍스트
        JLabel sectionTitle = new JLabel("회차별 예매 현황");
        sectionTitle.setFont(new Font(UI.FONT, Font.BOLD, 17));
        sectionTitle.setForeground(UI.COLOR_TEXT_MAIN);
        sectionTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(sectionTitle);
        card.add(Box.createVerticalStrut(4));

        showtimeSubtitleLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        showtimeSubtitleLabel.setForeground(UI.COLOR_TEXT_SUB);
        showtimeSubtitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(showtimeSubtitleLabel);
        card.add(Box.createVerticalStrut(14));

        // 2. 상단 요약 카드 3개 (확정 예매 인원 / 좌석 수 / 잔여 좌석)
        JPanel topStatRow = new JPanel(new GridLayout(1, 3, 12, 0));
        topStatRow.setOpaque(false);
        topStatRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        topStatRow.add(createMetricBox("확정 예매 인원", confirmedCountValue));
        topStatRow.add(createMetricBox("좌석 수", totalSeatsValue));
        topStatRow.add(createMetricBox("잔여 좌석", remainingSeatsValue));
        topStatRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
        card.add(topStatRow);
        card.add(Box.createVerticalStrut(10));

        // 3. 권종별 인원 카드 4개 (일반 / 청소년 / 경로 / 우대)
        JPanel ticketTypeRow = new JPanel(new GridLayout(1, 4, 12, 0));
        ticketTypeRow.setOpaque(false);
        ticketTypeRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        ticketTypeRow.add(createMetricBox("일반", adultCountValue));
        ticketTypeRow.add(createMetricBox("청소년", youthCountValue));
        ticketTypeRow.add(createMetricBox("경로", seniorCountValue));
        ticketTypeRow.add(createMetricBox("우대", specialCountValue));
        ticketTypeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 72));
        card.add(ticketTypeRow);
        card.add(Box.createVerticalStrut(22));

        // 4. 중앙 좌석 배치도 영역 (스크린 + A1~F8 + 범례)
        JPanel seatCenterWrapper = new JPanel(new GridBagLayout());
        seatCenterWrapper.setOpaque(false);
        seatCenterWrapper.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel seatInner = new JPanel();
        seatInner.setLayout(new BoxLayout(seatInner, BoxLayout.Y_AXIS));
        seatInner.setOpaque(false);

        // 스크린 바
        JPanel screenBar = new JPanel(new BorderLayout());
        screenBar.setBackground(UI.COLOR_READONLY_BG);
        screenBar.putClientProperty("FlatLaf.style", "arc: 6");
        screenBar.setPreferredSize(new Dimension(380, 26));
        screenBar.setMaximumSize(new Dimension(380, 26));
        screenBar.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel screenText = new JLabel("스크린", SwingConstants.CENTER);
        screenText.setFont(new Font(UI.FONT, Font.BOLD, 11));
        screenText.setForeground(UI.COLOR_TEXT_SUB);
        screenBar.add(screenText, BorderLayout.CENTER);

        seatInner.add(screenBar);
        seatInner.add(Box.createVerticalStrut(14));

        // 좌석 6행 x 8열 그리드 컨테이너
        seatGridPanel.setLayout(new BoxLayout(seatGridPanel, BoxLayout.Y_AXIS));
        seatGridPanel.setOpaque(false);
        seatGridPanel.setAlignmentX(Component.CENTER_ALIGNMENT);
        seatInner.add(seatGridPanel);
        seatInner.add(Box.createVerticalStrut(16));

        // 하단 범례 (선택 가능 / 예매 확정 / 임시 확보)
        JPanel legendRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 0));
        legendRow.setOpaque(false);
        legendRow.setAlignmentX(Component.CENTER_ALIGNMENT);

        legendRow.add(createLegendItem(SeatState.AVAILABLE, new JLabel("선택 가능")));
        legendRow.add(createLegendItem(SeatState.BOOKED, new JLabel("예매 확정")));
        legendRow.add(createLegendItem(SeatState.DEMO_HELD, demoLegendLabel));

        seatInner.add(legendRow);
        seatCenterWrapper.add(seatInner);

        card.add(seatCenterWrapper);
        return card;
    }

    private JPanel createMetricBox(String labelText, JLabel valueLabel) {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UI.COLOR_READONLY_BG);
        box.putClientProperty("FlatLaf.style", "arc: 10");
        box.setBorder(new EmptyBorder(12, 16, 12, 16));

        JLabel title = new JLabel(labelText);
        title.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        title.setForeground(UI.COLOR_TEXT_SUB);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        valueLabel.setFont(new Font(UI.FONT, Font.BOLD, 18));
        valueLabel.setForeground(UI.COLOR_TEXT_MAIN);
        valueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        box.add(title);
        box.add(Box.createVerticalStrut(6));
        box.add(valueLabel);
        return box;
    }

    private JPanel createLegendItem(SeatState state, JLabel textLabel) {
        JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        item.setOpaque(false);

        SeatTileComponent swatch = new SeatTileComponent("", state, 14, 14, 4);
        textLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        textLabel.setForeground(UI.COLOR_TEXT_SUB);

        item.add(swatch);
        item.add(textLabel);
        return item;
    }

    private void setNoShowtimesState(String subtitleMessage) {
        showtimeSubtitleLabel.setText(subtitleMessage);
        confirmedCountValue.setText("-");
        totalSeatsValue.setText("-");
        remainingSeatsValue.setText("-");
        adultCountValue.setText("-");
        youthCountValue.setText("-");
        seniorCountValue.setText("-");
        specialCountValue.setText("-");
        demoLegendLabel.setText("임시 확보 (-)");
        clearSeatGrid();
    }

    private void clearSeatGrid() {
        seatGridPanel.removeAll();
        seatGridPanel.revalidate();
        seatGridPanel.repaint();
    }

    private void refreshStatusDisplay() {
        ShowtimeOption current = (ShowtimeOption) showtimeCombo.getSelectedItem();
        if (current == null || current.emptyPlaceholder) {
            MovieFilterOption selectedMovie = (MovieFilterOption) movieCombo.getSelectedItem();
            String movieName = selectedMovie != null ? selectedMovie.title : "선택된 영화 없음";
            setNoShowtimesState(movieName + " · " + selectedDate + " · 해당 날짜에 표시할 회차가 없습니다.");
            return;
        }

        String token = adminTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearStatus();
            return;
        }

        final long reqSeq = statusLoadSeq.incrementAndGet();
        final long targetScreeningId = current.screeningId;

        setNoShowtimesState(
                current.movieTitle + " · " + current.date + " · " + current.timeRangeText + " · " + current.auditorium + " (조회 중...)"
        );

        new SwingWorker<ScreeningStatusResult, Void>() {
            @Override
            protected ScreeningStatusResult doInBackground() {
                return adminClient.getScreeningBookingStatus(token, targetScreeningId);
            }

            @Override
            protected void done() {
                if (reqSeq != statusLoadSeq.get()) {
                    return;
                }

                // 명세서: 완료 시에도 여전히 같은 회차가 선택되어 있는지 확인
                ShowtimeOption stillSelected = (ShowtimeOption) showtimeCombo.getSelectedItem();
                if (stillSelected == null || stillSelected.emptyPlaceholder || stillSelected.screeningId != targetScreeningId) {
                    return;
                }

                ScreeningStatusResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = ScreeningStatusResult.failure(AdminErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = ScreeningStatusResult.failure(AdminErrorCode.SERVER_ERROR);
                }

                if (!result.success()) {
                    // 오류 시 이전 회차의 좌석을 표시하지 않고 초기화 후 오류 안내
                    setNoShowtimesState("회차 예매 현황을 불러오지 못했습니다.");
                    handleStatusError(result.errorCode());
                    return;
                }

                applyStatusToUI(result.status());
            }
        }.execute();
    }

    private void applyStatusToUI(Status status) {
    	String endText = status.end().toLocalDate().isAfter(status.start().toLocalDate())
                ? status.end().toLocalDate() + " " + status.end().toLocalTime().format(TIME_FMT)
                : status.end().toLocalTime().format(TIME_FMT);

        showtimeSubtitleLabel.setText(
                status.title() + " · " + status.start().toLocalDate() + " · "
                        + status.start().toLocalTime().format(TIME_FMT) + " ~ " + endText
                        + " · " + status.hall()
        );

        AudienceCounts confirmed = status.confirmed();
        confirmedCountValue.setText(confirmed.total() + "명");
        totalSeatsValue.setText(status.totalSeats() + "석");
        remainingSeatsValue.setText(status.remaining() + "석");

        adultCountValue.setText(confirmed.general() + "명");
        youthCountValue.setText(confirmed.youth() + "명");
        seniorCountValue.setText(confirmed.senior() + "명");
        specialCountValue.setText(confirmed.preferential() + "명");

        Set<String> bookedSeats = new HashSet<>();
        Set<String> heldSeats = new HashSet<>();
        for (SeatInfo seat : status.seats()) {
            if (seat.status() == SeatStatus.CONFIRMED) {
                bookedSeats.add(seat.seatName());
            } else if (seat.status() == SeatStatus.HELD) {
                heldSeats.add(seat.seatName());
            }
        }

        demoLegendLabel.setText("임시 확보 (" + heldSeats.size() + "석)");
        rebuildSeatGrid(bookedSeats, heldSeats);
    }

    private void handleMovieListError(AdminErrorCode errorCode) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 접근할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        setNoShowtimesState("영화 목록을 불러오지 못했습니다.");
        JOptionPane.showMessageDialog(this, "영화 목록을 불러오지 못했습니다. 상단 '예매 현황' 탭을 눌러 다시 시도해 주세요.", "조회 오류", JOptionPane.WARNING_MESSAGE);
    }
    
    private void handleScreeningListError(AdminErrorCode errorCode) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 접근할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        setNoShowtimesState("회차 목록을 불러오지 못했습니다.");
        JOptionPane.showMessageDialog(this, "선택한 날짜의 회차 목록을 불러오지 못했습니다. 날짜를 다시 확인하거나 탭을 눌러 재조회해 주세요.", "조회 오류", JOptionPane.WARNING_MESSAGE);
    }

    private void handleStatusError(AdminErrorCode errorCode) {
        if (errorCode == AdminErrorCode.SESSION_EXPIRED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 로그인 세션이 만료되었습니다. 다시 로그인해 주세요.", "세션 만료", JOptionPane.WARNING_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.ACCESS_DENIED) {
            clearStatus();
            JOptionPane.showMessageDialog(this, "관리자 권한이 없어 접근할 수 없습니다.", "접근 불가", JOptionPane.ERROR_MESSAGE);
            onSessionInvalid.run();
            return;
        }
        if (errorCode == AdminErrorCode.SCREENING_NOT_FOUND) {
            JOptionPane.showMessageDialog(this, "선택한 회차가 편성에서 제외되었거나 존재하지 않습니다. 해당 날짜의 회차 목록을 다시 불러옵니다.", "회차 없음", JOptionPane.WARNING_MESSAGE);
            loadShowtimesForCurrentSelection(null);
            return;
        }
        String msg = switch (errorCode != null ? errorCode : AdminErrorCode.SERVER_ERROR) {
            case INVALID_INPUT -> "올바르지 않은 회차 번호입니다.";
            case NETWORK_ERROR -> "서버와 연결할 수 없습니다. 네트워크 상태를 확인한 뒤 회차를 다시 선택해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답 대기 시간이 초과되었습니다. 회차를 다시 선택해 재조회해 주세요.";
            default -> "회차별 예매 현황을 불러오지 못했습니다. 회차를 다시 선택해 재조회해 주세요.";
        };
        JOptionPane.showMessageDialog(this, msg, "조회 오류", JOptionPane.WARNING_MESSAGE);
    }

    private void rebuildSeatGrid(Set<String> bookedSeats, Set<String> demoHeldSeats) {
        seatGridPanel.removeAll();

        for (int r = 0; r < ROW_LABELS.length; r++) {
            char rowChar = ROW_LABELS[r];

            JPanel rowPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 3));
            rowPanel.setOpaque(false);

            JLabel rowLabel = new JLabel(String.valueOf(rowChar), SwingConstants.CENTER);
            rowLabel.setFont(new Font(UI.FONT, Font.BOLD, 11));
            rowLabel.setForeground(UI.COLOR_TEXT_SUB);
            rowLabel.setPreferredSize(new Dimension(18, 28));
            rowPanel.add(rowLabel);

            for (int c = 1; c <= COLS_PER_ROW; c++) {
                String seatCode = rowChar + String.valueOf(c);
                SeatState state;
                if (bookedSeats.contains(seatCode)) {
                    state = SeatState.BOOKED;
                } else if (demoHeldSeats.contains(seatCode)) {
                    state = SeatState.DEMO_HELD;
                } else {
                    state = SeatState.AVAILABLE;
                }
                rowPanel.add(new SeatTileComponent(seatCode, state, 40, 28, 6));
            }

            seatGridPanel.add(rowPanel);
        }

        seatGridPanel.revalidate();
        seatGridPanel.repaint();
    }

    /** 선택 가능 / 예매 확정 / 대각선 빗금 임시 확보 좌석을 렌더링하는 커스텀 타일 */
    private static final class SeatTileComponent extends JPanel {
        private final String label;
        private final SeatState state;
        private final int arc;

        SeatTileComponent(String label, SeatState state, int width, int height, int arc) {
            this.label = label;
            this.state = state;
            this.arc = arc;
            setOpaque(false);
            setPreferredSize(new Dimension(width, height));
            setMinimumSize(new Dimension(width, height));
            setMaximumSize(new Dimension(width, height));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();

            Color bg;
            Color border;
            Color textFg;

            switch (state) {
                case BOOKED -> {
                    bg = UI.COLOR_RED_BTN;
                    border = UI.COLOR_RED_BTN;
                    textFg = Color.WHITE;
                }
                case DEMO_HELD -> {
                    bg = UI.COLOR_SEAT_DEMO_BG;
                    border = UI.COLOR_BORDER;
                    textFg = UI.COLOR_TEXT_SUB;
                }
                default -> {
                    bg = Color.WHITE;
                    border = UI.COLOR_BORDER;
                    textFg = UI.COLOR_TEXT_MAIN;
                }
            }

            g2.setColor(bg);
            g2.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);

            if (state == SeatState.DEMO_HELD) {
                Graphics2D stripeG = (Graphics2D) g2.create();
                stripeG.clipRect(1, 1, w - 2, h - 2);
                stripeG.setColor(UI.COLOR_SEAT_DEMO_STRIPE);
                stripeG.setStroke(new BasicStroke(1.3f));
                for (int x = -h; x < w + h; x += 7) {
                    stripeG.drawLine(x, h, x + h, 0);
                }
                stripeG.dispose();
            }

            g2.setColor(border);
            g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);

            if (label != null && !label.isEmpty()) {
                g2.setFont(new Font(UI.FONT, Font.BOLD, 10));
                g2.setColor(textFg);
                int textW = g2.getFontMetrics().stringWidth(label);
                int textH = g2.getFontMetrics().getAscent();
                g2.drawString(label, (w - textW) / 2, (h + textH) / 2 - 2);
            }

            g2.dispose();
        }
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
}