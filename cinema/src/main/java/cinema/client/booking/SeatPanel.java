package cinema.client.booking;

import cinema.client.UI;
import cinema.client.transport.BookingClient;
import cinema.client.transport.MovieClient;
import cinema.client.transport.SeatSubscription;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.ShowtimeSummary;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.net.URL;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

// 현재 회차의 좌석 변경만 화면에 반영하며 인원과 선택 가능한 좌석을 유지함
public class SeatPanel extends JPanel implements SeatSubscription.View {
    private static final int MAX_PEOPLE = 6;
    private static final int BASE_PRICE = 12000;
    private static final char[] ROWS = {'A', 'B', 'C', 'D', 'E', 'F'};
    private static final int COLS = 8;
    

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    // 다음 단계(내용 확인)로 전달할 결과 데이터
    public record SeatSelectionResult(
            MovieSummary movie,
            ShowtimeSummary showtime,
            int adultCount,
            int youthCount,
            int seniorCount,
            int preferentialCount,
            List<String> selectedSeats,
            List<Long> seatIds,
            int totalPrice,
            int discountAmount,
            String discountDescription,
            Long holdId,
            LocalDateTime holdExpiresAt,
            UUID attemptId
    ) {
        public SeatSelectionResult withHold(
                int quotedTotalPrice,
                int quotedDiscountAmount,
                String quotedDiscountDescription,
                long holdId,
                LocalDateTime holdExpiresAt,
                UUID attemptId
        ) {
            return new SeatSelectionResult(
                    movie, showtime, adultCount, youthCount, seniorCount, preferentialCount,
                    selectedSeats, seatIds,
                    quotedTotalPrice, quotedDiscountAmount, quotedDiscountDescription,
                    holdId, holdExpiresAt, attemptId
            );
        }
        
        public SeatSelectionResult withQuote(
                int quotedTotalPrice,
                int quotedDiscountAmount,
                String quotedDiscountDescription
        ) {
            return new SeatSelectionResult(
                    movie, showtime, adultCount, youthCount, seniorCount, preferentialCount,
                    selectedSeats, seatIds,
                    quotedTotalPrice, quotedDiscountAmount, quotedDiscountDescription,
                    holdId, holdExpiresAt, attemptId
            );
        }
    }

    private final MovieClient movieClient;
    private final Consumer<SeatSelectionResult> onConfirmSelection;
    private final Runnable onBackToShowtimes;

    private MovieSummary currentMovie;
    private ShowtimeSummary currentShowtime;

    // 인원 상태 (일반, 청소년, 경로, 우대)
    private int adultCount = 0;
    private int youthCount = 0;
    private int seniorCount = 0;
    private int preferentialCount = 0;

    // 좌석 상태
    private final Set<String> occupiedSeats = new HashSet<>();
    private final Map<String, Long> seatIdByCode = new HashMap<>();
    private final Map<Long, String> seatCodeById = new HashMap<>();
    private SeatSubscription subscription;
    private final List<String> selectedSeats = new ArrayList<>();
    private final Map<String, JToggleButton> seatButtonMap = new HashMap<>();

    // 좌측 인원 UI
    private final JLabel totalPeopleBadge = new JLabel("총 0명");
    private JButton adultMinusBtn, adultPlusBtn;
    private JButton youthMinusBtn, youthPlusBtn;
    private JButton seniorMinusBtn, seniorPlusBtn;
    private JButton prefMinusBtn, prefPlusBtn;
    private JLabel adultCountLabel, youthCountLabel, seniorCountLabel, prefCountLabel;

    // 중앙 좌석 UI
    private final JLabel seatLimitWarningLabel = new JLabel("");
    private final JLabel seatCountBadge = new JLabel("0 / 0석 선택");

    // 우측 선택 내역 UI
    private final JLabel sidePosterLabel = new JLabel();
    private final JLabel sideTitleLabel = new JLabel("영화 미선택");
    private final JLabel sideDateLabel = new JLabel("-");
    private final JLabel sideTimeHallLabel = new JLabel("-");
    private final JLabel sidePeopleTitleLabel = new JLabel("인원 0명");
    private final JLabel sidePeopleDetailLabel = new JLabel("인원을 선택해 주세요.");
    private final JLabel sideSeatsLabel = new JLabel("좌석  미선택");
    private final JLabel sidePriceValueLabel = new JLabel("0원");
    private final JLabel sideDiscountLabel = new JLabel(" ");
    private final JButton confirmButton = new JButton("내용 확인");

    public SeatPanel(
            MovieClient movieClient,
            Consumer<SeatSelectionResult> onConfirmSelection,
            Runnable onBackToShowtimes
    ) {
        this.movieClient = movieClient;
        this.onConfirmSelection = onConfirmSelection;
        this.onBackToShowtimes = onBackToShowtimes;

        createPanel();
        updateAllStates();
        // 카드 전환과 뒤로 가기 모두 실제 표시 여부에 맞춰 구독을 열고 닫음
        addHierarchyListener(this::handleVisibility);
    }

