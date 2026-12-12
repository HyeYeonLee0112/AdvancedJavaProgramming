package cinema.client.booking;

import cinema.client.UI;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class BookingDetailPanel extends JDialog {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter BOOKED_AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public BookingDetailPanel(Window owner, BookingDetail detail) {
        super(owner, "예매 상세 정보", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(460, 520);
        setResizable(false);
        setLocationRelativeTo(owner);

        JPanel root = new JPanel(new BorderLayout(0, 16));
        root.setBackground(UI.COLOR_BG);
        root.setBorder(new EmptyBorder(20, 24, 20, 24));

        BookingSummary summary = detail.summary();
        PriceQuote quote = detail.priceQuote();
        boolean isCancelled = summary.status() == BookingStatus.CANCELLED;

        // 상단 헤더 (영화 제목 + 상태 배지)
        JPanel header = new JPanel(new BorderLayout(8, 4));
        header.setOpaque(false);

        JLabel titleLabel = new JLabel(summary.movieTitle());
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 20));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);

        JLabel statusLabel = new JLabel(isCancelled ? "취소 완료" : "예매 완료");
        statusLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        statusLabel.setOpaque(true);
        statusLabel.setBorder(new EmptyBorder(4, 10, 4, 10));
        if (isCancelled) {
            statusLabel.setBackground(new Color(235, 238, 242));
            statusLabel.setForeground(UI.COLOR_TEXT_SUB);
        } else {
            statusLabel.setBackground(UI.COLOR_SELECTED_BTN);
            statusLabel.setForeground(UI.COLOR_TEXT_MAIN);
        }

        JLabel subMetaLabel = new JLabel(
                detail.rating() + "  ·  " + detail.runtimeMinutes() + "분"
        );
        subMetaLabel.setFont(UI.FONT_BODY);
        subMetaLabel.setForeground(UI.COLOR_TEXT_SUB);

        JPanel titleTopRow = new JPanel(new BorderLayout());
        titleTopRow.setOpaque(false);
        titleTopRow.add(titleLabel, BorderLayout.WEST);
        titleTopRow.add(statusLabel, BorderLayout.EAST);

        header.add(titleTopRow, BorderLayout.NORTH);
        header.add(subMetaLabel, BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);

        // 중앙 상세 정보 카드
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(Color.WHITE);
        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(16, 18, 16, 18)
        ));

        LocalDateTime startsAt = summary.startsAt();
        LocalDateTime endsAt = startsAt.plusMinutes(detail.runtimeMinutes());
        String endTimeText = endsAt.toLocalDate().equals(startsAt.toLocalDate())
                ? endsAt.format(TIME_FORMAT)
                : endsAt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
        String showtimeText = startsAt.format(DATE_FORMAT) + "  "
                + startsAt.format(TIME_FORMAT) + " ~ " + endTimeText;

        String seatsText = summary.seats().stream()
                .map(BookedSeat::seatName)
                .collect(Collectors.joining(", "));

        addInfoRow(card, "예매번호", summary.bookingNumber(), true);
        addInfoRow(card, "상영관", summary.auditoriumName(), false);
        addInfoRow(card, "상영 일시", showtimeText, false);
        addInfoRow(card, "관람 인원", formatAudience(summary.audience()), false);
        addInfoRow(card, "선택 좌석", seatsText, true);

        JSeparator sep = new JSeparator();
        sep.setForeground(UI.COLOR_BORDER);
        sep.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        card.add(Box.createVerticalStrut(8));
        card.add(sep);
        card.add(Box.createVerticalStrut(12));

        addInfoRow(card, "결제 수단", formatPaymentMethod(detail.paymentMethod()), false);
        addInfoRow(card, "기본 금액", String.format("%,d원", quote.baseAmount()), false);
        if (quote.discountAmount() > 0) {
            addInfoRow(card, "할인 금액", String.format("-%,d원 (%d%%)", quote.discountAmount(), quote.discountRate()), false);
        }
        addInfoRow(card, isCancelled ? "취소된 결제 금액" : "최종 결제 금액", String.format("%,d원", quote.totalAmount()), true);
        addInfoRow(card, "예매 일시", summary.bookedAt().format(BOOKED_AT_FORMAT), false);

        root.add(card, BorderLayout.CENTER);

        // 하단 닫기 버튼
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        bottom.setOpaque(false);

        JButton closeButton = new JButton("닫기");
        closeButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        closeButton.setBackground(UI.COLOR_SELECTED_BTN);
        closeButton.setForeground(UI.COLOR_TEXT_MAIN);
        closeButton.setFocusPainted(false);
        closeButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        closeButton.setPreferredSize(new Dimension(88, 36));
        closeButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeButton.addActionListener(e -> dispose());

        bottom.add(closeButton);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private void addInfoRow(JPanel parent, String labelText, String valueText, boolean boldValue) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));

        JLabel keyLabel = new JLabel(labelText);
        keyLabel.setFont(UI.FONT_BODY);
        keyLabel.setForeground(UI.COLOR_TEXT_SUB);
        keyLabel.setPreferredSize(new Dimension(105, 22));

        JLabel valLabel = new JLabel(valueText);
        valLabel.setFont(new Font(UI.FONT, boldValue ? Font.BOLD : Font.PLAIN, 13));
        valLabel.setForeground(UI.COLOR_TEXT_MAIN);

        row.add(keyLabel, BorderLayout.WEST);
        row.add(valLabel, BorderLayout.CENTER);

        parent.add(row);
        parent.add(Box.createVerticalStrut(4));
    }

    private String formatAudience(AudienceCounts audience) {
        if (audience == null) {
            return "-";
        }
        List<String> parts = new ArrayList<>();
        if (audience.general() > 0) parts.add("일반 " + audience.general() + "명");
        if (audience.youth() > 0) parts.add("청소년 " + audience.youth() + "명");
        if (audience.senior() > 0) parts.add("경로 " + audience.senior() + "명");
        if (audience.preferential() > 0) parts.add("우대 " + audience.preferential() + "명");
        return parts.isEmpty() ? "-" : String.join(", ", parts);
    }

    private String formatPaymentMethod(PaymentMethod method) {
        if (method == null) {
            return "-";
        }
        return switch (method) {
            case CARD -> "신용/체크카드";
            case SAMSUNG_PAY -> "삼성페이";
            case KAKAO_PAY -> "카카오페이";
            case BANK_TRANSFER -> "계좌이체";
        };
    }
}