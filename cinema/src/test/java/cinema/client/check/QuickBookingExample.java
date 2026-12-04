package cinema.client.check;

import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import cinema.dto.movie.TimeBand;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Point;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.LongConsumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;

// 빠른예매 화면에서 날짜별 회차를 조회하고 좌석 화면에 넘길 회차 번호를 확인함
public final class QuickBookingExample extends JPanel {
    private static final ZoneId CINEMA_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_LABEL = DateTimeFormatter.ofPattern("M.d (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_LABEL = DateTimeFormatter.ofPattern("HH:mm");
    private static final Color BACKGROUND = new Color(244, 246, 249);
    private static final Color BORDER = new Color(222, 227, 234);
    private static final Color MUTED = new Color(89, 99, 115);
    private static final Color PRIMARY = new Color(190, 40, 58);

    private final MovieClient movieClient;
    private final LongConsumer openSeats;
    private final JPanel schedule = new JPanel();
    private final JScrollPane scheduleScroll = new JScrollPane(schedule);
    private final JLabel scheduleStatus = new JLabel("회차를 불러오는 중…");
    private final JButton refreshButton = new JButton("다시 조회");
    private final JLabel selectedMovie = new JLabel("회차를 선택해 주세요");
    private final JLabel selectedDate = new JLabel();
    private final JLabel selectedTime = new JLabel();
    private final JLabel selectedHall = new JLabel();
    private final JButton seatButton = new JButton("좌석 선택");
    private ButtonGroup showtimeButtons = new ButtonGroup();
    private LocalDate selectedDateValue;

    // 날짜를 연달아 골랐을 때 마지막 조회의 응답만 화면에 표시함
    private SwingWorker<ShowtimeListResult, Void> activeLoad;

    // 좌석 화면을 연결할 때 서버에서 받은 screenings.screening_id를 그대로 넘김
    private ShowtimeSummary selectedShowtime;

    // 기존 앱과 같은 FlatLaf를 적용하고 실제 소켓 클라이언트로 별도 예제 창을 엶
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            FlatLightLaf.setup();
            UIManager.put("defaultFont", new Font("Malgun Gothic", Font.PLAIN, 14));

            JFrame window = new JFrame("빠른예매 예제");
            window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            window.setContentPane(new QuickBookingExample(new SocketMovieClient(),
                    LocalDate.now(CINEMA_ZONE), showtimeId -> JOptionPane.showMessageDialog(
                            window, "좌석 화면에 전달할 회차 번호는 " + showtimeId + "입니다.",
                            "좌석 선택 연결 예제", JOptionPane.INFORMATION_MESSAGE)));
            window.setMinimumSize(new Dimension(980, 540));
            window.pack();
            window.setLocationRelativeTo(null);
            window.setVisible(true);
        });
    }

    // 날짜 선택과 회차 목록을 왼쪽에, 현재 선택 내역을 오른쪽에 배치함
    QuickBookingExample(MovieClient movieClient, LocalDate today, LongConsumer openSeats) {
        super(new BorderLayout(0, 20));
        this.movieClient = movieClient;
        this.openSeats = openSeats;
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(24, 26, 24, 26));
        setPreferredSize(new Dimension(1060, 680));

        JPanel columns = new JPanel(new BorderLayout(16, 0));
        columns.setOpaque(false);
        columns.add(createSchedulePanel(today), BorderLayout.CENTER);
        columns.add(createSelectionPanel(), BorderLayout.EAST);
        add(heading("빠른예매", 26), BorderLayout.NORTH);
        add(columns, BorderLayout.CENTER);
        loadShowtimes(today);
    }

    // 오늘·내일·모레의 날짜 버튼과 스크롤 가능한 회차 목록을 구성함
    private JPanel createSchedulePanel(LocalDate today) {
        JPanel panel = createCard(12);
        JPanel filters = new JPanel(new BorderLayout(0, 12));
        filters.setOpaque(false);

        JPanel dateRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        dateRow.setOpaque(false);
        dateRow.add(heading("관람일", 14));
        ButtonGroup dateButtons = new ButtonGroup();
        String[] dayNames = {"오늘", "내일", "모레"};
        for (int offset = 0; offset < dayNames.length; offset++) {
            LocalDate date = today.plusDays(offset);
            JToggleButton button = new JToggleButton(dayNames[offset] + "  " + date.format(DATE_LABEL));
            dateButtons.add(button);
            button.setSelected(offset == 0);
            button.addActionListener(event -> loadShowtimes(date));
            dateRow.add(button);
        }

        JPanel statusRow = new JPanel(new BorderLayout(10, 0));
        statusRow.setOpaque(false);
        statusRow.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        scheduleStatus.setForeground(MUTED);
        refreshButton.addActionListener(event -> loadShowtimes(selectedDateValue));
        statusRow.add(scheduleStatus, BorderLayout.CENTER);
        statusRow.add(refreshButton, BorderLayout.EAST);
        filters.add(dateRow, BorderLayout.NORTH);
        filters.add(statusRow, BorderLayout.SOUTH);

        schedule.setLayout(new BoxLayout(schedule, BoxLayout.Y_AXIS));
        schedule.setBackground(Color.WHITE);
        scheduleScroll.setBorder(BorderFactory.createEmptyBorder());
        scheduleScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scheduleScroll.getVerticalScrollBar().setUnitIncrement(24);
        panel.add(filters, BorderLayout.NORTH);
        panel.add(scheduleScroll, BorderLayout.CENTER);
        return panel;
    }

    // 선택한 회차의 영화, 날짜, 시간, 상영관을 보여주고 선택된 번호를 다음 화면에 전달함
    private JPanel createSelectionPanel() {
        JPanel panel = createCard(18);
        panel.setPreferredSize(new Dimension(250, 0));

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.add(heading("선택 내역", 17));
        content.add(Box.createVerticalStrut(18));
        selectedMovie.putClientProperty("html.disable", true);
        selectedMovie.setAlignmentX(LEFT_ALIGNMENT);
        selectedMovie.setFont(selectedMovie.getFont().deriveFont(Font.BOLD, 14f));
        content.add(selectedMovie);
        content.add(Box.createVerticalStrut(12));
        for (JLabel label : List.of(selectedDate, selectedTime, selectedHall)) {
            label.setForeground(MUTED);
            label.setAlignmentX(LEFT_ALIGNMENT);
            content.add(label);
            content.add(Box.createVerticalStrut(8));
        }

        seatButton.setBackground(PRIMARY);
        seatButton.setForeground(Color.WHITE);
        seatButton.setPreferredSize(new Dimension(0, 42));
        seatButton.setEnabled(false);
        seatButton.addActionListener(event -> {
            ShowtimeSummary showtime = selectedShowtime;
            boolean hasSelection = showtime != null;
            if (hasSelection) {
                openSeats.accept(showtime.showtimeId());
            }
        });

        panel.add(content, BorderLayout.CENTER);
        panel.add(seatButton, BorderLayout.SOUTH);
        return panel;
    }

    // 선택한 날짜의 전체 영화 회차를 요청하고 이전 날짜의 목록과 선택을 지움
    private void loadShowtimes(LocalDate date) {
        selectedDateValue = date;
        SwingWorker<ShowtimeListResult, Void> previousLoad = activeLoad;
        activeLoad = null;
        boolean hasPreviousLoad = previousLoad != null;
        if (hasPreviousLoad) {
            previousLoad.cancel(true);
        }

        showSelection(null);
        showtimeButtons = new ButtonGroup();
        schedule.removeAll();
        refreshSchedule();
        scheduleStatus.setText("회차를 불러오는 중…");
        refreshButton.setEnabled(false);

        activeLoad = new SwingWorker<>() {
            // 소켓을 기다리는 동안 화면이 멈추지 않도록 별도 작업 스레드에서 요청함
            @Override
            protected ShowtimeListResult doInBackground() {
                return movieClient.listShowtimes(new ShowtimeQuery(null, date, TimeBand.ALL));
            }

            // 현재 날짜를 조회한 작업만 성공이나 실패 결과를 화면에 반영함
            @Override
            protected void done() {
                boolean isCurrentLoad = activeLoad == this;
                if (!isCurrentLoad) {
                    return;
                }

                try {
                    showSchedule(get());
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    scheduleStatus.setText("회차 조회가 중단됐습니다.");
                } catch (ExecutionException error) {
                    scheduleStatus.setText("회차를 불러오지 못했습니다.");
                } finally {
                    activeLoad = null;
                    refreshButton.setEnabled(true);
                }
            }
        };
        activeLoad.execute();
    }

    // 서버에 받은 회차 순서를 유지하면서 영화마다 회차를 한곳에 모음
    private void showSchedule(ShowtimeListResult result) {
        boolean failed = !result.success();
        if (failed) {
            scheduleStatus.setText(errorMessage(result.errorCode()));
            return;
        }

        List<ShowtimeSummary> showtimes = result.showtimes();
        boolean isEmpty = showtimes.isEmpty();
        if (isEmpty) {
            scheduleStatus.setText("선택한 날짜에는 상영 회차가 없습니다.");
            return;
        }

        Map<Long, List<ShowtimeSummary>> byMovie = new LinkedHashMap<>();
        for (ShowtimeSummary showtime : showtimes) {
            byMovie.computeIfAbsent(showtime.movieId(), movieId -> new ArrayList<>()).add(showtime);
        }

        for (List<ShowtimeSummary> movieShowtimes : byMovie.values()) {
            schedule.add(createMovieRow(movieShowtimes));
            schedule.add(Box.createVerticalStrut(8));
        }
        scheduleStatus.setText("영화 " + byMovie.size() + "편  ·  회차 " + showtimes.size() + "개");
        refreshSchedule();
    }

    // 영화 제목과 상세 버튼 아래에 상영관별 회차 버튼을 배치함
    private JPanel createMovieRow(List<ShowtimeSummary> movieShowtimes) {
        ShowtimeSummary first = movieShowtimes.getFirst();
        JLabel title = heading("", 16);
        title.putClientProperty("html.disable", true);
        title.setText(first.title());
        title.setToolTipText(first.title());
        JButton movieInfo = new JButton("영화 정보");
        movieInfo.addActionListener(event -> loadMovieDetail(first.movieId(), movieInfo));

        JPanel movieHeader = new JPanel(new BorderLayout(8, 0));
        movieHeader.setOpaque(false);
        movieHeader.add(title, BorderLayout.CENTER);
        movieHeader.add(movieInfo, BorderLayout.EAST);

        int columns = Math.min(3, movieShowtimes.size());
        JPanel sessions = new JPanel(new GridLayout(0, columns, 8, 8));
        sessions.setOpaque(false);
        for (ShowtimeSummary showtime : movieShowtimes) {
            sessions.add(createShowtimeButton(showtime));
        }

        JPanel movie = createCard(12);
        movie.setAlignmentX(LEFT_ALIGNMENT);
        movie.add(movieHeader, BorderLayout.NORTH);
        movie.add(sessions, BorderLayout.CENTER);
        movie.setMaximumSize(new Dimension(Integer.MAX_VALUE, movie.getPreferredSize().height));
        return movie;
    }

    // 날짜가 같고 시작 시각이 같은 회차도 상영관과 회차 번호로 구분함
    private JToggleButton createShowtimeButton(ShowtimeSummary showtime) {
        String availability = switch (showtime.status()) {
            case AVAILABLE -> "잔여 " + showtime.remainingSeats() + "/" + showtime.totalSeats() + "석";
            case CLOSED -> "예매 마감";
            case SOLD_OUT -> "매진";
        };
        boolean available = showtime.status() == ShowtimeStatus.AVAILABLE;
        String start = showtime.startsAt().format(TIME_LABEL);
        JToggleButton button = new JToggleButton(start + "  ·  " + showtime.auditoriumName() + "  ·  " + availability);
        button.setPreferredSize(new Dimension(180, 44));
        button.getAccessibleContext().setAccessibleName(showtime.title() + " " + button.getText());
        button.setEnabled(available);
        button.addActionListener(event -> showSelection(showtime));
        showtimeButtons.add(button);
        return button;
    }

    // 회차가 있을 때만 선택 내역과 좌석 선택 버튼을 활성화함
    private void showSelection(ShowtimeSummary showtime) {
        selectedShowtime = showtime;
        boolean isEmpty = showtime == null;
        if (isEmpty) {
            selectedMovie.setText("회차를 선택해 주세요");
            selectedMovie.setToolTipText(null);
            selectedDate.setText("");
            selectedTime.setText("");
            selectedHall.setText("");
            seatButton.setEnabled(false);
            return;
        }

        selectedMovie.setText(showtime.title());
        selectedMovie.setToolTipText(showtime.title());
        selectedDate.setText(showtime.startsAt().toLocalDate().format(DATE_LABEL));
        selectedTime.setText(showtime.startsAt().format(TIME_LABEL) + " ~ " + showtime.endsAt().format(TIME_LABEL));
        selectedHall.setText(showtime.auditoriumName() + "  ·  잔여 " + showtime.remainingSeats() + "석");
        seatButton.setEnabled(true);
    }

    // 회차의 영화 번호로 S02 상세 정보를 별도 스레드에서 요청함
    private void loadMovieDetail(long movieId, JButton source) {
        source.setEnabled(false);
        new SwingWorker<MovieDetailResult, Void>() {
            // 작업 스레드에서 영화 번호로 상세 API를 호출함
            @Override
            protected MovieDetailResult doInBackground() {
                return movieClient.getMovie(movieId);
            }

            // Swing 화면에 상세 정보나 오류를 표시하고 상세 버튼을 다시 활성화함
            @Override
            protected void done() {
                try {
                    MovieDetailResult result = get();
                    boolean success = result.success();
                    if (success) {
                        showMovieDetail(result.movie());
                    } else {
                        JOptionPane.showMessageDialog(QuickBookingExample.this, errorMessage(result.errorCode()));
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    JOptionPane.showMessageDialog(QuickBookingExample.this, "영화 정보를 불러오지 못했습니다.");
                } finally {
                    source.setEnabled(true);
                }
            }
        }.execute();
    }

    // 상세 응답의 등급, 장르, 상영시간과 줄거리를 표시함
    private void showMovieDetail(MovieDetail movie) {
        var summary = movie.summary();
        String text = "%s  ·  %s  ·  %d분%n%n%s".formatted(
                summary.rating(), summary.genre(), summary.runtimeMinutes(), movie.synopsis());
        JTextArea description = new JTextArea(text, 9, 35);
        description.setEditable(false);
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new JScrollPane(description), summary.title(),
                JOptionPane.PLAIN_MESSAGE);
    }

    // 응답 코드에 따라 재시도할 때 필요한 정보를 한 줄로 표시함
    private static String errorMessage(MovieErrorCode error) {
        return switch (error) {
            case NETWORK_ERROR -> "서버에 연결하지 못했습니다. ServerMain을 확인해 주세요.";
            case REQUEST_TIMEOUT -> "서버 응답이 지연됐습니다. 다시 조회해 주세요.";
            case INVALID_INPUT -> "조회 조건이 올바르지 않습니다.";
            case MOVIE_NOT_FOUND -> "영화 정보를 찾지 못했습니다.";
            case SERVER_ERROR -> "서버에서 조회하지 못했습니다. 잠시 후 다시 시도해 주세요.";
        };
    }

    // 날짜가 바뀌거나 조회 결과가 갱신되면 회차 목록의 맨 위를 표시함
    private void refreshSchedule() {
        schedule.revalidate();
        schedule.repaint();
        scheduleScroll.getViewport().setViewPosition(new Point(0, 0));
    }

    // 선택 영역과 회차 묶음에서 같은 여백과 테두리를 사용함
    private static JPanel createCard(int padding) {
        JPanel card = new JPanel(new BorderLayout(0, 12));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding)));
        return card;
    }

    // 화면 제목과 구역 제목의 굵기만 공통으로 설정함
    private static JLabel heading(String text, int size) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, (float) size));
        return label;
    }
}