    // 회차 선택 화면에서 호출하며 첫 조회가 성공해야 좌석 화면으로 이동하도록 결과를 반환함
    public boolean loadShowtime(MovieSummary movie, ShowtimeSummary showtime) {
        stopSubscription();
        boolean missingShowtime = showtime == null;
        if (missingShowtime) {
            currentShowtime = null;
            return false;
        }
        this.currentMovie = movie;
        this.currentShowtime = showtime;

        // 인원 및 선택 좌석 초기화
        adultCount = 0;
        youthCount = 0;
        seniorCount = 0;
        preferentialCount = 0;
        selectedSeats.clear();
        seatLimitWarningLabel.setText("");

        // 우측 영화/회차 기본 정보 반영
        boolean hasMovie = movie != null;
        if (hasMovie) {
            sideTitleLabel.setText(movie.title());
            setScaledPoster(sidePosterLabel, movie.posterRef(), 64, 92);
        } else {
            sideTitleLabel.setText(showtime.title());
            sidePosterLabel.setIcon(null);
        }

        sideDateLabel.setText(showtime.startsAt().toLocalDate().format(DATE_FORMAT));
        sideTimeHallLabel.setText(
                showtime.startsAt().format(TIME_FORMAT) + "  /  " + showtime.auditoriumName()
        );
        boolean initialLoadFailed = !loadSeatMap(showtime.showtimeId());
        if (initialLoadFailed) {
            currentShowtime = null;
            boolean canReturnToShowtimes = onBackToShowtimes != null;
            if (canReturnToShowtimes) {
                onBackToShowtimes.run();
            }
            return false;
        }

        restartSubscription();
        return true;
    }

    // 화면 표시 상태가 바뀔 때만 구독을 교체함
    private void handleVisibility(java.awt.event.HierarchyEvent event) {
        long mask = java.awt.event.HierarchyEvent.SHOWING_CHANGED;
        boolean changed = (event.getChangeFlags() & mask) != 0;
        if (changed) {
            restartSubscription();
        }
    }

    // 화면을 떠나거나 영화가 바뀌면 이전 연결을 닫음
    private void stopSubscription() {
        SeatSubscription previous = subscription;
        subscription = null;
        boolean hasPreviousSubscription = previous != null;
        if (hasPreviousSubscription) {
            previous.close();
        }
    }

    // 현재 좌석 화면이 실제로 보일 때만 연결함
    private void restartSubscription() {
        stopSubscription();
        boolean hiddenOrMissing = !isShowing() || currentShowtime == null;
        if (hiddenOrMissing) {
            return;
        }
        subscription = new SeatSubscription(currentShowtime.showtimeId(), movieClient, this);
        subscription.start();
    }

    // 화면을 나갔다가 같은 회차에 돌아온 경우도 구독 객체로 구분함
    @Override
    public void receive(SeatSubscription source, SeatMapResult result) {
        boolean outdated = source != subscription || !isShowing();
        if (outdated) {
            return;
        }
        boolean refreshFailed = !result.success();
        if (refreshFailed) {
            stopSubscription();
            JOptionPane.showMessageDialog(this, toSeatMapErrorMessage(result.errorCode()));
            boolean canReturnToShowtimes = onBackToShowtimes != null;
            if (canReturnToShowtimes) {
                onBackToShowtimes.run();
            }
            return;
        }
        applySeatMap(result);
    }

    // 첫 진입과 결제 충돌 복귀 시 기존 조회 방식으로 좌석표를 읽음
    private boolean loadSeatMap(long showtimeId) {
        SeatMapResult result = movieClient.getSeatMap(showtimeId);
        boolean loadFailed = !result.success();
        if (loadFailed) {
            JOptionPane.showMessageDialog(
                    this,
                    toSeatMapErrorMessage(result.errorCode()),
                    "좌석 조회 실패",
                    JOptionPane.WARNING_MESSAGE
            );
            return false;
        }

        applySeatMap(result);
        return true;
    }

    // 최신 좌석표에서 여전히 선택 가능한 좌석만 남기고 인원 수는 유지함
    private void applySeatMap(SeatMapResult result) {
        occupiedSeats.clear();
        seatIdByCode.clear();
        seatCodeById.clear();
        for (SeatInfo seat : result.seats()) {
            seatIdByCode.put(seat.seatName(), seat.seatId());
            seatCodeById.put(seat.seatId(), seat.seatName());
            boolean occupied = !seat.available();
            if (occupied) {
                occupiedSeats.add(seat.seatName());
            }
        }

        // 점유되었거나 배치에서 사라진 좌석만 선택 목록에서 제외함
        List<String> removed = new ArrayList<>();
        for (String code : selectedSeats) {
            boolean missing = !seatIdByCode.containsKey(code);
            boolean unavailable = missing || occupiedSeats.contains(code);
            if (unavailable) {
                removed.add(code);
            }
        }
        selectedSeats.removeAll(removed);
        for (Map.Entry<String, JToggleButton> entry : seatButtonMap.entrySet()) {
            String code = entry.getKey();
            JToggleButton button = entry.getValue();
            boolean busy = occupiedSeats.contains(code) || !seatIdByCode.containsKey(code);
            boolean selected = selectedSeats.contains(code);
            button.setEnabled(!busy);
            button.setSelected(selected);
            styleSeatButton(button, busy, selected);
        }
        updateAllStates();
        boolean selectionChanged = !removed.isEmpty();
        if (selectionChanged) {
            seatLimitWarningLabel.setText(String.join(", ", removed)
                    + " 좌석을 선택할 수 없어 해제했습니다.");
        }
    }

    private String toSeatMapErrorMessage(SeatMapErrorCode errorCode) {
        if (errorCode == null) {
            return "좌석 정보를 불러오지 못했습니다.";
        }
        return switch (errorCode) {
            case SHOWTIME_CLOSED -> "이미 상영이 시작되어 좌석을 선택할 수 없는 회차입니다.";
            case SHOWTIME_NOT_FOUND -> "선택한 상영 회차 정보를 찾을 수 없습니다.";
            case INVALID_INPUT -> "잘못된 회차 요청입니다.";
            case NETWORK_ERROR -> "서버와 연결할 수 없습니다. 네트워크 상태를 확인해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.";
            case SERVER_ERROR -> "서버 오류로 좌석 정보를 불러오지 못했습니다.";
        };
    }

