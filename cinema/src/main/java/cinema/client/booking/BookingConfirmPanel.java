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
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class BookingConfirmPanel extends JPanel {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    private final Runnable onEditSeats;
    private final Consumer<SeatSelectionResult> onProceedPayment;

    private SeatSelectionResult currentResult;

    // 영화 정보 영역
    private final JLabel posterLabel = new JLabel();
    private final JLabel movieTitleLabel = new JLabel("-");
    private final JLabel movieMetaLabel = new JLabel("-");

    // 상세 내역 값 라벨
    private final JLabel dateValueLabel = new JLabel("-");
    private final JLabel timeHallValueLabel = new JLabel("-");
    private final JLabel peopleValueLabel = new JLabel("-");
    private final JLabel seatsValueLabel = new JLabel("-");
    private final JLabel rawPriceValueLabel = new JLabel("0원");

    private JPanel discountRowPanel;
    private final JLabel discountTitleLabel = new JLabel("할인");
    private final JLabel discountValueLabel = new JLabel("0원");

    private final JLabel finalPriceValueLabel = new JLabel("0원");

    public BookingConfirmPanel(
            Runnable onEditSeats,
            Consumer<SeatSelectionResult> onProceedPayment
    ) {
        this.onEditSeats = onEditSeats;
        this.onProceedPayment = onProceedPayment;

        createPanel();
    }

    /**
     * SeatPanel에서 '내용 확인' 버튼 클릭 시 호출하여 데이터 바인딩
     */
    public void setBookingData(SeatSelectionResult result) {
        this.currentResult = result;
        if (result == null) {
            return;
        }

        MovieSummary movie = result.movie();
        ShowtimeSummary showtime = result.showtime();

        // 1. 영화 포스터 및 메타 정보
        if (movie != null) {
            movieTitleLabel.setText(movie.title());
            movieMetaLabel.setText(
                    movie.rating() + "  /  " + movie.genre() + "  /  " + movie.runtimeMinutes() + "분"
            );
            setScaledPoster(posterLabel, movie.posterRef(), 76, 108);
        } else if (showtime != null) {
            movieTitleLabel.setText(showtime.title());
            movieMetaLabel.setText("");
            posterLabel.setIcon(null);
        }

        // 2. 관람일 & 상영 시간(종료 시간 및 익일 표기 포함)
        if (showtime != null) {
            LocalDateTime start = showtime.startsAt();
            int runtime = (movie != null && movie.runtimeMinutes() > 0) ? movie.runtimeMinutes() : 120;
            LocalDateTime end = start.plusMinutes(runtime);

            dateValueLabel.setText(start.toLocalDate().format(DATE_FORMAT));

            String endPrefix = end.toLocalDate().isAfter(start.toLocalDate()) ? "익일 " : "";
            String timeText = start.format(TIME_FORMAT) + " ~ " + endPrefix + end.format(TIME_FORMAT)
                    + "  /  " + showtime.auditoriumName();
            timeHallValueLabel.setText(timeText);
        }

        // 3. 관람 인원
        List<String> peopleParts = new ArrayList<>();
        if (result.adultCount() > 0) peopleParts.add("일반 " + result.adultCount() + "명");
        if (result.youthCount() > 0) peopleParts.add("청소년 " + result.youthCount() + "명");
        if (result.seniorCount() > 0) peopleParts.add("경로 " + result.seniorCount() + "명");
        if (result.preferentialCount() > 0) peopleParts.add("우대 " + result.preferentialCount() + "명");
        peopleValueLabel.setText(String.join("  /  ", peopleParts));

        // 4. 좌석
        seatsValueLabel.setText(String.join(", ", result.selectedSeats()));

        // 5. 관람 금액 / 할인 / 최종 금액
        int rawPrice = result.totalPrice() + result.discountAmount();
        rawPriceValueLabel.setText(String.format("%,d원", rawPrice));

        if (result.discountAmount() > 0) {
            discountRowPanel.setVisible(true);
            String desc = result.discountDescription();
            if (desc != null && !desc.isBlank()) {
                // "심야 할인 2,400원 적용" -> 라벨 제목 정리
                String cleanTitle = desc.replaceAll("\\s*[0-9,]+원\\s*적용", "").trim();
                discountTitleLabel.setText(cleanTitle.isEmpty() ? "할인 적용" : cleanTitle);
            } else {
                discountTitleLabel.setText("할인 적용");
            }
            discountValueLabel.setText(String.format("-%,d원", result.discountAmount()));
        } else {
            discountRowPanel.setVisible(false);
        }

        finalPriceValueLabel.setText(String.format("%,d원", result.totalPrice()));

        revalidate();
        repaint();
    }

    // =====================================================
    // 레이아웃 구성
    // =====================================================

    private void createPanel() {
        setLayout(new BorderLayout(0, 16));
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        add(createHeaderBar(), BorderLayout.NORTH);

        // 중앙 카드 배치 래퍼
        JPanel centerWrapper = new JPanel(new GridBagLayout());
        centerWrapper.setOpaque(false);
        centerWrapper.add(createConfirmCard());

        add(centerWrapper, BorderLayout.CENTER);
    }

    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel title = new JLabel("예매 내용 확인");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subtitle = new JLabel("선택한 영화와 관람 정보를 확인해 주세요.");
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
            if (i == 2) {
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

    private JPanel createConfirmCard() {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(Color.WHITE);
        card.setPreferredSize(new Dimension(560, 550));
        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(24, 28, 24, 28)
        ));

        // 1. 상단 영화 포스터 + 제목/메타
        JPanel movieHeader = new JPanel(new BorderLayout(16, 0));
        movieHeader.setOpaque(false);
        movieHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        movieHeader.setMaximumSize(new Dimension(Integer.MAX_VALUE, 112));

        posterLabel.setPreferredSize(new Dimension(76, 108));
        posterLabel.setMinimumSize(new Dimension(76, 108));
        posterLabel.setHorizontalAlignment(SwingConstants.CENTER);
        posterLabel.setOpaque(true);
        posterLabel.setBackground(UI.COLOR_DISABLED_BTN);

        JPanel movieText = new JPanel();
        movieText.setLayout(new BoxLayout(movieText, BoxLayout.Y_AXIS));
        movieText.setOpaque(false);

        movieTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 20));
        movieTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        movieTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieMetaLabel.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        movieMetaLabel.setForeground(UI.COLOR_TEXT_SUB);
        movieMetaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieText.add(Box.createVerticalStrut(6));
        movieText.add(movieTitleLabel);
        movieText.add(Box.createVerticalStrut(6));
        movieText.add(movieMetaLabel);

        movieHeader.add(posterLabel, BorderLayout.WEST);
        movieHeader.add(movieText, BorderLayout.CENTER);

        card.add(movieHeader);
        card.add(Box.createVerticalStrut(14));

        // 2. 상세 정보 행 리스트
        card.add(createInfoRow("관람일", dateValueLabel, true));
        card.add(createInfoRow("상영 시간", timeHallValueLabel, true));
        card.add(createInfoRow("관람 인원", peopleValueLabel, true));
        card.add(createInfoRow("좌석", seatsValueLabel, true));
        card.add(createInfoRow("관람 금액", rawPriceValueLabel, true));

        discountRowPanel = createDynamicRow(discountTitleLabel, discountValueLabel, true);
        card.add(discountRowPanel);

        card.add(Box.createVerticalStrut(8));

        // 3. 최종 금액 강조 박스
        JPanel finalPriceBox = new JPanel(new BorderLayout());
        finalPriceBox.setBackground(UI.COLOR_SELECTED_BTN);
        finalPriceBox.setBorder(new EmptyBorder(14, 16, 14, 16));
        finalPriceBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        finalPriceBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));

        JLabel finalTitle = new JLabel("최종 금액");
        finalTitle.setFont(new Font(UI.FONT, Font.BOLD, 14));
        finalTitle.setForeground(UI.COLOR_TEXT_MAIN);

        finalPriceValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 20));
        finalPriceValueLabel.setForeground(UI.COLOR_RED_BTN);
        finalPriceValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        finalPriceBox.add(finalTitle, BorderLayout.WEST);
        finalPriceBox.add(finalPriceValueLabel, BorderLayout.EAST);

        card.add(finalPriceBox);
        card.add(Box.createVerticalStrut(22));

        // 4. 하단 좌측 정렬 버튼 영역 ('좌석 수정', '모의 결제로 이동')
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttonRow.setOpaque(false);
        buttonRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttonRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));

        JButton editSeatButton = new JButton("좌석 수정");
        editSeatButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        editSeatButton.setBackground(Color.WHITE);
        editSeatButton.setForeground(UI.COLOR_TEXT_MAIN);
        editSeatButton.setFocusPainted(false);
        editSeatButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        editSeatButton.setPreferredSize(new Dimension(96, 40));
        editSeatButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        editSeatButton.addActionListener(e -> {
            if (onEditSeats != null) {
                onEditSeats.run();
            }
        });

        JButton proceedButton = new JButton("결제하기");
        proceedButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        proceedButton.setBackground(UI.COLOR_RED_BTN);
        proceedButton.setForeground(Color.WHITE);
        proceedButton.setFocusPainted(false);
        proceedButton.setBorderPainted(false);
        proceedButton.setPreferredSize(new Dimension(142, 40));
        proceedButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        proceedButton.addActionListener(e -> {
            if (onProceedPayment != null && currentResult != null) {
                onProceedPayment.accept(currentResult);
            }
        });

        buttonRow.add(editSeatButton);
        buttonRow.add(proceedButton);

        card.add(buttonRow);

        return card;
    }

    private JPanel createInfoRow(String titleText, JLabel valueLabel, boolean topBorder) {
        JLabel titleLabel = new JLabel(titleText);
        return createDynamicRow(titleLabel, valueLabel, topBorder);
    }

    private JPanel createDynamicRow(JLabel titleLabel, JLabel valueLabel, boolean topBorder) {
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