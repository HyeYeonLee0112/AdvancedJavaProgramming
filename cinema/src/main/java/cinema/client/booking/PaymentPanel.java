package cinema.client.booking;

import cinema.client.UI;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.client.transport.BookingClient;
import cinema.dto.booking.*;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URL;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class PaymentPanel extends JPanel {
    private static final ZoneId CINEMA_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    public record PaymentResult(
            String bookingNumber,
            SeatSelectionResult selection,
            String paymentMethod,
            int paidAmount,
            LocalDateTime paidAt,
            BookingDetail detail
    ) {}

    private enum ActionMode {
        READY,              // 결제할 수 있어요
        PROCESSING,         // 결제 처리 중
        CHECKING_ATTEMPT,   // 기존 결제 결과를 확인하고 있어요
        NOT_CONFIRMED,      // 예매 결과가 아직 확인되지 않았어요
        HOLD_EXPIRED,       // 좌석 확보 시간이 지났어요
        SEAT_CONFLICT,      // D2 좌석을 확정할 수 없어요
        SHOWTIME_CLOSED     // 선택한 회차의 예매가 마감됐어요
    }

    private final BookingClient bookingClient;
    private final Supplier<String> sessionTokenSupplier;
    private final Consumer<PaymentResult> onPaymentSuccess;
    private final Runnable onBackToConfirm;
    private final Consumer<List<Long>> onReselectSeats;
    private final Runnable onReselectShowtime;
    private final Runnable onSessionExpired;

    private SeatSelectionResult currentSelection;
    private int currentRawAmount;
    private int currentDiscountAmount;
    private String currentDiscountDescription;
    private int currentTotalAmount;

    private UUID pendingRequestId;
    private boolean hasUnconfirmedAttempt;
    private boolean requestInFlight;
    private List<Long> conflictSeatIds = List.of();
    private ActionMode actionMode = ActionMode.READY;

    // 좌측 상단 예매 정보 UI
    private final JLabel posterLabel = new JLabel();
    private final JLabel movieTitleLabel = new JLabel("-");
    private final JLabel showtimeInfoLabel = new JLabel("-");
    private final JLabel peopleInfoLabel = new JLabel("-");
    private final JLabel seatInfoLabel = new JLabel("-");

    // 좌측 하단 결제수단 라디오 버튼
    private final ButtonGroup methodGroup = new ButtonGroup();
    private final Map<PaymentMethod, JRadioButton> methodRadioMap = new LinkedHashMap<>();
    private final Map<PaymentMethod, JPanel> methodCardMap = new LinkedHashMap<>();

    // 우측 결제 금액 UI
    private final JLabel rawPriceValueLabel = new JLabel("0원");
    private JPanel discountRowPanel;
    private final JLabel discountTitleLabel = new JLabel("심야 할인");
    private final JLabel discountValueLabel = new JLabel("0원");
    private final JLabel finalPriceValueLabel = new JLabel("0원");
    private final JLabel discountPolicyLabel = new JLabel("심야 할인은 22:00~05:59 시작 회차에 적용");

    // 우측 상태 / 확보 시간 / 복구 액션 영역
    private JPanel stateBoxPanel;
    private final JLabel stateTitleLabel = new JLabel("결제할 수 있어요");
    private final JLabel stateDescLabel = new JLabel("");
    private JPanel holdTimerRow;
    private final JLabel holdTimerValueLabel = new JLabel("05:00");
    private final JPanel conflictChipPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
    private final Timer holdCountdownTimer;

    // 우측 하단 버튼
    private final JButton primaryActionButton = new JButton("0원 결제");
    private final JButton secondaryActionButton = new JButton("예매 내용 수정");

    public PaymentPanel(
            BookingClient bookingClient,
            Supplier<String> sessionTokenSupplier,
            Consumer<PaymentResult> onPaymentSuccess,
            Runnable onBackToConfirm,
            Consumer<List<Long>> onReselectSeats,
            Runnable onReselectShowtime,
            Runnable onSessionExpired
    ) {
        this.bookingClient = bookingClient;
        this.sessionTokenSupplier = sessionTokenSupplier;
        this.onPaymentSuccess = onPaymentSuccess;
        this.onBackToConfirm = onBackToConfirm;
        this.onReselectSeats = onReselectSeats;
        this.onReselectShowtime = onReselectShowtime;
        this.onSessionExpired = onSessionExpired;

        this.holdCountdownTimer = new Timer(1000, e -> updateHoldCountdown());
        this.holdCountdownTimer.setRepeats(true);

        createPanel();
    }

    /**
     * 좌석 임시 확보(HOLD_SEATS) 성공 후 진입 시 데이터 바인딩
     */
    public void setPaymentData(SeatSelectionResult selection) {
        this.currentSelection = selection;
        this.pendingRequestId = null;
        this.hasUnconfirmedAttempt = false;
        this.requestInFlight = false;
        this.conflictSeatIds = List.of();

        if (selection == null) {
            holdCountdownTimer.stop();
            return;
        }

        MovieSummary movie = selection.movie();
        ShowtimeSummary showtime = selection.showtime();

        // 1. 영화 제목 & 포스터
        if (movie != null) {
            movieTitleLabel.setText(movie.title());
            setScaledPoster(posterLabel, movie.posterRef(), 76, 108);
        } else if (showtime != null) {
            movieTitleLabel.setText(showtime.title());
            posterLabel.setIcon(null);
        }

        // 2. 상영일 / 시간 / 상영관
        if (showtime != null) {
            String dateStr = showtime.startsAt().toLocalDate().format(DATE_FORMAT);
            String timeStr = showtime.startsAt().format(TIME_FORMAT);
            showtimeInfoLabel.setText(dateStr + "  /  " + timeStr + "  /  " + showtime.auditoriumName());
        }

        // 3. 인원 & 좌석
        List<String> peopleParts = new ArrayList<>();
        if (selection.adultCount() > 0) peopleParts.add("일반 " + selection.adultCount() + "명");
        if (selection.youthCount() > 0) peopleParts.add("청소년 " + selection.youthCount() + "명");
        if (selection.seniorCount() > 0) peopleParts.add("경로 " + selection.seniorCount() + "명");
        if (selection.preferentialCount() > 0) peopleParts.add("우대 " + selection.preferentialCount() + "명");
        peopleInfoLabel.setText(String.join("  /  ", peopleParts));

        seatInfoLabel.setText("좌석  " + String.join(", ", selection.selectedSeats()));

        // 4. 금액 반영
        int rawPrice = selection.totalPrice() + selection.discountAmount();
        applyQuoteAmounts(rawPrice, selection.discountAmount(), selection.discountDescription(), selection.totalPrice());

        // 5. 확보 만료 타이머 및 초기 상태 설정
        if (isHoldExpiredNow()) {
            applyActionMode(ActionMode.HOLD_EXPIRED, null);
        } else {
            applyActionMode(ActionMode.READY, null);
            updateHoldCountdown();
            holdCountdownTimer.start();
        }

        revalidate();
        repaint();
    }

    /**
     * 로그인 만료 후 재로그인 시 기존 선택과 pendingRequestId를 보존한 채 복귀할 때 호출
     */
    public void onRestoredAfterLogin() {
        if (currentSelection == null) {
            return;
        }
        if (hasUnconfirmedAttempt && pendingRequestId != null) {
            applyActionMode(ActionMode.NOT_CONFIRMED, null);
            checkExistingBookingAttempt();
            return;
        }
        if (isHoldExpiredNow()) {
            applyActionMode(ActionMode.HOLD_EXPIRED, null);
        } else {
            applyActionMode(ActionMode.READY, null);
            updateHoldCountdown();
            holdCountdownTimer.start();
        }
    }

    public boolean hasUnconfirmedAttempt() {
        return hasUnconfirmedAttempt || requestInFlight;
    }

    public void stopTimer() {
        holdCountdownTimer.stop();
    }

    // =====================================================
    // 전체 레이아웃 구성
    // =====================================================

    private void createPanel() {
        setLayout(new BorderLayout(0, 16));
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        add(createHeaderBar(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(18, 0));
        body.setOpaque(false);

        JPanel leftColumn = new JPanel();
        leftColumn.setLayout(new BoxLayout(leftColumn, BoxLayout.Y_AXIS));
        leftColumn.setOpaque(false);

        leftColumn.add(createBookingInfoCard());
        leftColumn.add(Box.createVerticalStrut(16));
        leftColumn.add(createPaymentMethodCard());

        body.add(leftColumn, BorderLayout.CENTER);
        body.add(createRightSummaryCard(), BorderLayout.EAST);

        add(body, BorderLayout.CENTER);
    }

    // =====================================================
    // 1. 상단 헤더 & 4단계 표시기
    // =====================================================

    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel title = new JLabel("결제");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subtitle = new JLabel("결제수단과 할인 적용 금액을 확인하세요.");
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
            if (i == 3) {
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
    // 2. 좌측 상단 카드: 예매 정보
    // =====================================================

    private JPanel createBookingInfoCard() {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(Color.WHITE);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(18, 22, 18, 22)
        ));

        JLabel title = new JLabel("예매 정보");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel contentRow = new JPanel(new BorderLayout(16, 0));
        contentRow.setOpaque(false);
        contentRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        contentRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 112));

        posterLabel.setPreferredSize(new Dimension(76, 108));
        posterLabel.setMinimumSize(new Dimension(76, 108));
        posterLabel.setHorizontalAlignment(SwingConstants.CENTER);
        posterLabel.setOpaque(true);
        posterLabel.setBackground(UI.COLOR_DISABLED_BTN);

        JPanel infoCol = new JPanel();
        infoCol.setLayout(new BoxLayout(infoCol, BoxLayout.Y_AXIS));
        infoCol.setOpaque(false);

        movieTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 17));
        movieTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        movieTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        showtimeInfoLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        showtimeInfoLabel.setForeground(UI.COLOR_TEXT_MAIN);
        showtimeInfoLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        peopleInfoLabel.setFont(UI.FONT_BODY);
        peopleInfoLabel.setForeground(UI.COLOR_TEXT_SUB);
        peopleInfoLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        seatInfoLabel.setFont(UI.FONT_BODY);
        seatInfoLabel.setForeground(UI.COLOR_TEXT_SUB);
        seatInfoLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        infoCol.add(Box.createVerticalStrut(4));
        infoCol.add(movieTitleLabel);
        infoCol.add(Box.createVerticalStrut(8));
        infoCol.add(showtimeInfoLabel);
        infoCol.add(Box.createVerticalStrut(8));
        infoCol.add(peopleInfoLabel);
        infoCol.add(Box.createVerticalStrut(4));
        infoCol.add(seatInfoLabel);

        contentRow.add(posterLabel, BorderLayout.WEST);
        contentRow.add(infoCol, BorderLayout.CENTER);

        card.add(title);
        card.add(Box.createVerticalStrut(14));
        card.add(contentRow);

        return card;
    }

    // =====================================================
    // 3. 좌측 하단 카드: 결제수단
    // =====================================================

    private JPanel createPaymentMethodCard() {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(Color.WHITE);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(18, 22, 18, 22)
        ));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));

        JLabel title = new JLabel("결제수단");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);