    // =====================================================
    // 전체 레이아웃 구성
    // =====================================================

    private void createPanel() {
        setLayout(new BorderLayout(0, 16));
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        add(createHeaderBar(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);

        body.add(createPeopleArea(), BorderLayout.WEST);
        body.add(createSeatMapArea(), BorderLayout.CENTER);
        body.add(createSelectionArea(), BorderLayout.EAST);

        add(body, BorderLayout.CENTER);
    }

    // =====================================================
    // 1. 상단 헤더 (타이틀 + 서브타이틀 + 4단계 표시기)
    // =====================================================

    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel title = new JLabel("인원과 좌석 선택");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subtitle = new JLabel("인원을 고른 뒤 같은 수의 좌석을 선택하세요.");
        subtitle.setFont(UI.FONT_BODY);
        subtitle.setForeground(UI.COLOR_TEXT_SUB);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(4));
        titleBox.add(subtitle);

        header.add(titleBox, BorderLayout.WEST);
        header.add(createStepIndicator(), BorderLayout.EAST);

        return header;
    }

    private JPanel createStepIndicator() {
        JPanel stepPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        stepPanel.setOpaque(false);

        String[] steps = {"회차 선택", "인원·좌석", "내용 확인", "결제"};

        for (int i = 0; i < steps.length; i++) {
            JLabel stepLabel = new JLabel(steps[i]);
            if (i == 1) {
                stepLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
                stepLabel.setForeground(UI.COLOR_RED_BTN);
                stepLabel.setOpaque(true);
                stepLabel.setBackground(UI.COLOR_SELECTED_BTN);
                stepLabel.setBorder(new EmptyBorder(4, 10, 4, 10));
            } else {
                stepLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
                stepLabel.setForeground(UI.COLOR_TEXT_SUB);
            }
            stepPanel.add(stepLabel);

            if (i < steps.length - 1) {
                JLabel arrow = new JLabel(">");
                arrow.setFont(new Font(UI.FONT, Font.PLAIN, 12));
                arrow.setForeground(UI.COLOR_TEXT_SUB);
                stepPanel.add(arrow);
            }
        }

        return stepPanel;
    }

    // =====================================================
    // 2. 좌측 영역: 관람 인원 선택
    // =====================================================

    private JPanel createPeopleArea() {
    	JPanel panel = UI.createCardPanel(18, 16, 18, 16);
    	panel.setLayout(new BorderLayout());
    	panel.setPreferredSize(new Dimension(205, 0));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);

        JLabel title = new JLabel("관람 인원");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        totalPeopleBadge.setFont(new Font(UI.FONT, Font.BOLD, 12));
        totalPeopleBadge.setForeground(UI.COLOR_RED_BTN);
        totalPeopleBadge.setOpaque(true);
        totalPeopleBadge.setBackground(UI.COLOR_SELECTED_BTN);
        totalPeopleBadge.setBorder(new EmptyBorder(4, 10, 4, 10));
        totalPeopleBadge.setAlignmentX(Component.LEFT_ALIGNMENT);

        adultCountLabel = createCountLabel();
        youthCountLabel = createCountLabel();
        seniorCountLabel = createCountLabel();
        prefCountLabel = createCountLabel();

        adultMinusBtn = createStepperButton("-");
        adultPlusBtn = createStepperButton("+");
        youthMinusBtn = createStepperButton("-");
        youthPlusBtn = createStepperButton("+");
        seniorMinusBtn = createStepperButton("-");
        seniorPlusBtn = createStepperButton("+");
        prefMinusBtn = createStepperButton("-");
        prefPlusBtn = createStepperButton("+");

        adultMinusBtn.addActionListener(e -> changeCount("ADULT", -1));
        adultPlusBtn.addActionListener(e -> changeCount("ADULT", 1));
        youthMinusBtn.addActionListener(e -> changeCount("YOUTH", -1));
        youthPlusBtn.addActionListener(e -> changeCount("YOUTH", 1));
        seniorMinusBtn.addActionListener(e -> changeCount("SENIOR", -1));
        seniorPlusBtn.addActionListener(e -> changeCount("SENIOR", 1));
        prefMinusBtn.addActionListener(e -> changeCount("PREF", -1));
        prefPlusBtn.addActionListener(e -> changeCount("PREF", 1));

        top.add(title);
        top.add(Box.createVerticalStrut(10));
        top.add(totalPeopleBadge);
        top.add(Box.createVerticalStrut(20));

        top.add(createPeopleRow("일반", adultMinusBtn, adultCountLabel, adultPlusBtn));
        top.add(Box.createVerticalStrut(12));
        top.add(createPeopleRow("청소년", youthMinusBtn, youthCountLabel, youthPlusBtn));
        top.add(Box.createVerticalStrut(12));
        top.add(createPeopleRow("경로", seniorMinusBtn, seniorCountLabel, seniorPlusBtn));
        top.add(Box.createVerticalStrut(12));
        top.add(createPeopleRow("우대", prefMinusBtn, prefCountLabel, prefPlusBtn));

        // 하단 안내 문구
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setOpaque(false);

        JLabel maxNote = new JLabel("한 번에 최대 6명");
        maxNote.setFont(new Font(UI.FONT, Font.BOLD, 12));
        maxNote.setForeground(UI.COLOR_TEXT_MAIN);
        maxNote.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel priceNote = new JLabel("기본요금 1인 12,000원");
        priceNote.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        priceNote.setForeground(UI.COLOR_TEXT_SUB);
        priceNote.setAlignmentX(Component.LEFT_ALIGNMENT);

        bottom.add(maxNote);
        bottom.add(Box.createVerticalStrut(4));
        bottom.add(priceNote);

        panel.add(top, BorderLayout.NORTH);
        panel.add(bottom, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel createPeopleRow(String labelText, JButton minusBtn, JLabel countLabel, JButton plusBtn) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));

        JLabel label = new JLabel(labelText);
        label.setFont(new Font(UI.FONT, Font.BOLD, 13));
        label.setForeground(UI.COLOR_TEXT_MAIN);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        controls.setOpaque(false);
        controls.add(minusBtn);
        controls.add(countLabel);
        controls.add(plusBtn);

        row.add(label, BorderLayout.WEST);
        row.add(controls, BorderLayout.EAST);

        return row;
    }

    private JButton createStepperButton(String symbol) {
        JButton btn = new JButton(symbol);
        btn.setFont(new Font(UI.FONT, Font.BOLD, 13));
        btn.setPreferredSize(new Dimension(28, 28));
        btn.setMargin(new Insets(0, 0, 0, 0));
        btn.setFocusPainted(false);
        btn.setBackground(Color.WHITE);
        btn.setForeground(UI.COLOR_TEXT_MAIN);
        btn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private JLabel createCountLabel() {
        JLabel label = new JLabel("0", SwingConstants.CENTER);
        label.setFont(new Font(UI.FONT, Font.BOLD, 13));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        label.setPreferredSize(new Dimension(22, 28));
        return label;
    }

    private void changeCount(String type, int delta) {
        int currentTotal = getTotalPeople();
        if (delta > 0 && currentTotal >= MAX_PEOPLE) {
            return;
        }
        if (delta < 0 && currentTotal <= selectedSeats.size()) {
            return;
        }

        switch (type) {
            case "ADULT" -> adultCount = Math.max(0, adultCount + delta);
            case "YOUTH" -> youthCount = Math.max(0, youthCount + delta);
            case "SENIOR" -> seniorCount = Math.max(0, seniorCount + delta);
            case "PREF" -> preferentialCount = Math.max(0, preferentialCount + delta);
        }

        seatLimitWarningLabel.setText("");
        updateAllStates();
    }

    // =====================================================
    // 3. 중앙 영역: 좌석 배치도 (GridLayout + JToggleButton)
    // =====================================================

    private JPanel createSeatMapArea() {
        JPanel darkCard = new JPanel(new BorderLayout(0, 16)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UI.COLOR_NAV_BG);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.dispose();
            }
        };
        darkCard.setOpaque(false);
        darkCard.setBorder(new EmptyBorder(18, 22, 18, 22));

        // 상단 바: 좌석 배치 타이틀 + 초과 선택 경고 + 선택 좌석 수 배지
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setOpaque(false);

        JLabel title = new JLabel("좌석 배치");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(Color.WHITE);

        JPanel rightStatus = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightStatus.setOpaque(false);

        seatLimitWarningLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        seatLimitWarningLabel.setForeground(UI.COLOR_SELECTED_SEAT);

        seatCountBadge.setFont(new Font(UI.FONT, Font.BOLD, 12));
        seatCountBadge.setForeground(Color.WHITE);
        seatCountBadge.setOpaque(true);
        seatCountBadge.setBackground(UI.COLOR_SCREEN_BAR_BG);
        seatCountBadge.setBorder(new EmptyBorder(5, 12, 5, 12));

        rightStatus.add(seatLimitWarningLabel);
        rightStatus.add(seatCountBadge);

        topBar.add(title, BorderLayout.WEST);
        topBar.add(rightStatus, BorderLayout.EAST);

        // 중앙: 단색 스크린 + 통로가 포함된 좌석 그리드
        JPanel centerStage = new JPanel();
        centerStage.setLayout(new BoxLayout(centerStage, BoxLayout.Y_AXIS));
        centerStage.setOpaque(false);

        JPanel screenBar = new JPanel(new GridBagLayout());
        screenBar.setBackground(UI.COLOR_SCREEN_BAR_BG);
        screenBar.setBorder(new LineBorder(new Color(70, 84, 108), 1, true));
        screenBar.setMaximumSize(new Dimension(460, 28));
        screenBar.setPreferredSize(new Dimension(460, 28));
        screenBar.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel screenText = new JLabel("스크린");
        screenText.setFont(new Font(UI.FONT, Font.BOLD, 12));
        screenText.setForeground(new Color(200, 208, 220));
        screenBar.add(screenText);

        // GridLayout으로 행(A~F) 구성, 각 행 내부에 좌측 4열 + 통로 간격 + 우측 4열 배치
        JPanel rowsContainer = new JPanel(new GridLayout(ROWS.length, 1, 0, 10));
        rowsContainer.setOpaque(false);
        rowsContainer.setMaximumSize(new Dimension(520, 270));
        rowsContainer.setAlignmentX(Component.CENTER_ALIGNMENT);

        seatButtonMap.clear();

        for (char rowChar : ROWS) {
            JPanel rowPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
            rowPanel.setOpaque(false);

            JLabel rowLabel = new JLabel(String.valueOf(rowChar), SwingConstants.CENTER);
            rowLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
            rowLabel.setForeground(UI.COLOR_TEXT_SUB);
            rowLabel.setPreferredSize(new Dimension(24, 34));
            rowPanel.add(rowLabel);
            rowPanel.add(Box.createHorizontalStrut(8));

            // 왼쪽 블록 (1 ~ 4열)
            JPanel leftBlock = new JPanel(new GridLayout(1, 4, 8, 0));
            leftBlock.setOpaque(false);
            for (int col = 1; col <= 4; col++) {
                String code = rowChar + String.valueOf(col);
                JToggleButton seatBtn = createSeatToggleButton(code);
                seatButtonMap.put(code, seatBtn);
                leftBlock.add(seatBtn);
            }

            // 오른쪽 블록 (5 ~ 8열)
            JPanel rightBlock = new JPanel(new GridLayout(1, 4, 8, 0));
            rightBlock.setOpaque(false);
            for (int col = 5; col <= COLS; col++) {
                String code = rowChar + String.valueOf(col);
                JToggleButton seatBtn = createSeatToggleButton(code);
                seatButtonMap.put(code, seatBtn);
                rightBlock.add(seatBtn);
            }

            rowPanel.add(leftBlock);
            rowPanel.add(Box.createHorizontalStrut(26)); // 가운데 통로
            rowPanel.add(rightBlock);

            rowsContainer.add(rowPanel);
        }

        centerStage.add(Box.createVerticalStrut(4));
        centerStage.add(screenBar);
        centerStage.add(Box.createVerticalStrut(28));
        centerStage.add(rowsContainer);

        // 하단 범례
        JPanel legendPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 18, 0));
        legendPanel.setOpaque(false);
        legendPanel.add(createLegendItem(Color.WHITE, "선택 가능", Color.WHITE));
        legendPanel.add(createLegendItem(UI.COLOR_SELECTED_SEAT, "선택한 좌석", UI.COLOR_SELECTED_SEAT));
        legendPanel.add(createLegendItem(UI.COLOR_OCCUPIED_SEAT, "예매된 좌석", UI.COLOR_TEXT_SUB));

        darkCard.add(topBar, BorderLayout.NORTH);
        darkCard.add(centerStage, BorderLayout.CENTER);
        darkCard.add(legendPanel, BorderLayout.SOUTH);

        return darkCard;
    }

    private JToggleButton createSeatToggleButton(String seatCode) {
        JToggleButton btn = new JToggleButton(seatCode) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };

        btn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        btn.setPreferredSize(new Dimension(44, 34));
        btn.setMargin(new Insets(0, 0, 0, 0));
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        btn.setOpaque(false);
        btn.setBorder(null);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        styleSeatButton(btn, false, false);

        btn.addActionListener(e -> {
            if (occupiedSeats.contains(seatCode)) {
                btn.setSelected(false);
                return;
            }

            if (btn.isSelected()) {
                int totalPeople = getTotalPeople();
                if (totalPeople == 0) {
                    btn.setSelected(false);
                    seatLimitWarningLabel.setText("먼저 관람 인원을 선택해 주세요.");
                    return;
                }
                if (selectedSeats.size() >= totalPeople) {
                    btn.setSelected(false);
                    seatLimitWarningLabel.setText("선택한 인원(" + totalPeople + "명)을 초과하여 좌석을 선택할 수 없습니다.");
                    return;
                }
                selectedSeats.add(seatCode);
                seatLimitWarningLabel.setText("");
                styleSeatButton(btn, false, true);
            } else {
                selectedSeats.remove(seatCode);
                seatLimitWarningLabel.setText("");
                styleSeatButton(btn, false, false);
            }

            updateAllStates();
        });

        return btn;
    }

    private void styleSeatButton(JToggleButton btn, boolean occupied, boolean selected) {
        if (occupied) {
            btn.setBackground(UI.COLOR_OCCUPIED_SEAT);
            btn.setForeground(UI.COLOR_OCCUPIED_SEAT_FG);
        } else if (selected) {
            btn.setBackground(UI.COLOR_SELECTED_SEAT);
            btn.setForeground(UI.COLOR_TEXT_MAIN);
        } else {
            btn.setBackground(Color.WHITE);
            btn.setForeground(UI.COLOR_TEXT_MAIN);
        }
        btn.repaint();
    }

    private JPanel createLegendItem(Color dotColor, String text, Color textColor) {
        JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        item.setOpaque(false);

        JPanel dot = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(dotColor);
                g2.fillOval(0, 0, 10, 10);
                g2.dispose();
            }
        };
        dot.setOpaque(false);
        dot.setPreferredSize(new Dimension(10, 10));

        JLabel label = new JLabel(text);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(textColor);

        item.add(dot);
        item.add(label);
        return item;
    }

    // =====================================================
    // 4. 우측 영역: 선택 내역 & 예상 결제 금액
    // =====================================================

    private JPanel createSelectionArea() {
    	JPanel panel = UI.createCardPanel(18, 16, 16, 16);
    	panel.setLayout(new BorderLayout(0, 14));
    	panel.setPreferredSize(new Dimension(235, 0));

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);

        JLabel title = new JLabel("선택 내역");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 영화 포스터 + 제목/상영일시
        JPanel movieRow = new JPanel(new BorderLayout(12, 0));
        movieRow.setOpaque(false);
        movieRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        movieRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));

        sidePosterLabel.setPreferredSize(new Dimension(64, 92));
        sidePosterLabel.setMinimumSize(new Dimension(64, 92));
        sidePosterLabel.setHorizontalAlignment(SwingConstants.CENTER);
        sidePosterLabel.setOpaque(true);
        sidePosterLabel.setBackground(UI.COLOR_DISABLED_BTN);

        JPanel movieMeta = new JPanel();
        movieMeta.setLayout(new BoxLayout(movieMeta, BoxLayout.Y_AXIS));
        movieMeta.setOpaque(false);

        sideTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 15));
        sideTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        sideTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        sideDateLabel.setFont(UI.FONT_BODY);
        sideDateLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideDateLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        sideTimeHallLabel.setFont(UI.FONT_BODY);
        sideTimeHallLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideTimeHallLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieMeta.add(sideTitleLabel);
        movieMeta.add(Box.createVerticalStrut(6));
        movieMeta.add(sideDateLabel);
        movieMeta.add(Box.createVerticalStrut(4));
        movieMeta.add(sideTimeHallLabel);

        movieRow.add(sidePosterLabel, BorderLayout.WEST);
        movieRow.add(movieMeta, BorderLayout.CENTER);

        // 인원 내역
        sidePeopleTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        sidePeopleTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        sidePeopleTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        sidePeopleDetailLabel.setFont(UI.FONT_BODY);
        sidePeopleDetailLabel.setForeground(UI.COLOR_TEXT_SUB);
        sidePeopleDetailLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 선택 좌석
        sideSeatsLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        sideSeatsLabel.setForeground(UI.COLOR_TEXT_MAIN);
        sideSeatsLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        content.add(title);
        content.add(Box.createVerticalStrut(16));
        content.add(movieRow);
        content.add(Box.createVerticalStrut(20));
        content.add(sidePeopleTitleLabel);
        content.add(Box.createVerticalStrut(4));
        content.add(sidePeopleDetailLabel);
        content.add(Box.createVerticalStrut(14));
        content.add(sideSeatsLabel);

        // 하단 결제 금액 + 버튼 2개
        JPanel bottomBox = new JPanel();
        bottomBox.setLayout(new BoxLayout(bottomBox, BoxLayout.Y_AXIS));
        bottomBox.setOpaque(false);

        JPanel priceBox = new JPanel(new BorderLayout());
        priceBox.setBackground(UI.COLOR_SELECTED_BTN);
        priceBox.setBorder(new EmptyBorder(12, 14, 12, 14));
        priceBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        priceBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));

        JLabel priceTitle = new JLabel("예상 결제 금액");
        priceTitle.setFont(new Font(UI.FONT, Font.BOLD, 12));
        priceTitle.setForeground(UI.COLOR_TEXT_MAIN);

        sidePriceValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 18));
        sidePriceValueLabel.setForeground(UI.COLOR_RED_BTN);
        sidePriceValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        priceBox.add(priceTitle, BorderLayout.WEST);
        priceBox.add(sidePriceValueLabel, BorderLayout.EAST);

        sideDiscountLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        sideDiscountLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideDiscountLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        confirmButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        confirmButton.setBackground(UI.COLOR_DISABLED_BTN);
        confirmButton.setForeground(UI.COLOR_TEXT_SUB);
        confirmButton.setFocusPainted(false);
        confirmButton.setBorderPainted(false);
        confirmButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        confirmButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        confirmButton.setPreferredSize(new Dimension(200, 42));
        confirmButton.setEnabled(false);
        confirmButton.addActionListener(e -> {
            if (onConfirmSelection != null) {
                SeatSelectionResult result = buildResult();
                if (result != null) {
                    onConfirmSelection.accept(result);
                }
            }
        });

        JButton backButton = new JButton("회차 변경");
        backButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        backButton.setBackground(Color.WHITE);
        backButton.setForeground(UI.COLOR_TEXT_MAIN);
        backButton.setFocusPainted(false);
        backButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        backButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        backButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        backButton.setPreferredSize(new Dimension(200, 40));
        backButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        backButton.addActionListener(e -> {
            if (onBackToShowtimes != null) {
                onBackToShowtimes.run();
            }
        });

        bottomBox.add(priceBox);
        bottomBox.add(Box.createVerticalStrut(6));
        bottomBox.add(sideDiscountLabel);
        bottomBox.add(Box.createVerticalStrut(14));
        bottomBox.add(confirmButton);
        bottomBox.add(Box.createVerticalStrut(8));
        bottomBox.add(backButton);

        panel.add(content, BorderLayout.CENTER);
        panel.add(bottomBox, BorderLayout.SOUTH);

        return panel;
    }

