package cinema.client.booking;

import cinema.client.auth.UI;
import cinema.client.booking.PaymentPanel.PaymentResult;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.dto.movie.ShowtimeSummary;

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

    public static class BookingRecord {
        private final PaymentResult paymentResult;
        private boolean canceled;

        public BookingRecord(PaymentResult paymentResult) {
            this.paymentResult = paymentResult;
            this.canceled = false;
        }

        public PaymentResult paymentResult() {
            return paymentResult;
        }

        public boolean isCanceled() {
            return canceled;
        }

        public void cancel() {
            this.canceled = true;
        }

        public String statusText() {
            return canceled ? "취소 완료" : "예매 완료";
        }
    }

    private final BiConsumer<Long, List<String>> onReleaseSeats;
    private final List<BookingRecord> records = new ArrayList<>();

    // 좌측 테이블
    private DefaultTableModel tableModel;
    private JTable bookingTable;

    // 우측 선택 요약 UI
    private final JLabel selectedMovieTitleLabel = new JLabel("예매를 선택해 주세요");
    private final JLabel selectedShowtimeLabel = new JLabel("-");
    private final JLabel selectedSeatsLabel = new JLabel("-");
    private final JLabel selectedPaymentLabel = new JLabel("-");

    private final JButton detailButton = new JButton("상세 보기");
    private final JButton cancelButton = new JButton("예매 취소");

    public BookingHistoryPanel(BiConsumer<Long, List<String>> onReleaseSeats) {
        this.onReleaseSeats = onReleaseSeats;
        createPanel();
    }

    /**
     * PaymentPanel에서 결제 완료 시 호출하여 내역에 추가
     */
    public void addBooking(PaymentResult paymentResult) {
        if (paymentResult == null) {
            return;
        }
        BookingRecord record = new BookingRecord(paymentResult);
        records.add(0, record); // 최신 예매가 맨 위로 오도록 추가
        refreshTable(0);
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

        JLabel subtitle = new JLabel("로그인한 회원의 예매를 조회하거나 취소할 수 있습니다.");
        subtitle.setFont(UI.FONT_BODY);
        subtitle.setForeground(UI.COLOR_TEXT_SUB);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(4));
        titleBox.add(subtitle);

        header.add(titleBox, BorderLayout.WEST);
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
                if (row >= 0 && row < records.size()) {
                    updateSummaryPanel(records.get(row));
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

    // =====================================================
    // 우측 선택한 예매 요약 패널
    // =====================================================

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

        // 하단 버튼 영역 ('상세 보기', '예매 취소')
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
            BookingRecord selected = getSelectedRecord();
            if (selected != null) {
                showDetailDialogShell(selected);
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
            BookingRecord selected = getSelectedRecord();
            if (selected != null && !selected.isCanceled()) {
                confirmAndCancelBooking(selected);
            }
        });

        bottomRow.add(detailButton);
        bottomRow.add(cancelButton);

        panel.add(top, BorderLayout.NORTH);
        panel.add(bottomRow, BorderLayout.SOUTH);

        return panel;
    }

    // =====================================================
    // 데이터 갱신 & 취소 확인(JOptionPane) & 상세보기(JDialog 껍데기)
    // =====================================================

    private void refreshTable(int selectIndex) {
        tableModel.setRowCount(0);

        for (BookingRecord record : records) {
            PaymentResult pay = record.paymentResult();
            SeatSelectionResult sel = pay.selection();
            ShowtimeSummary st = sel != null ? sel.showtime() : null;

            String movieTitle = "-";
            if (sel != null && sel.movie() != null) {
                movieTitle = sel.movie().title();
            } else if (st != null) {
                movieTitle = st.title();
            }

            String dateStr = st != null ? st.startsAt().toLocalDate().format(DATE_FORMAT) : "-";
            String timeStr = st != null ? st.startsAt().format(TIME_FORMAT) : "-";
            int totalPeople = sel != null
                    ? (sel.adultCount() + sel.youthCount() + sel.seniorCount() + sel.preferentialCount())
                    : 0;

            tableModel.addRow(new Object[]{
                    pay.bookingNumber(),
                    movieTitle,
                    dateStr,
                    timeStr,
                    totalPeople + "명",
                    record.statusText()
            });
        }

        if (!records.isEmpty() && selectIndex >= 0 && selectIndex < records.size()) {
            bookingTable.setRowSelectionInterval(selectIndex, selectIndex);
        } else {
            updateSummaryPanel(null);
        }
    }

    private void updateSummaryPanel(BookingRecord record) {
        if (record == null) {
            selectedMovieTitleLabel.setText("예매를 선택해 주세요");
            selectedShowtimeLabel.setText("왼쪽 목록에서 예매 내역을 선택하면");
            selectedSeatsLabel.setText("상세 요약 정보가 여기에 표시됩니다.");
            selectedPaymentLabel.setText(" ");
            detailButton.setEnabled(false);
            cancelButton.setEnabled(false);
            cancelButton.setBackground(UI.COLOR_DISABLED_BTN);
            return;
        }

        PaymentResult pay = record.paymentResult();
        SeatSelectionResult sel = pay.selection();
        ShowtimeSummary st = sel != null ? sel.showtime() : null;

        if (sel != null && sel.movie() != null) {
            selectedMovieTitleLabel.setText(sel.movie().title());
        } else if (st != null) {
            selectedMovieTitleLabel.setText(st.title());
        }

        if (st != null) {
            String dateStr = st.startsAt().toLocalDate().format(DATE_FORMAT);
            String timeStr = st.startsAt().format(TIME_FORMAT);
            selectedShowtimeLabel.setText(dateStr + "  /  " + timeStr + "  /  " + st.auditoriumName());
        }

        if (sel != null) {
            selectedSeatsLabel.setText(String.join(", ", sel.selectedSeats()));
        }

        selectedPaymentLabel.setText(
                String.format("%,d원  /  %s 시연", pay.paidAmount(), pay.paymentMethod())
        );

        detailButton.setEnabled(true);
        if (record.isCanceled()) {
            cancelButton.setEnabled(false);
            cancelButton.setBackground(UI.COLOR_DISABLED_BTN);
        } else {
            cancelButton.setEnabled(true);
            cancelButton.setBackground(UI.COLOR_RED_BTN);
        }
    }

    private BookingRecord getSelectedRecord() {
        int row = bookingTable.getSelectedRow();
        if (row < 0 || row >= records.size()) {
            return null;
        }
        return records.get(row);
    }

    private void confirmAndCancelBooking(BookingRecord record) {
        PaymentResult pay = record.paymentResult();
        SeatSelectionResult sel = pay.selection();
        ShowtimeSummary st = sel != null ? sel.showtime() : null;

        String movieTitle = (sel != null && sel.movie() != null)
                ? sel.movie().title()
                : (st != null ? st.title() : "-");
        String showtimeText = st != null
                ? st.startsAt().toLocalDate().format(DATE_FORMAT) + "  " + st.startsAt().format(TIME_FORMAT)
                : "";
        String seatsText = sel != null ? String.join(", ", sel.selectedSeats()) : "";

        JPanel messagePanel = new JPanel();
        messagePanel.setLayout(new BoxLayout(messagePanel, BoxLayout.Y_AXIS));
        messagePanel.setOpaque(false);
        messagePanel.setBorder(new EmptyBorder(6, 4, 8, 16));

        JLabel heading = new JLabel("이 예매를 취소할까요?");
        heading.setFont(new Font(UI.FONT, Font.BOLD, 18));
        heading.setForeground(UI.COLOR_TEXT_MAIN);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel infoLine = new JLabel(movieTitle + "  /  " + showtimeText);
        infoLine.setFont(new Font(UI.FONT, Font.BOLD, 13));
        infoLine.setForeground(UI.COLOR_TEXT_MAIN);
        infoLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel guideLine = new JLabel("취소하면 " + seatsText + " 좌석을 다시 선택할 수 있습니다.");
        guideLine.setFont(UI.FONT_BODY);
        guideLine.setForeground(UI.COLOR_TEXT_SUB);
        guideLine.setAlignmentX(Component.LEFT_ALIGNMENT);

        messagePanel.add(heading);
        messagePanel.add(Box.createVerticalStrut(10));
        messagePanel.add(infoLine);
        messagePanel.add(Box.createVerticalStrut(4));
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
            record.cancel();

            // 해당 회차의 좌석 다시 선택 가능하도록 복구
            if (st != null && sel != null && onReleaseSeats != null) {
                onReleaseSeats.accept(st.showtimeId(), sel.selectedSeats());
            }

            int currentRow = bookingTable.getSelectedRow();
            refreshTable(currentRow);
        }
    }

    /**
     * 상세 보기 JDialog 껍데기 (추후 구현)
     */
    private void showDetailDialogShell(BookingRecord record) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, "예매 상세 정보", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(420, 320);
        dialog.setLocationRelativeTo(this);
        dialog.setLayout(new BorderLayout());

        JLabel placeholder = new JLabel(
                "예매번호 " + record.paymentResult().bookingNumber() + " 상세 화면 (추후 구현)",
                SwingConstants.CENTER
        );
        placeholder.setFont(UI.FONT_BODY);
        dialog.add(placeholder, BorderLayout.CENTER);

        dialog.setVisible(true);
    }
}