//        JLabel demoBadge = new JLabel("시연");
//        demoBadge.setFont(new Font(UI.FONT, Font.BOLD, 11));
//        demoBadge.setForeground(UI.COLOR_TEXT_SUB);
//        demoBadge.setOpaque(true);
//        demoBadge.setBackground(UI.COLOR_BG);
//        demoBadge.setBorder(new CompoundBorder(
//                new LineBorder(UI.COLOR_BORDER, 1, true),
//                new EmptyBorder(3, 8, 3, 8)
//        ));

        header.add(title, BorderLayout.WEST);
//        header.add(demoBadge, BorderLayout.EAST);

        JPanel grid = new JPanel(new GridLayout(2, 2, 12, 12));
        grid.setOpaque(false);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, 128));

        Map<PaymentMethod, String> methods = new LinkedHashMap<>();
        methods.put(PaymentMethod.CARD, "카드");
        methods.put(PaymentMethod.BANK_TRANSFER, "무통장입금");
        methods.put(PaymentMethod.SAMSUNG_PAY, "삼성페이");
        methods.put(PaymentMethod.KAKAO_PAY, "카카오페이");

        boolean first = true;
        for (Map.Entry<PaymentMethod, String> entry : methods.entrySet()) {
            JPanel optionCard = createMethodOptionCard(entry.getKey(), entry.getValue(), first);
            grid.add(optionCard);
            first = false;
        }