//    private void requestSeatHoldAndProceed() {
//        if (currentShowtime == null || selectedSeats.isEmpty()) {
//            return;
//        }
//
//        String token = (sessionTokenSupplier != null) ? sessionTokenSupplier.get() : null;
//        if (token == null || token.isBlank()) {
//            if (onLoginRequired != null) {
//                onLoginRequired.accept(this::requestSeatHoldAndProceed);
//            }
//            return;
//        }
//
//        List<String> sortedSeats = new ArrayList<>(selectedSeats);
//        sortedSeats.sort(Comparator.naturalOrder());
//
//        List<Long> seatIds = new ArrayList<>();
//        for (String code : sortedSeats) {
//            Long id = seatIdByCode.get(code);
//            if (id == null) {
//                JOptionPane.showMessageDialog(this, "좌석 식별 정보를 찾을 수 없습니다: " + code);
//                return;
//            }
//            seatIds.add(id);
//        }
//
//        if (currentAttemptId == null) {
//            currentAttemptId = UUID.randomUUID();
//        }
//
//        AudienceCounts audience = new AudienceCounts(adultCount, youthCount, seniorCount, preferentialCount);
//        SeatHoldRequest request = new SeatHoldRequest(
//                token,
//                currentAttemptId,
//                currentShowtime.showtimeId(),
//                audience,
//                seatIds
//        );
//
//        confirmButton.setEnabled(false);
//        SeatHoldResult holdResult = bookingClient.holdSeats(request);
//        updateAllStates();
//
//        if (!holdResult.success()) {
//            JOptionPane.showMessageDialog(
//                    this,
//                    toSeatHoldErrorMessage(holdResult),
//                    "좌석 확보 실패",
//                    JOptionPane.WARNING_MESSAGE
//            );
//            if (holdResult.errorCode() == SeatHoldErrorCode.SEAT_CONFLICT) {
//                selectedSeats.clear();
//                loadSeatMap(currentShowtime.showtimeId());
//                updateAllStates();
//            } else if (holdResult.errorCode() == SeatHoldErrorCode.HOLD_EXPIRED) {
//                currentAttemptId = UUID.randomUUID();
//            }
//            return;
//        }
//
//        this.activeHoldId = holdResult.holdId();
//        if (onConfirmSelection != null) {
//            onConfirmSelection.accept(buildResult(sortedSeats, seatIds, holdResult));
//        }
//    }
//
//    /**
//     * BookingConfirmPanel에서 '좌석 수정'으로 돌아오거나 로그아웃 시 기존 임시 확보 해제
//     */
//    public void releaseActiveHoldAndReload() {
//        releaseActiveHoldIfNeeded();
//        if (currentShowtime != null) {
//            selectedSeats.clear();
//            loadSeatMap(currentShowtime.showtimeId());
//            updateAllStates();
//        }
//    }
//
//    public void clearActiveHoldState() {
//        this.activeHoldId = null;
//        this.currentAttemptId = UUID.randomUUID();
//    }
//
//    private void releaseActiveHoldIfNeeded() {
//        if (activeHoldId == null) {
//            return;
//        }
//        String token = (sessionTokenSupplier != null) ? sessionTokenSupplier.get() : null;
//        if (token != null && !token.isBlank()) {
//            bookingClient.releaseSeatHold(new ReleaseSeatHoldRequest(token, activeHoldId));
//        }
//        activeHoldId = null;
//        currentAttemptId = UUID.randomUUID();
//    }

    private String toSeatHoldErrorMessage(SeatHoldResult result) {
        SeatHoldErrorCode code = result.errorCode();
        if (code == null) {
            return "좌석을 임시 확보하지 못했습니다.";
        }
        if (code == SeatHoldErrorCode.SEAT_CONFLICT && !result.conflictSeatIds().isEmpty()) {
            List<String> conflictNames = result.conflictSeatIds().stream()
                    .map(id -> seatCodeById.getOrDefault(id, "#" + id))
                    .toList();
            return "이미 다른 사용자가 선택했거나 예매된 좌석이 포함되어 있습니다.\n충돌 좌석: " + String.join(", ", conflictNames);
        }
        return switch (code) {
            case SESSION_EXPIRED -> "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.";
            case SHOWTIME_NOT_FOUND -> "선택한 상영 회차를 찾을 수 없습니다.";
            case SHOWTIME_CLOSED -> "이미 상영이 시작되어 예매할 수 없는 회차입니다.";
            case SEAT_CONFLICT -> "선택한 좌석 중 이미 점유된 좌석이 있습니다. 좌석을 다시 선택해 주세요.";
            case HOLD_EXPIRED -> "좌석 임시 확보 시간이 만료되었습니다. 다시 시도해 주세요.";
            case INVALID_INPUT -> "선택한 인원과 좌석 정보가 올바르지 않습니다.";
            case NETWORK_ERROR -> "서버와 연결할 수 없습니다. 네트워크 상태를 확인해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.";
            case SERVER_ERROR -> "서버 오류로 좌석을 확보하지 못했습니다.";
        };
    }

    // =====================================================
    // 상태 동기화 및 요금 계산
    // =====================================================

    private int getTotalPeople() {
        return adultCount + youthCount + seniorCount + preferentialCount;
    }

    private void updateAllStates() {
        int totalPeople = getTotalPeople();
        int selectedCount = selectedSeats.size();

        // 1. 인원 수 라벨 및 배지
        totalPeopleBadge.setText("총 " + totalPeople + "명");
        adultCountLabel.setText(String.valueOf(adultCount));
        youthCountLabel.setText(String.valueOf(youthCount));
        seniorCountLabel.setText(String.valueOf(seniorCount));
        prefCountLabel.setText(String.valueOf(preferentialCount));

        // 2. [-], [+] 버튼 활성/비활성 (요청사항: 비활성 버튼으로 제어)
        boolean canAddMore = totalPeople < MAX_PEOPLE;
        adultPlusBtn.setEnabled(canAddMore);
        youthPlusBtn.setEnabled(canAddMore);
        seniorPlusBtn.setEnabled(canAddMore);
        prefPlusBtn.setEnabled(canAddMore);

        boolean canReduce = totalPeople > selectedCount;
        adultMinusBtn.setEnabled(adultCount > 0 && canReduce);
        youthMinusBtn.setEnabled(youthCount > 0 && canReduce);
        seniorMinusBtn.setEnabled(seniorCount > 0 && canReduce);
        prefMinusBtn.setEnabled(preferentialCount > 0 && canReduce);

        // 3. 중앙 좌석 수 배지
        seatCountBadge.setText(selectedCount + " / " + totalPeople + "석 선택");

        // 4. 우측 인원 상세 요약
        sidePeopleTitleLabel.setText("인원 " + totalPeople + "명");
        List<String> parts = new ArrayList<>();
        if (adultCount > 0) parts.add("일반 " + adultCount + "명");
        if (youthCount > 0) parts.add("청소년 " + youthCount + "명");
        if (seniorCount > 0) parts.add("경로 " + seniorCount + "명");
        if (preferentialCount > 0) parts.add("우대 " + preferentialCount + "명");

        sidePeopleDetailLabel.setText(parts.isEmpty() ? "인원을 선택해 주세요." : String.join("  /  ", parts));

        // 5. 우측 좌석 목록
        if (selectedSeats.isEmpty()) {
            sideSeatsLabel.setText("좌석  미선택");
            sideSeatsLabel.setForeground(UI.COLOR_TEXT_SUB);
        } else {
            List<String> sorted = new ArrayList<>(selectedSeats);
            sorted.sort(Comparator.naturalOrder());
            sideSeatsLabel.setText("좌석  " + String.join(", ", sorted));
            sideSeatsLabel.setForeground(UI.COLOR_TEXT_MAIN);
        }

        // 6. 예상 결제 금액 & 할인 계산
        PriceSummary priceInfo = calculatePrice();
        sidePriceValueLabel.setText(String.format("%,d원", priceInfo.finalPrice));
        sideDiscountLabel.setText(priceInfo.discountNote.isEmpty() ? " " : priceInfo.discountNote);

        // 7. 내용 확인 버튼 활성화 여부 (인원 >= 1 && 인원 == 선택 좌석 수)
        boolean readyToConfirm = totalPeople >= 1 && totalPeople == selectedCount;
        confirmButton.setEnabled(readyToConfirm);
        if (readyToConfirm) {
            confirmButton.setBackground(UI.COLOR_RED_BTN);
            confirmButton.setForeground(Color.WHITE);
            confirmButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else {
            confirmButton.setBackground(UI.COLOR_DISABLED_BTN);
            confirmButton.setForeground(UI.COLOR_TEXT_SUB);
        }
    }

    private record PriceSummary(int finalPrice, int discountAmount, String discountNote) {}

    private PriceSummary calculatePrice() {
        int totalPeople = getTotalPeople();
        if (totalPeople == 0) {
            return new PriceSummary(0, 0, "");
        }

        int rawTotal = totalPeople * BASE_PRICE;

        // 유형별 기본 할인 (청소년 -2,000원, 경로 -4,000원, 우대 -6,000원)
        int typeDiscount = (youthCount * 2000) + (seniorCount * 4000) + (preferentialCount * 6000);

        // 시간대 할인 (조조 06~10시 미만 또는 심야 23시 이후 10% 추가 할인)
        int timeDiscount = 0;
        String timeTag = "";
        if (currentShowtime != null) {
            int hour = currentShowtime.startsAt().getHour();
            if (hour >= 6 && hour < 10) {
                timeDiscount = (int) ((rawTotal - typeDiscount) * 0.1);
                timeTag = "조조 할인";
            } else if (hour >= 23 || hour < 6) {
                timeDiscount = (int) ((rawTotal - typeDiscount) * 0.1);
                timeTag = "심야 할인";
            }
        }

        int totalDiscount = typeDiscount + timeDiscount;
        int finalPrice = Math.max(0, rawTotal - totalDiscount);

        String note = "";
        if (totalDiscount > 0) {
            String prefix = !timeTag.isEmpty() ? timeTag : "대상 할인";
            note = String.format("%s %,d원 적용", prefix, totalDiscount);
        }

        return new PriceSummary(finalPrice, totalDiscount, note);
    }

    private SeatSelectionResult buildResult() {
        PriceSummary priceInfo = calculatePrice();
        List<String> sortedSeats = new ArrayList<>(selectedSeats);
        sortedSeats.sort(Comparator.naturalOrder());

        List<Long> seatIds = new ArrayList<>();
        for (String code : sortedSeats) {
            Long id = seatIdByCode.get(code);
            if (id == null) {
                JOptionPane.showMessageDialog(this, "좌석 식별 정보를 찾을 수 없습니다: " + code);
                return null;
            }
            seatIds.add(id);
        }

        return new SeatSelectionResult(
                currentMovie,
                currentShowtime,
                adultCount,
                youthCount,
                seniorCount,
                preferentialCount,
                sortedSeats,
                seatIds,
                priceInfo.finalPrice,
                priceInfo.discountAmount,
                priceInfo.discountNote,
                null,
                null,
                null
        );
    }

    public String getSeatCodeById(long seatId) {
        return seatCodeById.getOrDefault(seatId, "#" + seatId);
    }

    public void reloadCurrentShowtimeSeats() {
        if (currentShowtime != null) {
            selectedSeats.clear();
            loadSeatMap(currentShowtime.showtimeId());
            updateAllStates();
        }
    }
    
    public void reloadCurrentShowtimeSeatsAndDeselect(List<Long> conflictSeatIds) {
        if (currentShowtime == null) {
            return;
        }
        Set<String> conflictCodes = new HashSet<>();
        if (conflictSeatIds != null) {
            for (Long id : conflictSeatIds) {
                String code = seatCodeById.get(id);
                if (code != null) {
                    conflictCodes.add(code);
                }
            }
        }

        List<String> preservedSeats = new ArrayList<>();
        for (String code : selectedSeats) {
            if (!conflictCodes.contains(code)) {
                preservedSeats.add(code);
            }
        }

        selectedSeats.clear();
        if (!loadSeatMap(currentShowtime.showtimeId())) {
            return;
        }

        for (String code : preservedSeats) {
            JToggleButton btn = seatButtonMap.get(code);
            if (btn != null && btn.isEnabled() && !occupiedSeats.contains(code)) {
                btn.setSelected(true);
                selectedSeats.add(code);
                styleSeatButton(btn, false, true);
            }
        }
        updateAllStates();
    }

    private void setScaledPoster(JLabel target, String posterRef, int w, int h) {
        if (posterRef == null || posterRef.isBlank()) {
            target.setIcon(null);
            return;
        }
        URL url = getClass().getResource(posterRef);
        if (url == null) {
            target.setIcon(null);
            return;
        }
        ImageIcon original = new ImageIcon(url);
        Image scaled = original.getImage().getScaledInstance(w, h, Image.SCALE_SMOOTH);
        target.setIcon(new ImageIcon(scaled));
    }

}
