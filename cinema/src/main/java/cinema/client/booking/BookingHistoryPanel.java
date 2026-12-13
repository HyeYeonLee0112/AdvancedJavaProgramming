package cinema.client.booking;

import cinema.client.UI;
import cinema.client.booking.PaymentPanel.PaymentResult;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.dto.movie.ShowtimeSummary;
import cinema.client.transport.BookingClient;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.MyBookingsResult;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public class BookingHistoryPanel extends JPanel {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");
    
    private final BookingClient bookingClient;
    private final Supplier<String> sessionTokenSupplier;
    private final Runnable onSessionExpired;
    private final List<BookingSummary> bookings = new ArrayList<>();

    // 좌측 테이블
    private DefaultTableModel tableModel;
    private JTable bookingTable;
    private JLabel statusBannerLabel;

    // 우측 선택 요약 UI
    private final JLabel selectedMovieTitleLabel = new JLabel("예매를 선택해 주세요");
    private final JLabel selectedShowtimeLabel = new JLabel("-");
    private final JLabel selectedSeatsLabel = new JLabel("-");
    private final JLabel selectedPaymentLabel = new JLabel("-");

    private final JButton detailButton = new JButton("상세 보기");
    private final JButton cancelButton = new JButton("예매 취소");

    private boolean isRequestInFlight = false;

    public BookingHistoryPanel(
            BookingClient bookingClient,
            Supplier<String> sessionTokenSupplier,
            Runnable onSessionExpired
    ) {
        this.bookingClient = bookingClient;
        this.sessionTokenSupplier = sessionTokenSupplier;
        this.onSessionExpired = onSessionExpired;
        createPanel();
    }

    public void loadMyBookings() {
        loadMyBookings(null);
    }

    private void loadMyBookings(String keepBookingNumber) {
        String token = sessionTokenSupplier.get();
        if (token == null || token.isBlank()) {
            clearBookings();
            return;
        }
        if (isRequestInFlight) {
            return;
        }
        setBusy(true, "예매 내역을 불러오는 중입니다...");

        new SwingWorker<MyBookingsResult, Void>() {
            @Override
            protected MyBookingsResult doInBackground() {
                return bookingClient.listMyBookings(token);
            }

            @Override
            protected void done() {
                setBusy(false, null);
                MyBookingsResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = MyBookingsResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = MyBookingsResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                if (!result.success()) {
                    if (result.errorCode() == BookingErrorCode.SESSION_EXPIRED) {
                        clearBookings();
                        JOptionPane.showMessageDialog(
                                BookingHistoryPanel.this,
                                "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.",
                                "세션 만료",
                                JOptionPane.WARNING_MESSAGE
                        );
                        if (onSessionExpired != null) {
                            onSessionExpired.run();
                        }
                        return;
                    }
                    showErrorDialog("예매 내역 조회 실패", toErrorMessage(result.errorCode()));
                    return;
                }

                bookings.clear();
                bookings.addAll(result.bookings());

                int selectIndex = 0;
                if (keepBookingNumber != null) {
                    for (int i = 0; i < bookings.size(); i++) {
                        if (keepBookingNumber.equals(bookings.get(i).bookingNumber())) {
                            selectIndex = i;
                            break;
                        }
                    }
                }
                refreshTable(selectIndex);
            }
        }.execute();
    }

    public void clearBookings() {
        bookings.clear();
        tableModel.setRowCount(0);
        if (statusBannerLabel != null) {
            statusBannerLabel.setText(" ");
        }
        updateSummaryPanel(null);
    }

    // =====================================================
    // 레이아웃 구성
    // =====================================================

    private void createPanel() {
        setLayout(new BorderLayout(0, 16));
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        add(createHeaderBar(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);

        body.add(createTableCard(), BorderLayout.CENTER);
        body.add(createRightSummaryCard(), BorderLayout.EAST);

        add(body, BorderLayout.CENTER);
        updateSummaryPanel(null);
    }
    
    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel title = new JLabel("예매 내역");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel subtitle = new JLabel("예매를 조회하거나 취소할 수 있습니다.");
        subtitle.setFont(UI.FONT_BODY);
        subtitle.setForeground(UI.COLOR_TEXT_SUB);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(4));
        titleBox.add(subtitle);

        statusBannerLabel = new JLabel(" ");
        statusBannerLabel.setFont(UI.FONT_BODY);
        statusBannerLabel.setForeground(UI.COLOR_TEXT_SUB);

        header.add(titleBox, BorderLayout.WEST);
        header.add(statusBannerLabel, BorderLayout.EAST);
        return header;
    }

    // =====================================================
    // 좌측 JTable 영역
    // =====================================================

    private JPanel createTableCard() {
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(Color.WHITE);
        card.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));

        String[] columns = {"예매번호", "영화", "상영일", "시간", "인원", "상태"};
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        bookingTable = new JTable(tableModel);
        bookingTable.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        bookingTable.setForeground(UI.COLOR_TEXT_MAIN);
        bookingTable.setBackground(Color.WHITE);
        bookingTable.setRowHeight(44);
        bookingTable.setShowVerticalLines(false);
        bookingTable.setShowHorizontalLines(true);
        bookingTable.setGridColor(UI.COLOR_BORDER);
        bookingTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bookingTable.setSelectionBackground(UI.COLOR_SELECTED_BTN);
        bookingTable.setSelectionForeground(UI.COLOR_TEXT_MAIN);
        bookingTable.setFocusable(false);

        // 헤더 스타일
        JTableHeader header = bookingTable.getTableHeader();
        header.setFont(new Font(UI.FONT, Font.BOLD, 12));
        header.setForeground(UI.COLOR_TEXT_SUB);
        header.setBackground(new Color(241, 244, 248));
        header.setPreferredSize(new Dimension(0, 40));
        header.setReorderingAllowed(false);
        header.setBorder(new MatteBorder(0, 0, 1, 0, UI.COLOR_BORDER));

        DefaultTableCellRenderer headerRenderer = new DefaultTableCellRenderer();
        headerRenderer.setHorizontalAlignment(SwingConstants.LEFT);
        headerRenderer.setBackground(new Color(241, 244, 248));
        headerRenderer.setForeground(UI.COLOR_TEXT_SUB);
        headerRenderer.setFont(new Font(UI.FONT, Font.BOLD, 12));
        headerRenderer.setBorder(new EmptyBorder(0, 14, 0, 14));
        header.setDefaultRenderer(headerRenderer);

        // 셀 렌더러 (예매번호 볼드, 취소 완료 색상 구분)
        DefaultTableCellRenderer cellRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable table, Object value, boolean isSelected,
                    boolean hasFocus, int row, int column
            ) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setBorder(new EmptyBorder(0, 14, 0, 14));

                if (column == 0) {
                    setFont(new Font(UI.FONT, Font.BOLD, 13));
                } else {
                    setFont(new Font(UI.FONT, Font.PLAIN, 13));
                }

                if (column == 5 && "취소 완료".equals(String.valueOf(value))) {
                    setForeground(UI.COLOR_TEXT_SUB);
                } else {
                    setForeground(UI.COLOR_TEXT_MAIN);
                }

                if (isSelected) {
                    setBackground(UI.COLOR_SELECTED_BTN);
                } else {
                    setBackground(Color.WHITE);
                }
                return this;
            }
        };

        for (int i = 0; i < bookingTable.getColumnCount(); i++) {
            bookingTable.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }
        
        bookingTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = bookingTable.getSelectedRow();
                if (row >= 0 && row < bookings.size()) {
                    updateSummaryPanel(bookings.get(row));
                } else {
                    updateSummaryPanel(null);
                }
            }
        });

        JScrollPane scrollPane = new JScrollPane(bookingTable);
        scrollPane.setBorder(null);
        scrollPane.getViewport().setBackground(Color.WHITE);

        card.add(scrollPane, BorderLayout.CENTER);
        return card;
    }

    private JPanel createRightSummaryCard() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(Color.WHITE);
        panel.setPreferredSize(new Dimension(295, 0));
        panel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(20, 20, 20, 20)
        ));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);

        JLabel sectionTitle = new JLabel("선택한 예매");
        sectionTitle.setFont(UI.FONT_SUBTITLE);
        sectionTitle.setForeground(UI.COLOR_TEXT_MAIN);
        sectionTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        selectedMovieTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 18));
        selectedMovieTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        selectedMovieTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        selectedShowtimeLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        selectedShowtimeLabel.setForeground(UI.COLOR_TEXT_MAIN);
        selectedShowtimeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        selectedSeatsLabel.setFont(UI.FONT_BODY);
        selectedSeatsLabel.setForeground(UI.COLOR_TEXT_SUB);
        selectedSeatsLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        selectedPaymentLabel.setFont(new Font(UI.FONT, Font.BOLD, 13));
        selectedPaymentLabel.setForeground(UI.COLOR_TEXT_MAIN);
        selectedPaymentLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        top.add(sectionTitle);
        top.add(Box.createVerticalStrut(18));
        top.add(selectedMovieTitleLabel);
        top.add(Box.createVerticalStrut(8));
        top.add(selectedShowtimeLabel);
        top.add(Box.createVerticalStrut(4));
        top.add(selectedSeatsLabel);
        top.add(Box.createVerticalStrut(14));
        top.add(selectedPaymentLabel);

        JPanel bottomRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bottomRow.setOpaque(false);

        detailButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        detailButton.setBackground(Color.WHITE);
        detailButton.setForeground(UI.COLOR_TEXT_MAIN);
        detailButton.setFocusPainted(false);
        detailButton.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        detailButton.setPreferredSize(new Dimension(88, 38));
        detailButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        detailButton.addActionListener(e -> {
            BookingSummary selected = getSelectedBooking();
            if (selected != null) {
                openBookingDetail(selected.bookingNumber());
            }
        });

        cancelButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        cancelButton.setBackground(UI.COLOR_RED_BTN);
        cancelButton.setForeground(Color.WHITE);
        cancelButton.setFocusPainted(false);
        cancelButton.setBorderPainted(false);
        cancelButton.setPreferredSize(new Dimension(88, 38));
        cancelButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        cancelButton.addActionListener(e -> {
            BookingSummary selected = getSelectedBooking();
            if (selected != null && selected.status() == BookingStatus.ACTIVE) {
                confirmAndCancelBooking(selected);
            }
        });

        bottomRow.add(detailButton);
        bottomRow.add(cancelButton);

        panel.add(top, BorderLayout.NORTH);
        panel.add(bottomRow, BorderLayout.SOUTH);

        return panel;
    }

    private void refreshTable(int selectIndex) {
        tableModel.setRowCount(0);

        for (BookingSummary item : bookings) {
            String dateStr = item.startsAt() != null ? item.startsAt().toLocalDate().format(DATE_FORMAT) : "-";
            String timeStr = item.startsAt() != null ? item.startsAt().format(TIME_FORMAT) : "-";
            AudienceCounts aud = item.audience();
            int totalPeople = aud != null
                    ? (aud.general() + aud.youth() + aud.senior() + aud.preferential())
                    : 0;
            String statusText = item.status() == BookingStatus.CANCELLED ? "취소 완료" : "예매 완료";

            tableModel.addRow(new Object[]{
                    item.bookingNumber(),
                    item.movieTitle(),
                    dateStr,
                    timeStr,
                    totalPeople + "명",
                    statusText
            });
        }

        if (bookings.isEmpty()) {
            statusBannerLabel.setText("예매 내역이 없습니다.");
            updateSummaryPanel(null);
        } else {
            statusBannerLabel.setText("총 " + bookings.size() + "건");
            int safeIndex = (selectIndex >= 0 && selectIndex < bookings.size()) ? selectIndex : 0;
            bookingTable.setRowSelectionInterval(safeIndex, safeIndex);
        }
    }

    private void updateSummaryPanel(BookingSummary item) {
        if (item == null) {
            selectedMovieTitleLabel.setText(bookings.isEmpty() ? "예매 내역이 없습니다" : "예매를 선택해 주세요");
            selectedShowtimeLabel.setText(bookings.isEmpty() ? "예매한 영화가 있으면 이곳에 표시됩니다." : "왼쪽 목록에서 예매 내역을 선택하면");
            selectedSeatsLabel.setText(bookings.isEmpty() ? " " : "상세 요약 정보가 여기에 표시됩니다.");
            selectedPaymentLabel.setText(" ");
            detailButton.setEnabled(false);
            cancelButton.setEnabled(false);
            cancelButton.setBackground(UI.COLOR_DISABLED_BTN);
            return;
        }

        selectedMovieTitleLabel.setText(item.movieTitle());

        if (item.startsAt() != null) {
            String dateStr = item.startsAt().toLocalDate().format(DATE_FORMAT);
            String timeStr = item.startsAt().format(TIME_FORMAT);
            selectedShowtimeLabel.setText(dateStr + "  /  " + timeStr + "  /  " + item.auditoriumName());
        } else {
            selectedShowtimeLabel.setText(item.auditoriumName());
        }

        String seatsText = item.seats().stream()
                .map(BookedSeat::seatName)
                .collect(Collectors.joining(", "));
        selectedSeatsLabel.setText(seatsText.isEmpty() ? "-" : seatsText);

        boolean isCancelled = item.status() == BookingStatus.CANCELLED;
        selectedPaymentLabel.setText(isCancelled ? "상태: 취소 완료" : "상태: 예매 완료 (상세 보기에서 결제정보 확인)");

        detailButton.setEnabled(!isRequestInFlight);
        if (isCancelled || isRequestInFlight) {
            cancelButton.setEnabled(false);
            cancelButton.setBackground(UI.COLOR_DISABLED_BTN);
        } else {
            cancelButton.setEnabled(true);
            cancelButton.setBackground(UI.COLOR_RED_BTN);
        }
    }

    private BookingSummary getSelectedBooking() {
        int row = bookingTable.getSelectedRow();
        if (row < 0 || row >= bookings.size()) {
            return null;
        }
        return bookings.get(row);
    }

    private void openBookingDetail(String bookingNumber) {
        String token = sessionTokenSupplier.get();
        if (token == null || token.isBlank()) {
            handleSessionExpired();
            return;
        }
        if (isRequestInFlight) {
            return;
        }
        setBusy(true, "상세 정보를 조회하는 중입니다...");

        new SwingWorker<BookingDetailResult, Void>() {
            @Override
            protected BookingDetailResult doInBackground() {
                return bookingClient.getMyBooking(token, bookingNumber);
            }

            @Override
            protected void done() {
                setBusy(false, bookings.isEmpty() ? "예매 내역이 없습니다." : "총 " + bookings.size() + "건");
                BookingDetailResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                if (!result.success()) {
                    if (result.errorCode() == BookingErrorCode.SESSION_EXPIRED) {
                        handleSessionExpired();
                        return;
                    }
                    showErrorDialog("상세 조회 실패", toErrorMessage(result.errorCode()));
                    if (result.errorCode() == BookingErrorCode.BOOKING_NOT_FOUND) {
                        loadMyBookings();
                    }
                    return;
                }

                Window owner = SwingUtilities.getWindowAncestor(BookingHistoryPanel.this);
                BookingDetailPanel dialog = new BookingDetailPanel(owner, result.booking());
                dialog.setVisible(true);
            }
        }.execute();
    }

    private void confirmAndCancelBooking(BookingSummary item) {
        String showtimeText = item.startsAt() != null
                ? item.startsAt().toLocalDate().format(DATE_FORMAT) + "  " + item.startsAt().format(TIME_FORMAT)
                : "";
        String seatsText = item.seats().stream()
                .map(BookedSeat::seatName)
                .collect(Collectors.joining(", "));
        AudienceCounts aud = item.audience();
        int totalPeople = aud != null
                ? (aud.general() + aud.youth() + aud.senior() + aud.preferential())
                : 0;

        JPanel messagePanel = new JPanel();
        messagePanel.setLayout(new BoxLayout(messagePanel, BoxLayout.Y_AXIS));
        messagePanel.setOpaque(false);
        messagePanel.setBorder(new EmptyBorder(6, 4, 8, 16));

        JLabel heading = new JLabel("이 예매를 취소할까요?");
        heading.setFont(new Font(UI.FONT, Font.BOLD, 18));
        heading.setForeground(UI.COLOR_TEXT_MAIN);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel infoLine = new JLabel(item.movieTitle() + "  /  " + showtimeText + "  /  " + item.auditoriumName());
        infoLine.setFont(new Font(UI.FONT, Font.BOLD, 13));
        infoLine.setForeground(UI.COLOR_TEXT_MAIN);
        infoLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel seatLine = new JLabel(totalPeople + "명  (" + seatsText + ")");
        seatLine.setFont(UI.FONT_BODY);
        seatLine.setForeground(UI.COLOR_TEXT_MAIN);
        seatLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel guideLine = new JLabel("선택한 예매의 모든 좌석이 취소됩니다.");
        guideLine.setFont(UI.FONT_BODY);
        guideLine.setForeground(UI.COLOR_TEXT_SUB);
        guideLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        messagePanel.add(heading);
        messagePanel.add(Box.createVerticalStrut(10));
        messagePanel.add(infoLine);
        messagePanel.add(Box.createVerticalStrut(4));
        messagePanel.add(seatLine);
        messagePanel.add(Box.createVerticalStrut(6));
        messagePanel.add(guideLine);

        Object[] options = {"돌아가기", "예매 취소"};
        int choice = JOptionPane.showOptionDialog(
                this,
                messagePanel,
                "예매 취소 확인",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                options,
                options[0]
        );

        if (choice == 1) {
            executeCancelBooking(item.bookingNumber());
        }
    }

    private void executeCancelBooking(String bookingNumber) {
        String token = sessionTokenSupplier.get();
        if (token == null || token.isBlank()) {
            handleSessionExpired();
            return;
        }
        if (isRequestInFlight) {
            return;
        }
        setBusy(true, "예매를 취소하는 중입니다...");

        new SwingWorker<CancelBookingResult, Void>() {
            @Override
            protected CancelBookingResult doInBackground() {
                return bookingClient.cancelBooking(token, bookingNumber);
            }

            @Override
            protected void done() {
                setBusy(false, bookings.isEmpty() ? "예매 내역이 없습니다." : "총 " + bookings.size() + "건");
                CancelBookingResult result;
                try {
                    result = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    result = CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                if (result.success()) {
                    JOptionPane.showMessageDialog(
                            BookingHistoryPanel.this,
                            "예매가 취소되었습니다.",
                            "예매 취소 완료",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                    loadMyBookings(bookingNumber);
                    return;
                }

                if (result.errorCode() == BookingErrorCode.SESSION_EXPIRED) {
                    handleSessionExpired();
                    return;
                }

                if (result.errorCode() == BookingErrorCode.NETWORK_ERROR
                        || result.errorCode() == BookingErrorCode.REQUEST_TIMEOUT) {
                    verifyCancelAfterTimeout(token, bookingNumber);
                    return;
                }

                showErrorDialog("예매 취소 실패", toErrorMessage(result.errorCode()));
                if (result.errorCode() == BookingErrorCode.BOOKING_NOT_FOUND
                        || result.errorCode() == BookingErrorCode.SHOWTIME_CLOSED) {
                    loadMyBookings(bookingNumber);
                }
            }
        }.execute();
    }

    private void verifyCancelAfterTimeout(String token, String bookingNumber) {
        setBusy(true, "취소 처리 여부를 다시 확인하는 중입니다...");

        new SwingWorker<BookingDetailResult, Void>() {
            @Override
            protected BookingDetailResult doInBackground() {
                return bookingClient.getMyBooking(token, bookingNumber);
            }

            @Override
            protected void done() {
                setBusy(false, bookings.isEmpty() ? "예매 내역이 없습니다." : "총 " + bookings.size() + "건");
                BookingDetailResult detailResult;
                try {
                    detailResult = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    detailResult = BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
                } catch (ExecutionException e) {
                    detailResult = BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
                }

                if (detailResult.success()
                        && detailResult.booking().summary().status() == BookingStatus.CANCELLED) {
                    JOptionPane.showMessageDialog(
                            BookingHistoryPanel.this,
                            "예매 취소가 정상적으로 완료된 것을 확인했습니다.",
                            "예매 취소 확인",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                    loadMyBookings(bookingNumber);
                    return;
                }

                if (!detailResult.success() && detailResult.errorCode() == BookingErrorCode.SESSION_EXPIRED) {
                    handleSessionExpired();
                    return;
                }

                showErrorDialog(
                        "취소 결과 미확인",
                        "서버 응답 지연으로 취소 완료 여부를 확정하지 못했습니다.\n목록을 새로고침한 뒤 상태를 확인해 주세요."
                );
                loadMyBookings(bookingNumber);
            }
        }.execute();
    }

    private void setBusy(boolean busy, String bannerText) {
        isRequestInFlight = busy;
        if (bannerText != null && statusBannerLabel != null) {
            statusBannerLabel.setText(bannerText);
        }
        updateSummaryPanel(getSelectedBooking());
    }

    private void handleSessionExpired() {
        clearBookings();
        JOptionPane.showMessageDialog(
                this,
                "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.",
                "세션 만료",
                JOptionPane.WARNING_MESSAGE
        );
        if (onSessionExpired != null) {
            onSessionExpired.run();
        }
    }

    private void showErrorDialog(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.WARNING_MESSAGE);
    }

    private String toErrorMessage(BookingErrorCode errorCode) {
        if (errorCode == null) {
            return "요청을 처리하지 못했습니다.";
        }
        return switch (errorCode) {
            case SESSION_EXPIRED -> "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.";
            case BOOKING_NOT_FOUND -> "해당 예매 내역을 찾을 수 없습니다.";
            case SHOWTIME_CLOSED -> "이미 상영이 시작된 회차는 취소할 수 없습니다.";
            case NETWORK_ERROR -> "서버와 연결할 수 없습니다.";
            case REQUEST_TIMEOUT -> "서버 응답 시간이 초과되었습니다.";
            default -> "요청을 처리하는 중 오류가 발생했습니다.";
        };
    }
}