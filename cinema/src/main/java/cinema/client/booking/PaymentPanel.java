package cinema.client.booking;

import cinema.client.auth.UI;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public class PaymentPanel extends JPanel {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    // 추후 예매 완료 / 예매 내역 화면으로 넘길 결제 결과 모델 (백엔드 DTO 교체 용이)
    public record PaymentResult(
            String bookingNumber,
            SeatSelectionResult selection,
            String paymentMethod,
            int paidAmount,
            LocalDateTime paidAt
    ) {}

    private final Consumer<PaymentResult> onPaymentSuccess;
    private final Runnable onBackToConfirm;

    private SeatSelectionResult currentSelection;

    // 좌측 상단 예매 정보 UI
    private final JLabel posterLabel = new JLabel();
    private final JLabel movieTitleLabel = new JLabel("-");
    private final JLabel showtimeInfoLabel = new JLabel("-");
    private final JLabel peopleInfoLabel = new JLabel("-");
    private final JLabel seatInfoLabel = new JLabel("-");

    // 좌측 하단 결제수단 라디오 버튼
    private final ButtonGroup methodGroup = new ButtonGroup();
    private final Map<String, JRadioButton> methodRadioMap = new LinkedHashMap<>();
    private final Map<String, JPanel> methodCardMap = new LinkedHashMap<>();

    // 우측 결제 금액 UI
    private final JLabel rawPriceValueLabel = new JLabel("0원");
    private JPanel discountRowPanel;
    private final JLabel discountTitleLabel = new JLabel("심야 할인");
    private final JLabel discountValueLabel = new JLabel("0원");
    private final JLabel finalPriceValueLabel = new JLabel("0원");
    private final JLabel discountPolicyLabel = new JLabel("심야 할인은 22:00~05:59 시작 회차에 적용");

    // 우측 승인 실패 안내 및 재시도 UI
    private JPanel errorBoxPanel;
    private final JLabel errorReasonLabel = new JLabel("결제 승인에 실패했습니다.");
    private final JButton retryButton = new JButton("다시 시도");

    // 우측 하단 버튼
    private final JButton payButton = new JButton("0원 모의 결제");
    private final JButton editSelectionButton = new JButton("선택 내용 수정");
    
    // 예매 번호
    private static int demoSequence = 1;

    public PaymentPanel(
            Consumer<PaymentResult> onPaymentSuccess,
            Runnable onBackToConfirm
    ) {
        this.onPaymentSuccess = onPaymentSuccess;
        this.onBackToConfirm = onBackToConfirm;

        createPanel();
    }

    /**
     * BookingConfirmPanel에서 '모의 결제로 이동' 클릭(및 로그인 완료) 시 데이터 바인딩
     */
    public void setPaymentData(SeatSelectionResult selection) {
        this.currentSelection = selection;
        hidePaymentError();

        if (selection == null) {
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

        // 4. 금액 계산 반영
        int rawPrice = selection.totalPrice() + selection.discountAmount();
        rawPriceValueLabel.setText(String.format("%,d원", rawPrice));

        if (selection.discountAmount() > 0) {
            discountRowPanel.setVisible(true);
            String desc = selection.discountDescription();
            if (desc != null && !desc.isBlank()) {
                String cleanTitle = desc.replaceAll("\\s*[0-9,]+원\\s*적용", "").trim();
                discountTitleLabel.setText(cleanTitle.isEmpty() ? "할인 적용" : cleanTitle);
            } else {
                discountTitleLabel.setText("할인 적용");
            }
            discountValueLabel.setText(String.format("-%,d원", selection.discountAmount()));
        } else {
            discountRowPanel.setVisible(false);
        }

        String formattedFinal = String.format("%,d원", selection.totalPrice());
        finalPriceValueLabel.setText(formattedFinal);
        payButton.setText(formattedFinal + " 모의 결제");

        revalidate();
        repaint();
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

        JLabel title = new JLabel("모의 결제");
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

        String[] steps = {"회차 선택", "인원·좌석", "내용 확인", "모의 결제"};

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
    // 3. 좌측 하단 카드: 결제수단 (JRadioButton + ButtonGroup)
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

        JLabel demoBadge = new JLabel("시연");
        demoBadge.setFont(new Font(UI.FONT, Font.BOLD, 11));
        demoBadge.setForeground(UI.COLOR_TEXT_SUB);
        demoBadge.setOpaque(true);
        demoBadge.setBackground(UI.COLOR_BG);
        demoBadge.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(3, 8, 3, 8)
        ));

        header.add(title, BorderLayout.WEST);
        header.add(demoBadge, BorderLayout.EAST);

        // 2x2 그리드 결제수단 옵션
        JPanel grid = new JPanel(new GridLayout(2, 2, 12, 12));
        grid.setOpaque(false);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, 128));

        String[] methods = {"카드", "무통장입금", "삼성페이", "카카오페이"};
        for (int i = 0; i < methods.length; i++) {
            String method = methods[i];
            JPanel optionCard = createMethodOptionCard(method, i == 0);
            grid.add(optionCard);
        }

        JLabel footnote = new JLabel("실제 카드 정보나 계좌 입력 없이 예매를 확정합니다.");
        footnote.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        footnote.setForeground(UI.COLOR_TEXT_SUB);
        footnote.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(header);
        card.add(Box.createVerticalStrut(14));
        card.add(grid);
        card.add(Box.createVerticalStrut(14));
        card.add(footnote);

        updateMethodStyles();
        return card;
    }

    private JPanel createMethodOptionCard(String methodName, boolean defaultSelected) {
        JPanel optionCard = new JPanel(new BorderLayout());
        optionCard.setPreferredSize(new Dimension(200, 56));
        optionCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        JRadioButton radio = new JRadioButton(methodName);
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
                radio.setSelected(true);
                updateMethodStyles();
            }
        });

        methodGroup.add(radio);
        methodRadioMap.put(methodName, radio);
        methodCardMap.put(methodName, optionCard);

        optionCard.add(radio, BorderLayout.CENTER);
        return optionCard;
    }

    private void updateMethodStyles() {
        for (Map.Entry<String, JRadioButton> entry : methodRadioMap.entrySet()) {
            String key = entry.getKey();
            JRadioButton radio = entry.getValue();
            JPanel card = methodCardMap.get(key);

            if (radio.isSelected()) {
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

    private String getSelectedMethod() {
        for (Map.Entry<String, JRadioButton> entry : methodRadioMap.entrySet()) {
            if (entry.getValue().isSelected()) {
                return entry.getKey();
            }
        }
        return "카드";
    }

    // =====================================================
    // 4. 우측 카드: 결제 금액 + 실패/재시도 + 결제 버튼
    // =====================================================

    private JPanel createRightSummaryCard() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(Color.WHITE);
        panel.setPreferredSize(new Dimension(295, 0));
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
        top.add(Box.createVerticalStrut(14));
        top.add(createPriceRow(new JLabel("관람 금액"), rawPriceValueLabel, true));

        discountRowPanel = createPriceRow(discountTitleLabel, discountValueLabel, true);
        top.add(discountRowPanel);

        top.add(Box.createVerticalStrut(8));

        // 최종 금액 강조 박스
        JPanel finalBox = new JPanel(new BorderLayout());
        finalBox.setBackground(UI.COLOR_SELECTED_BTN);
        finalBox.setBorder(new EmptyBorder(14, 16, 14, 16));
        finalBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        finalBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));

        JLabel finalTitle = new JLabel("최종 금액");
        finalTitle.setFont(new Font(UI.FONT, Font.BOLD, 13));
        finalTitle.setForeground(UI.COLOR_TEXT_MAIN);

        finalPriceValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 22));
        finalPriceValueLabel.setForeground(UI.COLOR_RED_BTN);
        finalPriceValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        finalBox.add(finalTitle, BorderLayout.WEST);
        finalBox.add(finalPriceValueLabel, BorderLayout.EAST);

        top.add(finalBox);
        top.add(Box.createVerticalStrut(10));

        discountPolicyLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        discountPolicyLabel.setForeground(UI.COLOR_TEXT_SUB);
        discountPolicyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(discountPolicyLabel);

        // 하단: 승인 실패 안내 박스(기본 숨김) + 결제 버튼 + 선택 내용 수정 버튼
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setOpaque(false);

        errorBoxPanel = createErrorAlertBox();
        errorBoxPanel.setVisible(false);

        payButton.setFont(new Font(UI.FONT, Font.BOLD, 14));
        payButton.setBackground(UI.COLOR_RED_BTN);
        payButton.setForeground(Color.WHITE);
        payButton.setFocusPainted(false);
        payButton.setBorderPainted(false);
        payButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        payButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        payButton.setPreferredSize(new Dimension(250, 44));
        payButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        payButton.addActionListener(e -> processPayment());

        editSelectionButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        editSelectionButton.setBackground(Color.WHITE);
        editSelectionButton.setForeground(UI.COLOR_TEXT_MAIN);
        editSelectionButton.setFocusPainted(false);
        editSelectionButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        editSelectionButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        editSelectionButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        editSelectionButton.setPreferredSize(new Dimension(250, 42));
        editSelectionButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        editSelectionButton.addActionListener(e -> {
            if (onBackToConfirm != null) {
                onBackToConfirm.run();
            }
        });

        bottom.add(errorBoxPanel);
        bottom.add(Box.createVerticalStrut(10));
        bottom.add(payButton);
        bottom.add(Box.createVerticalStrut(8));
        bottom.add(editSelectionButton);

        panel.add(top, BorderLayout.NORTH);
        panel.add(bottom, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel createPriceRow(JLabel titleLabel, JLabel valueLabel, boolean topBorder) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        if (topBorder) {
            row.setBorder(new CompoundBorder(
                    new MatteBorder(1, 0, 0, 0, UI.COLOR_BORDER),
                    new EmptyBorder(9, 2, 9, 2)
            ));
        } else {
            row.setBorder(new EmptyBorder(6, 2, 9, 2));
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

    private JPanel createErrorAlertBox() {
        JPanel box = new JPanel(new BorderLayout(8, 0));
        box.setBackground(UI.COLOR_SELECTED_BTN);
        box.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_RED_BTN, 1, true),
                new EmptyBorder(10, 12, 10, 12)
        ));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));

        errorReasonLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        errorReasonLabel.setForeground(UI.COLOR_RED_BTN);

        retryButton.setFont(new Font(UI.FONT, Font.BOLD, 11));
        retryButton.setBackground(Color.WHITE);
        retryButton.setForeground(UI.COLOR_RED_BTN);
        retryButton.setFocusPainted(false);
        retryButton.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_RED_BTN, 1, true),
                new EmptyBorder(4, 10, 4, 10)
        ));
        retryButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        retryButton.addActionListener(e -> processPayment());

        box.add(errorReasonLabel, BorderLayout.CENTER);
        box.add(retryButton, BorderLayout.EAST);

        return box;
    }

    // =====================================================
    // 결제 승인 요청 및 실패/재시도 처리 (추후 백엔드 API 연동 지점)
    // =====================================================

    private void processPayment() {
        if (currentSelection == null) {
            return;
        }

        hidePaymentError();
        payButton.setEnabled(false);

        // TODO: 추후 팀원의 백엔드 결제/예매 확정 API 호출로 교체
        // 실패 응답이 오면 showPaymentError("사유 메시지") 호출
        boolean approved = true;

        payButton.setEnabled(true);

        if (!approved) {
            showPaymentError("결제 승인이 거절되었습니다. 다시 시도해 주세요.");
            return;
        }

        String bookingNo = String.format("DEMO-%03d", demoSequence++);
        PaymentResult result = new PaymentResult(
                bookingNo,
                currentSelection,
                getSelectedMethod(),
                currentSelection.totalPrice(),
                LocalDateTime.now()
        );

        if (onPaymentSuccess != null) {
            onPaymentSuccess.accept(result);
        }
    }

    public void showPaymentError(String reason) {
        errorReasonLabel.setText("<html>" + reason + "</html>");
        errorBoxPanel.setVisible(true);
        revalidate();
        repaint();
    }

    public void hidePaymentError() {
        if (errorBoxPanel != null) {
            errorBoxPanel.setVisible(false);
            revalidate();
            repaint();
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