package cinema.client.booking;

import cinema.client.UI;
import cinema.client.booking.PaymentPanel.PaymentResult;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;
import cinema.dto.booking.BookingDetail;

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

public class BookingCompletePanel extends JPanel {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    private final Runnable onViewHistory;
    private final Runnable onBookAnotherMovie;

    // 상단 예매번호
    private final JLabel bookingNumberValueLabel = new JLabel("DEMO-001");

    // 영화 정보 영역
    private final JLabel posterLabel = new JLabel();
    private final JLabel movieTitleLabel = new JLabel("-");
    private final JLabel movieMetaLabel = new JLabel("-");

    // 상세 내역 값 라벨
    private final JLabel dateValueLabel = new JLabel("-");
    private final JLabel timeHallValueLabel = new JLabel("-");
    private final JLabel peopleValueLabel = new JLabel("-");
    private final JLabel seatsValueLabel = new JLabel("-");
    private final JLabel paymentMethodValueLabel = new JLabel("-");
    private final JLabel rawPriceValueLabel = new JLabel("0원");

    private JPanel discountRowPanel;
    private final JLabel discountTitleLabel = new JLabel("할인");
    private final JLabel discountValueLabel = new JLabel("0원");

    private final JLabel finalPriceValueLabel = new JLabel("0원");

    public BookingCompletePanel(
            Runnable onViewHistory,
            Runnable onBookAnotherMovie
    ) {
        this.onViewHistory = onViewHistory;
        this.onBookAnotherMovie = onBookAnotherMovie;

        createPanel();
    }

