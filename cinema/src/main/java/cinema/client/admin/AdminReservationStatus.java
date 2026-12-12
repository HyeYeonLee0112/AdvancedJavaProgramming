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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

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
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import cinema.client.UI;

public final class AdminReservationStatus extends JPanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final char[] ROW_LABELS = { 'A', 'B', 'C', 'D', 'E', 'F' };
    private static final int COLS_PER_ROW = 8;
    private static final int TOTAL_SEATS = ROW_LABELS.length * COLS_PER_ROW; // 48석

    // 백엔드 소켓 API 연동 전까지 임시 목업 데이터를 사용하기 위한 전환 플래그
    private static final boolean USE_MOCK_DATA = true;

    /** 좌석 상태 구분 */
    public enum SeatState {
        AVAILABLE, // 선택 가능
        BOOKED,    // 예매 확정
        DEMO_HELD  // 시연 점유
    }

    /** 추후 백엔드 좌석 상태 조회 API 응답 1건과 매핑할 전용 DTO */
    public static final class SeatStatusApiDto {
        public String seatCode;
        public SeatState state;

        public SeatStatusApiDto(String seatCode, SeatState state) {
            this.seatCode = seatCode;
            this.state = state;
        }
    }

    /** 추후 백엔드 회차별 예매 현황 API 응답 전체와 매핑할 전용 DTO */
    public static final class ShowtimeStatusApiPayload {
        public long showtimeId;
        public long movieId;
        public String movieTitle;
        public String movieStatusLabel;
        public LocalDate screeningDate;
        public LocalDateTime startsAt;
        public LocalDateTime endsAt;
        public String auditoriumName;
        public int totalSeats;
        public int adultCount;
        public int youthCount;
        public int seniorCount;
        public int specialCount;
        public List<SeatStatusApiDto> seats;

        public ShowtimeStatusApiPayload(
                long showtimeId,
                long movieId,
                String movieTitle,
                String movieStatusLabel,
                LocalDate screeningDate,
                LocalDateTime startsAt,
                LocalDateTime endsAt,
                String auditoriumName,
                int totalSeats,
                int adultCount,
                int youthCount,
                int seniorCount,
                int specialCount,
                List<SeatStatusApiDto> seats
        ) {
            this.showtimeId = showtimeId;
            this.movieId = movieId;
            this.movieTitle = movieTitle;
            this.movieStatusLabel = movieStatusLabel;
            this.screeningDate = screeningDate;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
            this.auditoriumName = auditoriumName;
            this.totalSeats = totalSeats;
            this.adultCount = adultCount;
            this.youthCount = youthCount;
            this.seniorCount = seniorCount;
            this.specialCount = specialCount;
            this.seats = seats;
        }
    }

    private static final class MovieFilterOption {
        final long movieId;
        final String title;
        final String statusLabel;

        MovieFilterOption(long movieId, String title, String statusLabel) {
            this.movieId = movieId;
            this.title = title;
            this.statusLabel = statusLabel;
        }

        @Override
        public String toString() {
            return title + " · " + statusLabel;
        }
    }

    private static final class ShowtimeOption {
        final long showtimeId;
        final long movieId;
        final String movieTitle;
        final LocalDate date;
        final LocalTime startTime;
        final int runtimeMinutes;
        final String auditorium;
        final int adultCount;
        final int youthCount;
        final int seniorCount;
        final int specialCount;
        final Set<String> bookedSeats;
        final Set<String> demoHeldSeats;

        ShowtimeOption(
                long showtimeId,
                long movieId,
                String movieTitle,
                LocalDate date,
                LocalTime startTime,
                int runtimeMinutes,
                String auditorium,
                int adultCount,
                int youthCount,
                int seniorCount,
                int specialCount,
                Set<String> bookedSeats,
                Set<String> demoHeldSeats
        ) {
            this.showtimeId = showtimeId;
            this.movieId = movieId;
            this.movieTitle = movieTitle;
            this.date = date;
            this.startTime = startTime;
            this.runtimeMinutes = runtimeMinutes;
            this.auditorium = auditorium;
            this.adultCount = adultCount;
            this.youthCount = youthCount;
            this.seniorCount = seniorCount;
            this.specialCount = specialCount;
            this.bookedSeats = bookedSeats;
            this.demoHeldSeats = demoHeldSeats;
        }

        int getConfirmedCount() {
            return adultCount + youthCount + seniorCount + specialCount;
        }

        int getRemainingSeats() {
            return Math.max(0, TOTAL_SEATS - bookedSeats.size() - demoHeldSeats.size());
        }

        String formatEndTimeText() {
            LocalDateTime startDt = LocalDateTime.of(date, startTime);
            LocalDateTime endDt = startDt.plusMinutes(runtimeMinutes);
            boolean nextDay = !endDt.toLocalDate().equals(date);
            return nextDay
                    ? endDt.toLocalDate() + " " + endDt.toLocalTime().format(TIME_FMT)
                    : endDt.toLocalTime().format(TIME_FMT);
        }

        @Override
        public String toString() {
            return startTime.format(TIME_FMT) + " · " + auditorium;
        }
    }

    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;

    private final List<MovieFilterOption> movieOptions = new ArrayList<>();
    private final List<ShowtimeOption> allShowtimes = new ArrayList<>();

    private LocalDate selectedDate = LocalDate.of(2026, 12, 13);
    private boolean updatingCombos = false;

    // 상단 필터 컴포넌트
    private final JComboBox<MovieFilterOption> movieCombo = new JComboBox<>();
    private final JTextField dateField = new JTextField(10);
    private final JComboBox<ShowtimeOption> showtimeCombo = new JComboBox<>();

    // 하단 예매 현황 카드 컴포넌트
    private final JLabel showtimeSubtitleLabel = new JLabel();
    private final JLabel confirmedCountValue = new JLabel("0명");
    private final JLabel totalSeatsValue = new JLabel("48석");
    private final JLabel remainingSeatsValue = new JLabel("48석");
    private final JLabel adultCountValue = new JLabel("0명");
    private final JLabel youthCountValue = new JLabel("0명");
    private final JLabel seniorCountValue = new JLabel("0명");
    private final JLabel specialCountValue = new JLabel("0명");

    private final JPanel seatGridPanel = new JPanel();
    private final JLabel demoLegendLabel = new JLabel("시연 점유 (0석)");

    public AdminReservationStatus(Consumer<String> onSelectTab, Runnable onAdminLogout) {
        super(new BorderLayout(0, 14));
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        if (USE_MOCK_DATA) {
            initDummyData();
        } else {
            loadInitialFiltersFromApi();
        }

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createScrollableBody(), BorderLayout.CENTER);

        rebuildShowtimeCombo();
    }

    private void initDummyData() {
        movieOptions.add(new MovieFilterOption(1L, "듄", "상영 중"));
        movieOptions.add(new MovieFilterOption(2L, "극장판 치이카와: 인어 섬의 비밀", "상영 중"));
        movieOptions.add(new MovieFilterOption(3L, "폴2: 데드포인트", "상영 중"));
        movieOptions.add(new MovieFilterOption(4L, "최종면접", "상영 중"));
        movieOptions.add(new MovieFilterOption(5L, "라라랜드", "상영 중"));

        for (MovieFilterOption opt : movieOptions) {
            movieCombo.addItem(opt);
        }

        LocalDate baseDate = LocalDate.of(2026, 12, 13);
        Set<String> demo8 = new HashSet<>(Arrays.asList("A1", "A2", "B4", "C1", "C8", "D3", "E5", "F7"));

        // 1) 듄 11:00 · 1관 (시안 사진과 동일한 데이터)
        allShowtimes.add(new ShowtimeOption(
                101L, 1L, "듄", baseDate, LocalTime.of(11, 0), 155, "1관",
                0, 0, 0, 0,
                Collections.emptySet(), demo8
        ));
        // 듄 16:30 · 1관 (예매 확정 샘플 포함)
        allShowtimes.add(new ShowtimeOption(
                102L, 1L, "듄", baseDate, LocalTime.of(16, 30), 155, "1관",
                3, 1, 1, 0,
                new HashSet<>(Arrays.asList("C4", "C5", "D4", "D5", "E4")),
                new HashSet<>(Arrays.asList("A1", "B2", "F8"))
        ));
        // 2) 극장판 치이카와 11:00 · 2관
        allShowtimes.add(new ShowtimeOption(
                103L, 2L, "극장판 치이카와: 인어 섬의 비밀", baseDate, LocalTime.of(11, 0), 99, "2관",
                2, 2, 0, 0,
                new HashSet<>(Arrays.asList("B4", "B5", "C4", "C5")),
                new HashSet<>(Arrays.asList("A1", "A8", "F1", "F8"))
        ));
        // 3) 폴2: 데드포인트 15:30 · 1관
        allShowtimes.add(new ShowtimeOption(
                104L, 3L, "폴2: 데드포인트", baseDate, LocalTime.of(15, 30), 98, "1관",
                1, 0, 0, 1,
                new HashSet<>(Arrays.asList("D3", "D4")),
                demo8
        ));
        // 4) 최종면접 19:00 · 1관
        allShowtimes.add(new ShowtimeOption(
                105L, 4L, "최종면접", baseDate, LocalTime.of(19, 0), 107, "1관",
                4, 0, 1, 0,
                new HashSet<>(Arrays.asList("C3", "C4", "C5", "C6", "D6")),
                new HashSet<>(Arrays.asList("A2", "E5"))
        ));
        // 5) 라라랜드 19:00 · 2관 & 23:30 · 2관
        allShowtimes.add(new ShowtimeOption(
                106L, 5L, "라라랜드", baseDate, LocalTime.of(19, 0), 128, "2관",
                2, 1, 0, 0,
                new HashSet<>(Arrays.asList("D4", "D5", "E4")),
                demo8
        ));
        allShowtimes.add(new ShowtimeOption(
                107L, 5L, "라라랜드", baseDate, LocalTime.of(23, 30), 128, "2관",
                2, 0, 0, 0,
                new HashSet<>(Arrays.asList("E3", "E4")),
                new HashSet<>(Arrays.asList("A1", "A2", "B4", "F7"))
        ));
    }

    /** 추후 백엔드 영화/회차 필터 초기화 API 연결 진입점 */
    private void loadInitialFiltersFromApi() {
        // TODO: SwingWorker에서 adminClient.listMovies(adminToken) 호출 후 movieCombo 구성
    }

    /** 추후 백엔드 특정 회차의 예매/좌석 현황 조회 API 연결 진입점 */
    private ShowtimeStatusApiPayload loadShowtimeStatusFromApi(long showtimeId) {
        // TODO: SwingWorker에서 adminClient.getShowtimeReservationStatus(adminToken, showtimeId) 호출
        return null;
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
                rebuildShowtimeCombo();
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
                rebuildShowtimeCombo();
            }
        } catch (DateTimeParseException ex) {
            if (showAlertOnInvalid) {
                JOptionPane.showMessageDialog(
                        this,
                        "관람일은 YYYY-MM-DD 형식으로 입력해 주세요. (예: 2026-12-13)",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                dateField.setText(selectedDate.toString());
            }
        }
    }

    private void rebuildShowtimeCombo() {
        updatingCombos = true;
        try {
            showtimeCombo.removeAllItems();
            MovieFilterOption selectedMovie = (MovieFilterOption) movieCombo.getSelectedItem();
            if (selectedMovie != null) {
                for (ShowtimeOption st : allShowtimes) {
                    if (st.movieId == selectedMovie.movieId && st.date.equals(selectedDate)) {
                        showtimeCombo.addItem(st);
                    }
                }
            }
        } finally {
            updatingCombos = false;
        }
        refreshStatusDisplay();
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

        // 하단 범례 (선택 가능 / 예매 확정 / 시연 점유)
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

    private void refreshStatusDisplay() {
        ShowtimeOption current = (ShowtimeOption) showtimeCombo.getSelectedItem();
        MovieFilterOption selectedMovie = (MovieFilterOption) movieCombo.getSelectedItem();

        if (current == null) {
            String movieName = selectedMovie != null ? selectedMovie.title : "선택된 영화 없음";
            showtimeSubtitleLabel.setText(movieName + " · " + selectedDate + " · 등록된 회차가 없습니다.");
            confirmedCountValue.setText("0명");
            totalSeatsValue.setText(TOTAL_SEATS + "석");
            remainingSeatsValue.setText(TOTAL_SEATS + "석");
            adultCountValue.setText("0명");
            youthCountValue.setText("0명");
            seniorCountValue.setText("0명");
            specialCountValue.setText("0명");
            demoLegendLabel.setText("시연 점유 (0석)");
            rebuildSeatGrid(Collections.emptySet(), Collections.emptySet());
            return;
        }

        if (!USE_MOCK_DATA) {
            loadShowtimeStatusFromApi(current.showtimeId);
        }

        showtimeSubtitleLabel.setText(
                current.movieTitle + " · " + current.date + " · "
                        + current.startTime.format(TIME_FMT) + " ~ " + current.formatEndTimeText()
                        + " · " + current.auditorium
        );

        confirmedCountValue.setText(current.getConfirmedCount() + "명");
        totalSeatsValue.setText(TOTAL_SEATS + "석");
        remainingSeatsValue.setText(current.getRemainingSeats() + "석");

        adultCountValue.setText(current.adultCount + "명");
        youthCountValue.setText(current.youthCount + "명");
        seniorCountValue.setText(current.seniorCount + "명");
        specialCountValue.setText(current.specialCount + "명");

        demoLegendLabel.setText("시연 점유 (" + current.demoHeldSeats.size() + "석)");
        rebuildSeatGrid(current.bookedSeats, current.demoHeldSeats);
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

    /** 선택 가능 / 예매 확정 / 대각선 빗금 시연 점유 좌석을 렌더링하는 커스텀 타일 */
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