//        JLabel footnote = new JLabel("실제 카드 정보나 계좌 입력 없이 예매를 확정합니다.");
//        footnote.setFont(new Font(UI.FONT, Font.PLAIN, 12));
//        footnote.setForeground(UI.COLOR_TEXT_SUB);
//        footnote.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(header);
        card.add(Box.createVerticalStrut(14));
        card.add(grid);
        card.add(Box.createVerticalStrut(14));
//        card.add(footnote);

        updateMethodStyles();
        return card;
    }

    private JPanel createMethodOptionCard(PaymentMethod method, String label, boolean defaultSelected) {
        JPanel optionCard = new JPanel(new BorderLayout());
        optionCard.setPreferredSize(new Dimension(200, 56));
        optionCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        JRadioButton radio = new JRadioButton(label);
        radio.setFont(new Font(UI.FONT, Font.BOLD, 14));
        radio.setOpaque(false);
        radio.setFocusPainted(false);
        radio.setIconTextGap(10);
        radio.setBorder(new EmptyBorder(0, 16, 0, 16));
        radio.setSelected(defaultSelected);
        radio.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        radio.addActionListener(e -> updateMethodStyles());

        optionCard.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!radio.isEnabled()) {
                    return;
                }
                radio.setSelected(true);
                updateMethodStyles();
            }
        });

        methodGroup.add(radio);
        methodRadioMap.put(method, radio);
        methodCardMap.put(method, optionCard);

        optionCard.add(radio, BorderLayout.CENTER);
        return optionCard;
    }

    private void updateMethodStyles() {
        for (Map.Entry<PaymentMethod, JRadioButton> entry : methodRadioMap.entrySet()) {
            PaymentMethod key = entry.getKey();
            JRadioButton radio = entry.getValue();
            JPanel card = methodCardMap.get(key);

            if (!radio.isEnabled()) {
                card.setBackground(UI.COLOR_DISABLED_BTN);
                card.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
                radio.setForeground(UI.COLOR_TEXT_SUB);
            } else if (radio.isSelected()) {
                card.setBackground(UI.COLOR_SELECTED_BTN);
                card.setBorder(new LineBorder(UI.COLOR_RED_BTN, 1, true));
                radio.setForeground(UI.COLOR_RED_BTN);
            } else {
                card.setBackground(UI.COLOR_BG);
                card.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
                radio.setForeground(UI.COLOR_TEXT_MAIN);
            }
            card.repaint();
        }
    }

    private void setPaymentMethodsEnabled(boolean enabled) {
        for (JRadioButton radio : methodRadioMap.values()) {
            radio.setEnabled(enabled);
        }
        updateMethodStyles();
    }

    private PaymentMethod getSelectedPaymentMethod() {
        for (Map.Entry<PaymentMethod, JRadioButton> entry : methodRadioMap.entrySet()) {
            if (entry.getValue().isSelected()) {
                return entry.getKey();
            }
        }
        return PaymentMethod.CARD;
    }

    private String getSelectedMethodLabel() {
        PaymentMethod method = getSelectedPaymentMethod();
        return switch (method) {
            case CARD -> "카드";
            case BANK_TRANSFER -> "무통장입금";
            case SAMSUNG_PAY -> "삼성페이";
            case KAKAO_PAY -> "카카오페이";
        };
    }

    // =====================================================
    // 4. 우측 카드: 결제 금액 + 확보 시간/상태 안내 + 액션 버튼
    // =====================================================

    private JPanel createRightSummaryCard() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(Color.WHITE);
        panel.setPreferredSize(new Dimension(310, 0));
        panel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(20, 20, 20, 20)
        ));

        // 상단: 결제 금액 내역
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);

        JLabel title = new JLabel("결제 금액");
        title.setFont(UI.FONT_SUBTITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        top.add(title);
        top.add(Box.createVerticalStrut(12));
        top.add(createPriceRow(new JLabel("관람 금액"), rawPriceValueLabel, true));

        discountRowPanel = createPriceRow(discountTitleLabel, discountValueLabel, true);
        top.add(discountRowPanel);

        top.add(Box.createVerticalStrut(8));

        // 최종 금액 강조 박스
        JPanel finalBox = new JPanel(new BorderLayout());
        finalBox.setBackground(UI.COLOR_SELECTED_BTN);
        finalBox.setBorder(new EmptyBorder(12, 16, 12, 16));
        finalBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        finalBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));

        JLabel finalTitle = new JLabel("최종 금액");
        finalTitle.setFont(new Font(UI.FONT, Font.BOLD, 13));
        finalTitle.setForeground(UI.COLOR_TEXT_MAIN);

        finalPriceValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 21));
        finalPriceValueLabel.setForeground(UI.COLOR_RED_BTN);
        finalPriceValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        finalBox.add(finalTitle, BorderLayout.WEST);
        finalBox.add(finalPriceValueLabel, BorderLayout.EAST);

        top.add(finalBox);
        top.add(Box.createVerticalStrut(8));

        discountPolicyLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        discountPolicyLabel.setForeground(UI.COLOR_TEXT_SUB);
        discountPolicyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(discountPolicyLabel);

        // 하단: 상태 박스 + 주 액션 버튼 + 보조 액션 버튼
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setOpaque(false);

        stateBoxPanel = createStateBoxPanel();
        bottom.add(stateBoxPanel);
        bottom.add(Box.createVerticalStrut(12));

        primaryActionButton.setFont(new Font(UI.FONT, Font.BOLD, 14));
        primaryActionButton.setBackground(UI.COLOR_RED_BTN);
        primaryActionButton.setForeground(Color.WHITE);
        primaryActionButton.setFocusPainted(false);
        primaryActionButton.setBorderPainted(false);
        primaryActionButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        primaryActionButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        primaryActionButton.setPreferredSize(new Dimension(265, 44));
        primaryActionButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        primaryActionButton.addActionListener(e -> onPrimaryActionClicked());

        secondaryActionButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        secondaryActionButton.setBackground(Color.WHITE);
        secondaryActionButton.setForeground(UI.COLOR_TEXT_MAIN);
        secondaryActionButton.setFocusPainted(false);
        secondaryActionButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        secondaryActionButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        secondaryActionButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        secondaryActionButton.setPreferredSize(new Dimension(265, 42));
        secondaryActionButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        secondaryActionButton.addActionListener(e -> onSecondaryActionClicked());

        bottom.add(primaryActionButton);
        bottom.add(Box.createVerticalStrut(8));
        bottom.add(secondaryActionButton);

        panel.add(top, BorderLayout.NORTH);
        panel.add(bottom, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel createStateBoxPanel() {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UI.COLOR_BG);
        box.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(12, 14, 12, 14)
        ));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 170));

        stateTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 14));
        stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        stateTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        stateDescLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
        stateDescLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 좌석 확보 남은 시간 배너
        holdTimerRow = new JPanel(new BorderLayout());
        holdTimerRow.setBackground(UI.COLOR_SELECTED_BTN);
        holdTimerRow.setBorder(new EmptyBorder(8, 12, 8, 12));
        holdTimerRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        holdTimerRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));

        JLabel timerCaption = new JLabel("좌석 확보 남은 시간");
        timerCaption.setFont(new Font(UI.FONT, Font.BOLD, 12));
        timerCaption.setForeground(UI.COLOR_RED_BTN);

        holdTimerValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        holdTimerValueLabel.setForeground(UI.COLOR_RED_BTN);
        holdTimerValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        holdTimerRow.add(timerCaption, BorderLayout.WEST);
        holdTimerRow.add(holdTimerValueLabel, BorderLayout.EAST);

        // 충돌 좌석 칩 영역 (예: D2 · 선택 해제)
        conflictChipPanel.setOpaque(false);
        conflictChipPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        conflictChipPanel.setVisible(false);

        box.add(stateTitleLabel);
        box.add(Box.createVerticalStrut(6));
        box.add(stateDescLabel);
        box.add(holdTimerRow);
        box.add(conflictChipPanel);

        return box;
    }

    private JPanel createPriceRow(JLabel titleLabel, JLabel valueLabel, boolean topBorder) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));

        if (topBorder) {
            row.setBorder(new CompoundBorder(
                    new MatteBorder(1, 0, 0, 0, UI.COLOR_BORDER),
                    new EmptyBorder(8, 2, 8, 2)
            ));
        } else {
            row.setBorder(new EmptyBorder(5, 2, 8, 2));
        }

        titleLabel.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        titleLabel.setForeground(UI.COLOR_TEXT_SUB);

        valueLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        valueLabel.setForeground(UI.COLOR_TEXT_MAIN);
        valueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        row.add(titleLabel, BorderLayout.WEST);
        row.add(valueLabel, BorderLayout.EAST);

        return row;
    }

    // =====================================================
    // 상태 UI 전환 및 카운트다운 처리
    // =====================================================

    private void applyActionMode(ActionMode mode, String customDescription) {
        this.actionMode = mode;
        conflictChipPanel.setVisible(false);
        conflictChipPanel.removeAll();

        switch (mode) {
            case READY -> {
                stateTitleLabel.setText("결제할 수 있어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                if (customDescription != null && !customDescription.isBlank()) {
                    stateDescLabel.setText("<html><div style='width:225px;'>" + customDescription + "</div></html>");
                    stateDescLabel.setForeground(UI.COLOR_RED_BTN);
                    stateDescLabel.setVisible(true);
                } else {
                    stateDescLabel.setVisible(false);
                }
                holdTimerRow.setVisible(true);

                setPaymentMethodsEnabled(true);
                styleButtonPrimary(primaryActionButton, String.format("%,d원 결제", currentTotalAmount), true);
                secondaryActionButton.setVisible(true);
                styleButtonSecondary(secondaryActionButton, "예매 내용 수정", true);
            }
            case PROCESSING -> {
                stateTitleLabel.setText("결제를 처리하고 있어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>잠시만 기다려 주세요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(true);

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "결제 처리 중...", false);
                secondaryActionButton.setVisible(true);
                styleButtonSecondary(secondaryActionButton, "예매 내용 수정", false);
            }
            case CHECKING_ATTEMPT -> {
                stateTitleLabel.setText("기존 결제 결과를 확인하고 있어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>연결이 끊겨 이미 저장된 예매가 있는지 확인 중이에요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(false);

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "결과 확인 중...", false);
                secondaryActionButton.setVisible(false);
            }
            case NOT_CONFIRMED -> {
                stateTitleLabel.setText("예매 결과가 아직 확인되지 않았어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>서버가 처리 중일 수 있어요. 잠시 뒤 결과를 다시 확인해 주세요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(false);

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "결과 다시 확인", true);
                secondaryActionButton.setVisible(false);
            }
            case HOLD_EXPIRED -> {
                holdCountdownTimer.stop();
                stateTitleLabel.setText("좌석 확보 시간이 지났어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>최신 좌석 상태를 확인하고 다시 선택해 주세요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(false);

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "좌석 다시 선택", true);
                secondaryActionButton.setVisible(true);
                styleButtonSecondary(secondaryActionButton, "결제", false);
            }
            case SEAT_CONFLICT -> {
                holdCountdownTimer.stop();
                List<String> conflictNames = resolveConflictSeatNames();
                String joinedNames = String.join(", ", conflictNames);
                stateTitleLabel.setText(joinedNames.isEmpty()
                        ? "선택한 좌석을 확정할 수 없어요"
                        : joinedNames + " 좌석을 확정할 수 없어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>좌석 상태를 다시 확인하고 예매할 자리를 선택해 주세요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(false);

                for (String seatName : conflictNames) {
                    JLabel chip = new JLabel(seatName + " · 선택 해제");
                    chip.setFont(new Font(UI.FONT, Font.BOLD, 12));
                    chip.setForeground(UI.COLOR_RED_BTN);
                    chip.setOpaque(true);
                    chip.setBackground(UI.COLOR_SELECTED_BTN);
                    chip.setBorder(new EmptyBorder(4, 10, 4, 10));
                    conflictChipPanel.add(chip);
                }
                conflictChipPanel.setVisible(!conflictNames.isEmpty());

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "좌석 다시 선택", true);
                secondaryActionButton.setVisible(false);
            }
            case SHOWTIME_CLOSED -> {
                holdCountdownTimer.stop();
                stateTitleLabel.setText("선택한 회차의 예매가 마감됐어요");
                stateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
                stateDescLabel.setText("<html><div style='width:225px;'>예매 가능한 다른 회차를 선택해 주세요.</div></html>");
                stateDescLabel.setForeground(UI.COLOR_TEXT_SUB);
                stateDescLabel.setVisible(true);
                holdTimerRow.setVisible(false);

                setPaymentMethodsEnabled(false);
                styleButtonPrimary(primaryActionButton, "회차 다시 선택", true);
                secondaryActionButton.setVisible(false);
            }
        }

        revalidate();
        repaint();
    }

    private void styleButtonPrimary(JButton btn, String text, boolean enabled) {
        btn.setText(text);
        btn.setEnabled(enabled);
        if (enabled) {
            btn.setBackground(UI.COLOR_RED_BTN);
            btn.setForeground(Color.WHITE);
            btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else {
            btn.setBackground(UI.COLOR_DISABLED_BTN);
            btn.setForeground(UI.COLOR_TEXT_SUB);
            btn.setCursor(Cursor.getDefaultCursor());
        }
    }

    private void styleButtonSecondary(JButton btn, String text, boolean enabled) {
        btn.setText(text);
        btn.setEnabled(enabled);
        if (enabled) {
            btn.setBackground(Color.WHITE);
            btn.setForeground(UI.COLOR_TEXT_MAIN);
            btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else {
            btn.setBackground(UI.COLOR_DISABLED_BTN);
            btn.setForeground(UI.COLOR_TEXT_SUB);
            btn.setCursor(Cursor.getDefaultCursor());
        }
    }

    private boolean isHoldExpiredNow() {
        if (currentSelection == null || currentSelection.holdExpiresAt() == null) {
            return false;
        }
        return !LocalDateTime.now(CINEMA_ZONE).isBefore(currentSelection.holdExpiresAt());
    }

    private void updateHoldCountdown() {
        if (currentSelection == null || currentSelection.holdExpiresAt() == null) {
            return;
        }
        long remainingSeconds = Duration.between(
                LocalDateTime.now(CINEMA_ZONE),
                currentSelection.holdExpiresAt()
        ).getSeconds();

        if (remainingSeconds <= 0) {
            holdTimerValueLabel.setText("00:00");
            // 확정 요청이 이미 전송된 상태라면 만료로 막지 않고 결과 조회 흐름을 유지함
            if (!requestInFlight && !hasUnconfirmedAttempt && actionMode == ActionMode.READY) {
                applyActionMode(ActionMode.HOLD_EXPIRED, null);
            }
            return;
        }

        long minutes = remainingSeconds / 60;
        long seconds = remainingSeconds % 60;
        holdTimerValueLabel.setText(String.format("%02d:%02d", minutes, seconds));
    }

    private void applyQuoteAmounts(int rawAmount, int discountAmount, String discountDesc, int totalAmount) {
        this.currentRawAmount = rawAmount;
        this.currentDiscountAmount = discountAmount;
        this.currentDiscountDescription = discountDesc;
        this.currentTotalAmount = totalAmount;

        rawPriceValueLabel.setText(String.format("%,d원", rawAmount));

        if (discountAmount > 0) {
            discountRowPanel.setVisible(true);
            if (discountDesc != null && !discountDesc.isBlank()) {
                String cleanTitle = discountDesc.replaceAll("\\s*[0-9,]+원\\s*적용", "").trim();
                discountTitleLabel.setText(cleanTitle.isEmpty() ? "할인 적용" : cleanTitle);
            } else {
                discountTitleLabel.setText("할인 적용");
            }
            discountValueLabel.setText(String.format("-%,d원", discountAmount));
        } else {
            discountRowPanel.setVisible(false);
        }

        String formattedFinal = String.format("%,d원", totalAmount);
        finalPriceValueLabel.setText(formattedFinal);
        if (actionMode == ActionMode.READY) {
            primaryActionButton.setText(formattedFinal + " 결제");
        }
    }

    private List<String> resolveConflictSeatNames() {
        if (currentSelection == null || conflictSeatIds.isEmpty()) {
            return List.of();
        }
        List<Long> allIds = currentSelection.seatIds();
        List<String> allNames = currentSelection.selectedSeats();
        List<String> result = new ArrayList<>();
        for (Long conflictId : conflictSeatIds) {
            int idx = allIds.indexOf(conflictId);
            if (idx >= 0 && idx < allNames.size()) {
                result.add(allNames.get(idx));
            }
        }
        return result;
    }

    // =====================================================
    // 버튼 액션 분기
    // =====================================================

    private void onPrimaryActionClicked() {
        switch (actionMode) {
            case READY -> startCreateBooking();
            case NOT_CONFIRMED -> checkExistingBookingAttempt();
            case HOLD_EXPIRED, SEAT_CONFLICT -> {
                if (onReselectSeats != null) {
                    onReselectSeats.accept(conflictSeatIds);
                }
            }
            case SHOWTIME_CLOSED -> {
                if (onReselectShowtime != null) {
                    onReselectShowtime.run();
                }
            }
            default -> {
            }
        }
    }

    private void onSecondaryActionClicked() {
        if (requestInFlight || hasUnconfirmedAttempt) {
            return;
        }
        if (actionMode == ActionMode.READY && onBackToConfirm != null) {
            holdCountdownTimer.stop();
            onBackToConfirm.run();
        }
    }

    // =====================================================
    // 1. 결제 및 예매 확정 (createBooking)
    // =====================================================

    private void startCreateBooking() {
        if (currentSelection == null || currentSelection.showtime() == null || currentSelection.holdId() == null) {
            return;
        }
        String token = sessionTokenSupplier != null ? sessionTokenSupplier.get() : null;
        if (token == null || token.isBlank()) {
            if (onSessionExpired != null) {
                onSessionExpired.run();
            }
            return;
        }
        if (isHoldExpiredNow()) {
            applyActionMode(ActionMode.HOLD_EXPIRED, null);
            return;
        }

        // 승인 거절 또는 금액 변경 후 재시도 시에는 새 requestId 발급
        UUID requestId = UUID.randomUUID();
        this.pendingRequestId = requestId;
        this.requestInFlight = true;

        AudienceCounts audience = new AudienceCounts(
                currentSelection.adultCount(),
                currentSelection.youthCount(),
                currentSelection.seniorCount(),
                currentSelection.preferentialCount()
        );
        CreateBookingRequest request = new CreateBookingRequest(
                token,
                currentSelection.holdId(),
                currentSelection.showtime().showtimeId(),
                audience,
                currentSelection.seatIds(),
                getSelectedPaymentMethod(),
                currentTotalAmount,
                requestId
        );

        applyActionMode(ActionMode.PROCESSING, null);

        new SwingWorker<CreateBookingResult, Void>() {
            @Override
            protected CreateBookingResult doInBackground() {
                return bookingClient.createBooking(request);
            }

            @Override
            protected void done() {
                requestInFlight = false;
                CreateBookingResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = CreateBookingResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = CreateBookingResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                handleCreateBookingResult(result);
            }
        }.execute();
    }

    private void handleCreateBookingResult(CreateBookingResult result) {
        if (result.success() && result.booking() != null) {
            holdCountdownTimer.stop();
            hasUnconfirmedAttempt = false;
            pendingRequestId = null;
            completeWithBookingDetail(result.booking());
            return;
        }

        BookingErrorCode error = result.errorCode();
        if (error == null) {
            error = BookingErrorCode.SERVER_ERROR;
        }

        switch (error) {
            case NETWORK_ERROR, REQUEST_TIMEOUT -> {
                // 응답 유실: 최초 requestId를 유지한 채 기존 결제 결과 조회로 전환
                hasUnconfirmedAttempt = true;
                checkExistingBookingAttempt();
            }
            case SESSION_EXPIRED -> {
                holdCountdownTimer.stop();
                JOptionPane.showMessageDialog(
                        this,
                        "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.",
                        "로그인 필요",
                        JOptionPane.WARNING_MESSAGE
                );
                if (onSessionExpired != null) {
                    onSessionExpired.run();
                }
            }
            case PRICE_CHANGED -> {
                PriceQuote updated = result.updatedQuote();
                if (updated != null) {
                    String discountDesc = updated.discountRate() > 0
                            ? "할인 (" + updated.discountRate() + "%)"
                            : "할인 적용";
                    applyQuoteAmounts(
                            updated.baseAmount(),
                            updated.discountAmount(),
                            discountDesc,
                            updated.totalAmount()
                    );
                }
                if (isHoldExpiredNow()) {
                    applyActionMode(ActionMode.HOLD_EXPIRED, null);
                } else {
                    applyActionMode(ActionMode.READY, "결제 금액이 변경되었습니다. 갱신된 금액을 확인 후 다시 결제해 주세요.");
                }
            }
            case PAYMENT_DECLINED -> {
                if (isHoldExpiredNow()) {
                    applyActionMode(ActionMode.HOLD_EXPIRED, null);
                } else {
                    applyActionMode(ActionMode.READY, "결제 승인이 거절되었습니다. 결제수단을 확인 후 다시 시도해 주세요.");
                }
            }
            case SEAT_CONFLICT -> {
                this.conflictSeatIds = result.conflictSeatIds();
                releaseHoldSilentlyIfRemaining();
                applyActionMode(ActionMode.SEAT_CONFLICT, null);
            }
            case HOLD_EXPIRED, HOLD_NOT_FOUND -> {
                applyActionMode(ActionMode.HOLD_EXPIRED, null);
            }
            case SHOWTIME_CLOSED, SHOWTIME_NOT_FOUND -> {
                releaseHoldSilentlyIfRemaining();
                applyActionMode(ActionMode.SHOWTIME_CLOSED, null);
            }
            case INVALID_INPUT, SERVER_ERROR -> {
                if (isHoldExpiredNow()) {
                    applyActionMode(ActionMode.HOLD_EXPIRED, null);
                } else {
                    applyActionMode(ActionMode.READY, "예매를 확정하지 못했습니다. 잠시 후 다시 시도해 주세요.");
                }
            }
        }
    }

    // =====================================================
    // 2. 응답 유실 시 기존 결제 결과 조회 (findBookingAttempt)
    // =====================================================

    private void checkExistingBookingAttempt() {
        if (pendingRequestId == null) {
            return;
        }
        String token = sessionTokenSupplier != null ? sessionTokenSupplier.get() : null;
        if (token == null || token.isBlank()) {
            if (onSessionExpired != null) {
                onSessionExpired.run();
            }
            return;
        }

        String requestIdStr = pendingRequestId.toString();
        requestInFlight = true;
        applyActionMode(ActionMode.CHECKING_ATTEMPT, null);

        new SwingWorker<BookingAttemptResult, Void>() {
            @Override
            protected BookingAttemptResult doInBackground() {
                return bookingClient.findBookingAttempt(token, requestIdStr);
            }

            @Override
            protected void done() {
                requestInFlight = false;
                BookingAttemptResult attemptResult;
                try {
                    attemptResult = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    attemptResult = BookingAttemptResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    attemptResult = BookingAttemptResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                handleBookingAttemptResult(attemptResult);
            }
        }.execute();
    }

    private void handleBookingAttemptResult(BookingAttemptResult attemptResult) {
        switch (attemptResult.status()) {
            case CONFIRMED -> {
                holdCountdownTimer.stop();
                hasUnconfirmedAttempt = false;
                pendingRequestId = null;
                completeWithBookingDetail(attemptResult.booking());
            }
            case NOT_CONFIRMED -> {
                hasUnconfirmedAttempt = true;
                applyActionMode(ActionMode.NOT_CONFIRMED, null);
            }
            case FAILED -> {
                BookingErrorCode error = attemptResult.errorCode();
                if (error == BookingErrorCode.SESSION_EXPIRED) {
                    holdCountdownTimer.stop();
                    JOptionPane.showMessageDialog(
                            this,
                            "로그인 세션이 만료되었습니다. 같은 회원으로 다시 로그인해 주세요.",
                            "로그인 필요",
                            JOptionPane.WARNING_MESSAGE
                    );
                    if (onSessionExpired != null) {
                        onSessionExpired.run();
                    }
                    return;
                }
                // 통신 오류 등 조회 실패 시에도 최초 requestId를 유지한 채 다시 확인할 수 있게 함
                hasUnconfirmedAttempt = true;
                applyActionMode(ActionMode.NOT_CONFIRMED, null);
            }
        }
    }

    private void releaseHoldSilentlyIfRemaining() {
        if (currentSelection == null || currentSelection.holdId() == null || isHoldExpiredNow()) {
            return;
        }
        String token = sessionTokenSupplier != null ? sessionTokenSupplier.get() : null;
        long holdId = currentSelection.holdId();
        if (token == null || token.isBlank()) {
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                bookingClient.releaseSeatHold(new ReleaseSeatHoldRequest(token, holdId));
                return null;
            }
        }.execute();
    }

    private void completeWithBookingDetail(BookingDetail detail) {
        SeatSelectionResult finalSelection = currentSelection.withQuote(
                currentTotalAmount,
                currentDiscountAmount,
                currentDiscountDescription
        );
        PaymentResult result = new PaymentResult(
                detail.summary().bookingNumber(),
                finalSelection,
                getSelectedMethodLabel(),
                detail.priceQuote().totalAmount(),
                detail.summary().bookedAt(),
                detail
        );
        if (onPaymentSuccess != null) {
            onPaymentSuccess.accept(result);
        }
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