    /**
     * PaymentPanel에서 결제 완료 시 호출하여 데이터 바인딩
     */
    public void setCompleteData(PaymentResult paymentResult) {
        if (paymentResult == null) {
            return;
        }

        SeatSelectionResult selection = paymentResult.selection();
        BookingDetail detail = paymentResult.detail();

        if (detail != null) {
            BookingDetail.BookingSummary summary = detail.summary();
            bookingNumberValueLabel.setText(summary.bookingNumber());
            paymentMethodValueLabel.setText(formatPaymentMethod(detail.paymentMethod()) + "  /  모의 결제");

            movieTitleLabel.setText(summary.movieTitle());
            if (detail.rating() != null && !detail.rating().isBlank()) {
                String genreText = (selection != null && selection.movie() != null)
                        ? selection.movie().genre() + "  /  "
                        : "";
                movieMetaLabel.setText(detail.rating() + "  /  " + genreText + detail.runtimeMinutes() + "분");
            } else {
                movieMetaLabel.setText(detail.runtimeMinutes() + "분");
            }

            if (selection != null && selection.movie() != null) {
                setScaledPoster(posterLabel, selection.movie().posterRef(), 76, 108);
            } else {
                posterLabel.setIcon(null);
            }

            LocalDateTime start = summary.startsAt();
            int runtime = detail.runtimeMinutes() > 0 ? detail.runtimeMinutes() : 120;
            LocalDateTime end = start.plusMinutes(runtime);

            dateValueLabel.setText(start.toLocalDate().format(DATE_FORMAT));
            String endPrefix = end.toLocalDate().isAfter(start.toLocalDate())
                    ? end.toLocalDate().format(DATE_FORMAT) + " "
                    : "";
            timeHallValueLabel.setText(
                    start.format(TIME_FORMAT) + " ~ " + endPrefix + end.format(TIME_FORMAT)
                            + "  /  " + summary.auditoriumName()
            );

            List<String> peopleParts = new ArrayList<>();
            if (summary.audience().general() > 0) peopleParts.add("일반 " + summary.audience().general() + "명");
            if (summary.audience().youth() > 0) peopleParts.add("청소년 " + summary.audience().youth() + "명");
            if (summary.audience().senior() > 0) peopleParts.add("경로 " + summary.audience().senior() + "명");
            if (summary.audience().preferential() > 0) peopleParts.add("우대 " + summary.audience().preferential() + "명");
            peopleValueLabel.setText(String.join("  /  ", peopleParts));

            List<String> seatNames = summary.seats().stream()
                    .map(BookingDetail.BookedSeat::seatName)
                    .toList();
            seatsValueLabel.setText(String.join(", ", seatNames));

            rawPriceValueLabel.setText(String.format("%,d원", detail.priceQuote().baseAmount()));
            if (detail.priceQuote().discountAmount() > 0) {
                discountRowPanel.setVisible(true);
                int rate = detail.priceQuote().discountRate();
                discountTitleLabel.setText(rate > 0 ? "할인 (" + rate + "%)" : "할인 적용");
                discountValueLabel.setText(String.format("-%,d원", detail.priceQuote().discountAmount()));
            } else {
                discountRowPanel.setVisible(false);
            }
            finalPriceValueLabel.setText(String.format("%,d원", detail.priceQuote().totalAmount()));

            revalidate();
            repaint();
            return;
        }

        bookingNumberValueLabel.setText(paymentResult.bookingNumber());
        paymentMethodValueLabel.setText(paymentResult.paymentMethod() + "  /  모의 결제");
        if (selection == null) {
            return;
        }
        // (기존 fallback 코드 그대로 유지)

        MovieSummary movie = selection.movie();
        ShowtimeSummary showtime = selection.showtime();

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

        // 2. 관람일 & 상영 시간
        if (showtime != null) {
            LocalDateTime start = showtime.startsAt();
            int runtime = (movie != null && movie.runtimeMinutes() > 0) ? movie.runtimeMinutes() : 120;
            LocalDateTime end = start.plusMinutes(runtime);

            dateValueLabel.setText(start.toLocalDate().format(DATE_FORMAT));

            String endPrefix = end.toLocalDate().isAfter(start.toLocalDate())
                    ? end.toLocalDate().format(DATE_FORMAT) + " "
                    : "";
            String timeText = start.format(TIME_FORMAT) + " ~ " + endPrefix + end.format(TIME_FORMAT)
                    + "  /  " + showtime.auditoriumName();
            timeHallValueLabel.setText(timeText);
        }

        // 3. 관람 인원
        List<String> peopleParts = new ArrayList<>();
        if (selection.adultCount() > 0) peopleParts.add("일반 " + selection.adultCount() + "명");
        if (selection.youthCount() > 0) peopleParts.add("청소년 " + selection.youthCount() + "명");
        if (selection.seniorCount() > 0) peopleParts.add("경로 " + selection.seniorCount() + "명");
        if (selection.preferentialCount() > 0) peopleParts.add("우대 " + selection.preferentialCount() + "명");
        peopleValueLabel.setText(String.join("  /  ", peopleParts));

        // 4. 좌석
        seatsValueLabel.setText(String.join(", ", selection.selectedSeats()));

        // 5. 관람 금액 / 할인 / 최종 금액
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

        finalPriceValueLabel.setText(String.format("%,d원", paymentResult.paidAmount()));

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

        JPanel centerWrapper = new JPanel(new GridBagLayout());
        centerWrapper.setOpaque(false);
        centerWrapper.add(createCompleteCard());

        add(centerWrapper, BorderLayout.CENTER);
    }

    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel title = new JLabel("예매가 완료되었습니다");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subtitle = new JLabel("예매 내역에서 좌석과 금액을 다시 확인할 수 있습니다.");
        subtitle.setFont(UI.FONT_BODY);
        subtitle.setForeground(UI.COLOR_TEXT_SUB);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(4));
        titleBox.add(subtitle);

        header.add(titleBox, BorderLayout.WEST);

        return header;
    }

    private JPanel createCompleteCard() {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setOpaque(true);
        card.setBackground(Color.WHITE);
        card.setPreferredSize(new Dimension(560, 565));
        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(18, 28, 18, 28)
        ));

        // 1. 최상단 예매번호 행
        JPanel bookingNoRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        bookingNoRow.setOpaque(false);
        bookingNoRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        bookingNoRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));

        JLabel bookingNoTitle = new JLabel("예매번호  ");
        bookingNoTitle.setFont(new Font(UI.FONT, Font.BOLD, 14));
        bookingNoTitle.setForeground(UI.COLOR_RED_BTN);

        bookingNumberValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 15));
        bookingNumberValueLabel.setForeground(UI.COLOR_RED_BTN);

        bookingNoRow.add(bookingNoTitle);
        bookingNoRow.add(bookingNumberValueLabel);

        card.add(bookingNoRow);
        card.add(Box.createVerticalStrut(12));

        // 2. 영화 포스터 + 제목/메타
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
        card.add(Box.createVerticalStrut(10));

        // 3. 상세 정보 행 리스트
        card.add(createInfoRow("관람일", dateValueLabel, true));
        card.add(createInfoRow("상영 시간", timeHallValueLabel, true));
        card.add(createInfoRow("관람 인원", peopleValueLabel, true));
        card.add(createInfoRow("좌석", seatsValueLabel, true));
        card.add(createInfoRow("결제수단", paymentMethodValueLabel, true));
        card.add(createInfoRow("관람 금액", rawPriceValueLabel, true));

        discountRowPanel = createDynamicRow(discountTitleLabel, discountValueLabel, true);
        card.add(discountRowPanel);

        card.add(Box.createVerticalStrut(6));

        // 4. 최종 금액 강조 박스
        JPanel finalPriceBox = new JPanel(new BorderLayout());
        finalPriceBox.setBackground(UI.COLOR_SELECTED_BTN);
        finalPriceBox.setBorder(new EmptyBorder(12, 16, 12, 16));
        finalPriceBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        finalPriceBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));

        JLabel finalTitle = new JLabel("최종 금액");
        finalTitle.setFont(new Font(UI.FONT, Font.BOLD, 14));
        finalTitle.setForeground(UI.COLOR_TEXT_MAIN);

        finalPriceValueLabel.setFont(new Font(UI.FONT, Font.BOLD, 20));
        finalPriceValueLabel.setForeground(UI.COLOR_RED_BTN);
        finalPriceValueLabel.setHorizontalAlignment(SwingConstants.RIGHT);

        finalPriceBox.add(finalTitle, BorderLayout.WEST);
        finalPriceBox.add(finalPriceValueLabel, BorderLayout.EAST);

        card.add(finalPriceBox);
        card.add(Box.createVerticalStrut(14));

        // 5. 하단 좌측 정렬 버튼 ('예매 내역 보기', '다른 영화 예매')
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttonRow.setOpaque(false);
        buttonRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttonRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));

        JButton historyButton = new JButton("예매 내역 보기");
        historyButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        historyButton.setBackground(UI.COLOR_RED_BTN);
        historyButton.setForeground(Color.WHITE);
        historyButton.setFocusPainted(false);
        historyButton.setBorderPainted(false);
        historyButton.setPreferredSize(new Dimension(126, 40));
        historyButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        historyButton.addActionListener(e -> {
            if (onViewHistory != null) {
                onViewHistory.run();
            }
        });

        JButton otherMovieButton = new JButton("다른 영화 예매");
        otherMovieButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        otherMovieButton.setBackground(Color.WHITE);
        otherMovieButton.setForeground(UI.COLOR_TEXT_MAIN);
        otherMovieButton.setFocusPainted(false);
        otherMovieButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        otherMovieButton.setPreferredSize(new Dimension(126, 40));
        otherMovieButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        otherMovieButton.addActionListener(e -> {
            if (onBookAnotherMovie != null) {
                onBookAnotherMovie.run();
            }
        });

        buttonRow.add(historyButton);
        buttonRow.add(otherMovieButton);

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
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));

        if (topBorder) {
            row.setBorder(new CompoundBorder(
                    new MatteBorder(1, 0, 0, 0, UI.COLOR_BORDER),
                    new EmptyBorder(7, 2, 7, 2)
            ));
        } else {
            row.setBorder(new EmptyBorder(5, 2, 7, 2));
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
    
    private static String formatPaymentMethod(cinema.dto.booking.PaymentMethod method) {
        if (method == null) {
            return "카드";
        }
        return switch (method) {
            case CARD -> "카드";
            case BANK_TRANSFER -> "무통장입금";
            case SAMSUNG_PAY -> "삼성페이";
            case KAKAO_PAY -> "카카오페이";
        };
    }
}