package cinema.client.booking;

import cinema.client.UI;
import cinema.client.transport.MovieClient;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import cinema.dto.movie.TimeBand;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.net.URL;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.LongConsumer;

public class QuickBookingPanel extends JPanel {
    private static final ZoneId CINEMA_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter DATE_FORMAT_2 =
            DateTimeFormatter.ofPattern("yyyy-MM-dd (E)", Locale.KOREAN); // 2026-12-08 (화)
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");
    private final MovieClient movieClient;
    private final List<MovieSummary> movies;
    private final LongConsumer openSeats;
    private LocalDate selectedDate;
    private TimeBand selectedTimeBand = TimeBand.ALL;
    private ShowtimeSummary selectedShowtime;
    private SwingWorker<ShowtimeListResult, Void> activeLoad;
    private final JPanel schedulePanel = new JPanel();
    private final JScrollPane scheduleScroll =
            new JScrollPane(schedulePanel);
    private final JLabel statusLabel = new JLabel("상영 일정을 불러오는 중입니다.");
    private final JLabel selectedTitle = new JLabel("영화를 선택해 주세요.");
    private final JLabel selectedRating = new JLabel("");
    private final JLabel selectedGenre = new JLabel("");
    private final JLabel selectedRuntime = new JLabel("");
    private final JLabel selectedDateLabel = new JLabel("");
    private final JLabel selectedTime = new JLabel("");
    private final JLabel selectedHall = new JLabel("");
    private final JLabel posterLabel = new JLabel();
    private final JButton seatButton = new JButton("좌석 선택");
    private final ButtonGroup showtimeGroup = new ButtonGroup();
    private ButtonGroup dateGroup;
    private JPanel dateButtonPanel;
    private final Map<Long, MovieSummary> movieMap = new HashMap<>();
    private final Map<Long, JToggleButton> showtimeButtonMap =
            new HashMap<>();
    private JPanel selectionPanel;
    
    private JComboBox<String> timeComboBox;
    private final List<LocalDate> availableDates = new ArrayList<>();
    private final List<JToggleButton> dateButtons = new ArrayList<>();
    private Long filterMovieId = null;

    public QuickBookingPanel(
            MovieClient movieClient,
            List<MovieSummary> movies,
            LongConsumer openSeats
    ) {
        this.movieClient = movieClient;
        this.movies = movies == null ? List.of() : new ArrayList<>(movies);
        this.openSeats = openSeats;

        for (MovieSummary movie : this.movies) {
            movieMap.put(movie.movieId(), movie);
        }

        selectedDate = LocalDate.now(CINEMA_ZONE);

        createPanel();
        loadShowtimes(selectedDate);
    }

    // =====================================================
    // 전체 화면
    // =====================================================

    private void createPanel() {

        setLayout(new BorderLayout());
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        JLabel title = new JLabel("빠른예매");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);

        selectionPanel = createSelectionArea();

        add(title, BorderLayout.NORTH);
        add(createScheduleArea(), BorderLayout.CENTER);
    }

    // =====================================================
    // 왼쪽 상영 일정 영역
    // =====================================================

    private JPanel createScheduleArea() {

        JPanel panel = new JPanel(new BorderLayout(0, 14));
        panel.setOpaque(false);

        // 패널 1: 상영일 및 시간대
        JPanel filterPanel = new JPanel(new BorderLayout());
        filterPanel.setBackground(Color.WHITE);
        filterPanel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(16, 18, 16, 18)
        ));

        JPanel filterContainer = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 16, 0)
        );
        filterContainer.setOpaque(false);

        filterContainer.add(createDateSelector());
        filterContainer.add(createTimeSelector());

        statusLabel.setFont(UI.FONT_BODY);
        statusLabel.setForeground(UI.COLOR_TEXT_SUB);

        filterPanel.add(filterContainer, BorderLayout.WEST);
        filterPanel.add(statusLabel, BorderLayout.EAST);

        // 영화 목록
        schedulePanel.setLayout(
                new BoxLayout(schedulePanel, BoxLayout.Y_AXIS)
        );
        schedulePanel.setOpaque(false);

        scheduleScroll.setBorder(null);
        scheduleScroll.setOpaque(false);
        scheduleScroll.getViewport().setOpaque(false);

        scheduleScroll.setHorizontalScrollBarPolicy(
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        );

        scheduleScroll.setVerticalScrollBarPolicy(
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        );

        scheduleScroll.getVerticalScrollBar().setUnitIncrement(20);

        // 하단: 영화 목록 + 고정 선택 내역
        JPanel contentContainer = new JPanel(
                new BorderLayout(14, 0)
        );
        contentContainer.setOpaque(false);

        contentContainer.add(scheduleScroll, BorderLayout.CENTER);
        contentContainer.add(selectionPanel, BorderLayout.EAST);

        panel.add(filterPanel, BorderLayout.NORTH);
        panel.add(contentContainer, BorderLayout.CENTER);

        return panel;
    }

    // =====================================================
    // 상영일 선택
    // =====================================================

    private JPanel createDateSelector() {
        JPanel container = new JPanel(new BorderLayout(12, 0));
        container.setOpaque(false);

        JLabel label = createSectionLabel("상영일");
        
        dateGroup = new ButtonGroup();

        dateButtonPanel = new JPanel(new GridLayout(1, 3, 8, 0));
        dateButtonPanel.setOpaque(false);

        LocalDate today = LocalDate.now(CINEMA_ZONE);
        availableDates.clear();
        dateButtons.clear();

        for (int i = 0; i < 3; i++) {
            LocalDate date = today.plusDays(i);
            availableDates.add(date);

            String text = date.format(DATE_FORMAT);

            JToggleButton button = createFilterButton(text);
            button.setSelected(i == 0);

            dateGroup.add(button);
            dateButtonPanel.add(button);
            dateButtons.add(button);

            button.addActionListener(e -> {
                filterMovieId = null; // 직접 날짜 버튼 클릭 시 전체 영화 기준으로 전환
                loadShowtimes(date);
            });
        }

        container.add(label, BorderLayout.WEST);
        container.add(dateButtonPanel, BorderLayout.CENTER);

        return container;
    }

    // =====================================================
    // 시간대 선택
    // =====================================================

    private JPanel createTimeSelector() {
        JPanel container = new JPanel(new BorderLayout(10, 0));
        container.setOpaque(false);

        JLabel label = createSectionLabel("시간대");

        String[] names = {
                "전체", "오전", "오후", "저녁", "심야"
        };

        TimeBand[] bands = {
                TimeBand.ALL,
                TimeBand.MORNING,
                TimeBand.AFTERNOON,
                TimeBand.EVENING,
                TimeBand.LATE
        };

        timeComboBox = new JComboBox<>(names);

        timeComboBox.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        timeComboBox.setPreferredSize(new Dimension(105, 34));
        timeComboBox.setBackground(Color.WHITE);
        timeComboBox.setForeground(UI.COLOR_TEXT_MAIN);
        timeComboBox.setFocusable(false);
        timeComboBox.setBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true)
        );

        timeComboBox.addActionListener(e -> {
            int index = timeComboBox.getSelectedIndex();

            selectedTimeBand = bands[index];

            if (activeShowtimes != null) {
                displayShowtimes(activeShowtimes);
            }
        });

        container.add(label, BorderLayout.WEST);
        container.add(timeComboBox, BorderLayout.CENTER);

        return container;
    }

    private List<ShowtimeSummary> activeShowtimes = new ArrayList<>();

    // =====================================================
    // 오른쪽 선택 내역
    // =====================================================

    private JPanel createSelectionArea() {
        JPanel panel = new JPanel(new BorderLayout(0, 14));

        panel.setBackground(Color.WHITE);

        panel.setPreferredSize(new Dimension(220, 0));

        panel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(16, 14, 14, 14)
        ));

        JPanel content = new JPanel();
        content.setOpaque(false);

        content.setLayout(
                new BoxLayout(content, BoxLayout.Y_AXIS)
        );

        JLabel title = createSectionLabel("선택 내역");
//        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        posterLabel.setHorizontalAlignment(SwingConstants.CENTER);
//        posterLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        selectedTitle.setFont(new Font(UI.FONT, Font.BOLD, 15));
        selectedTitle.setForeground(UI.COLOR_TEXT_MAIN);
        selectedTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        selectedRating.setFont(UI.FONT_BODY);
        selectedGenre.setFont(UI.FONT_BODY);
        selectedRuntime.setFont(UI.FONT_BODY);

        selectedDateLabel.setFont(UI.FONT_BODY);
        selectedTime.setFont(UI.FONT_BODY);
        selectedHall.setFont(UI.FONT_BODY);

        for (JLabel label : List.of(
                selectedRating,
                selectedGenre,
                selectedRuntime,
                selectedDateLabel,
                selectedTime,
                selectedHall
        )) {
            label.setForeground(UI.COLOR_TEXT_SUB);
            label.setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        content.add(title);
        content.add(Box.createVerticalStrut(18));

        posterLabel.setPreferredSize(new Dimension(115, 160));
        posterLabel.setMaximumSize(new Dimension(115, 160));

        content.add(posterLabel);
        content.add(Box.createVerticalStrut(14));

        content.add(selectedTitle);
        content.add(Box.createVerticalStrut(7));
        
        content.add(selectedRating);
        content.add(Box.createVerticalStrut(4));

        content.add(selectedGenre);
        content.add(Box.createVerticalStrut(4));

        content.add(selectedRuntime);
        content.add(Box.createVerticalStrut(18));

        content.add(createDivider());
        content.add(Box.createVerticalStrut(14));

        content.add(selectedDateLabel);
        content.add(Box.createVerticalStrut(10));

        content.add(selectedTime);
        content.add(Box.createVerticalStrut(10));

        content.add(selectedHall);

        seatButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        seatButton.setBackground(UI.COLOR_DISABLED_BTN);
        seatButton.setForeground(Color.WHITE);
        seatButton.setFocusPainted(false);
        seatButton.setBorderPainted(false);
        seatButton.setPreferredSize(new Dimension(190, 42));
        seatButton.setEnabled(false);
        
        seatButton.addActionListener(e -> {

            if (selectedShowtime != null && openSeats != null) {
                openSeats.accept(selectedShowtime.showtimeId());
            }
        });

        panel.add(content, BorderLayout.CENTER);
        panel.add(seatButton, BorderLayout.SOUTH);
        
        return panel;
    }
    
    

	private JPanel createSelectionInfoRow(String labelText, JLabel valueLabel) {
	
	    JPanel row = new JPanel(new BorderLayout());
	    row.setOpaque(false);
	    row.setAlignmentX(Component.LEFT_ALIGNMENT);
	
	    JLabel label = new JLabel(labelText);
	    label.setFont(UI.FONT_BODY);
	    label.setForeground(UI.COLOR_TEXT_SUB);
	
	    valueLabel.setFont(UI.FONT_BODY);
	    valueLabel.setForeground(UI.COLOR_TEXT_MAIN);
	    valueLabel.setHorizontalAlignment(SwingConstants.RIGHT);
	
	    row.add(label, BorderLayout.WEST);
	    row.add(valueLabel, BorderLayout.EAST);
	
	    return row;
	}

    // =====================================================
    // API 상영 일정 조회
    // =====================================================

    private void loadShowtimes(LocalDate date) {
        selectedDate = date;
        if (activeLoad != null) {
            activeLoad.cancel(true);
        }
        clearSelection();
        schedulePanel.removeAll();
        schedulePanel.revalidate();
        schedulePanel.repaint();
        statusLabel.setText("상영 일정을 불러오는 중입니다.");
        activeLoad = new SwingWorker<>() {
            @Override
            protected ShowtimeListResult doInBackground() {
                return movieClient.listShowtimes(
                        new ShowtimeQuery(null, date, TimeBand.ALL)
                );
            }
            @Override
            protected void done() {
                if (activeLoad != this) {
                    return;
                }
                try {
                    ShowtimeListResult result = get();
                    if (result.success()) {
                        activeShowtimes = new ArrayList<>(
                                result.showtimes()
                        );
                        displayShowtimes(activeShowtimes);
                    } else {
                        statusLabel.setText(
                                errorMessage(result.errorCode())
                        );
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    statusLabel.setText(
                            "상영 일정을 불러오지 못했습니다."
                    );
                } finally {
                    if (activeLoad == this) {
                        activeLoad = null;
                    }
                }
            }
        };
        activeLoad.execute();
    }

    // =====================================================
    // 영화별 상영 일정 표시
    // =====================================================

    private void displayShowtimes(List<ShowtimeSummary> showtimes) {
        schedulePanel.removeAll();
        showtimeButtonMap.clear();
        List<ShowtimeSummary> filtered = new ArrayList<>();
        for (ShowtimeSummary showtime : showtimes) {
            boolean movieMatches = (filterMovieId == null || showtime.movieId() == filterMovieId);
            if (movieMatches && matchesTimeBand(showtime)) {
                filtered.add(showtime);
            }
        }
        Map<Long, List<ShowtimeSummary>> grouped = new LinkedHashMap<>();
        for (ShowtimeSummary showtime : filtered) {
            grouped.computeIfAbsent(
                    showtime.movieId(),
                    key -> new ArrayList<>()
            ).add(showtime);
        }
        if (filtered.isEmpty()) {
            JLabel empty = new JLabel(
                    "해당 시간대에 상영 일정이 없습니다."
            );
            empty.setForeground(UI.COLOR_TEXT_SUB);
            empty.setBorder(new EmptyBorder(25, 5, 25, 5));
            schedulePanel.add(empty);
        } else {
        	for (List<ShowtimeSummary> movieShowtimes : grouped.values()) {
        	    schedulePanel.add(createMovieRow(movieShowtimes));
        	    schedulePanel.add(Box.createVerticalStrut(10));
        	}
        }
        statusLabel.setText(
                "영화 " + grouped.size() + "편  ·  회차 "
                        + filtered.size() + "개"
        );
        schedulePanel.revalidate();
        schedulePanel.repaint();
        scheduleScroll.getViewport().setViewPosition(
                new Point(0, 0)
        );
    }

    // =====================================================
    // 시간대 필터
    // =====================================================

    private boolean matchesTimeBand(ShowtimeSummary showtime) {
        int hour = showtime.startsAt().getHour();
        return switch (selectedTimeBand) { 
            case ALL -> true;
            case MORNING ->
                    hour >= 6 && hour < 12;
            case AFTERNOON ->
                    hour >= 12 && hour < 18;
            case EVENING ->
                    hour >= 18 && hour < 22;
            case LATE ->
                    hour >= 22 || hour < 6;
        };
    }

    // =====================================================
    // 영화 카드
    // =====================================================

    private JPanel createMovieRow(List<ShowtimeSummary> movieShowtimes) {

        ShowtimeSummary first = movieShowtimes.get(0);
        MovieSummary movie = movieMap.get(first.movieId());

        // 영화 카드
        JPanel card = new JPanel(new BorderLayout(14, 0));
        card.setBackground(Color.WHITE);

        card.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true),
                new EmptyBorder(12, 14, 12, 14)
        ));

        // 왼쪽: 영화 포스터
        JLabel poster = new JLabel();
        poster.setPreferredSize(new Dimension(76, 108));
        poster.setMinimumSize(new Dimension(76, 108));
        poster.setHorizontalAlignment(SwingConstants.CENTER);
        poster.setOpaque(true);
        poster.setBackground(UI.COLOR_DISABLED_BTN);

        if (movie != null && movie.posterRef() != null
                && !movie.posterRef().isBlank()) {

            URL url = getClass().getResource(movie.posterRef());

            if (url != null) {
                ImageIcon original = new ImageIcon(url);

                Image scaled = original.getImage().getScaledInstance(
                        76, 108, Image.SCALE_SMOOTH
                );

                poster.setIcon(new ImageIcon(scaled));
            }
        }

        // 오른쪽: 영화 정보
        JPanel infoPanel = new JPanel();
        infoPanel.setOpaque(false);
        infoPanel.setLayout(
                new BoxLayout(infoPanel, BoxLayout.Y_AXIS)
        );

        JLabel title = new JLabel(first.title());
        title.setFont(new Font(UI.FONT, Font.BOLD, 15));
        title.setForeground(UI.COLOR_TEXT_MAIN);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 상영 시간 버튼
        JPanel sessions = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 8, 0)
        );
        sessions.setOpaque(false);
        sessions.setAlignmentX(Component.LEFT_ALIGNMENT);

        for (ShowtimeSummary showtime : movieShowtimes) {
            sessions.add(createShowtimeButton(showtime));
        }

        infoPanel.add(title);
        infoPanel.add(Box.createVerticalStrut(12));
        infoPanel.add(sessions);

        card.add(poster, BorderLayout.WEST);
        card.add(infoPanel, BorderLayout.CENTER);

        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.setMaximumSize(new Dimension(
                Integer.MAX_VALUE,
                card.getPreferredSize().height
        ));

        return card;
    }

    // =====================================================
    // 상영 시간 버튼
    // =====================================================

    private JToggleButton createShowtimeButton(ShowtimeSummary showtime) {
        String start = showtime.startsAt().format(TIME_FORMAT);

        String availability;

        switch (showtime.status()) {
            case AVAILABLE ->
                    availability = showtime.remainingSeats() + "석";
            case CLOSED ->
                    availability = "종료";
            case SOLD_OUT ->
                    availability = "매진";
            default ->
                    availability = "";
        }

        boolean past = showtime.startsAt().isBefore(
                LocalDateTime.now(CINEMA_ZONE)
        );

        boolean available =
                showtime.status() == ShowtimeStatus.AVAILABLE
                        && !past;

        String buttonText = start + "  "
                + showtime.auditoriumName()
                + "  /  " + availability;

        JToggleButton button = new JToggleButton(buttonText) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };

        button.setFont(new Font(UI.FONT, Font.BOLD, 12));
        button.setPreferredSize(new Dimension(138, 38));
        button.setFocusPainted(false);

        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBackground(Color.WHITE);
        button.setForeground(UI.COLOR_TEXT_MAIN);

        button.setBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true)
        );

        button.setEnabled(available);

        if (!available) {
            button.setBackground(UI.COLOR_DISABLED_BTN);
            button.setForeground(UI.COLOR_TEXT_SUB);
        } else {
            button.setCursor(
                    Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            );
        }

        button.addItemListener(e -> {
            if (button.isSelected()) {
                button.setBackground(UI.COLOR_SELECTED_BTN);
                button.setForeground(UI.COLOR_RED_BTN);
                button.setBorder(new LineBorder(UI.COLOR_RED_BTN, 1, true));
            } else {
                button.setBackground(Color.WHITE);
                button.setForeground(UI.COLOR_TEXT_MAIN);
                button.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
            }
        });

        button.addActionListener(e -> {
            if (button.isSelected()) {
                showSelection(showtime);
            }
        });

        showtimeGroup.add(button);
        showtimeButtonMap.put(showtime.showtimeId(), button);

        return button;
    }

    // =====================================================
    // 선택 내역 갱신
    // =====================================================

    private void showSelection(ShowtimeSummary showtime) {
        selectedShowtime = showtime;
        selectedTitle.setText(showtime.title());

        selectedDateLabel.setText(
                "상영일  " + showtime.startsAt()
                        .toLocalDate()
                        .format(DATE_FORMAT_2)
        );

        selectedTime.setText(
                "상영시간  " + showtime.startsAt().format(TIME_FORMAT)
                        + " ~ "
                        + showtime.endsAt().format(TIME_FORMAT)
        );

        selectedHall.setText(
                "상영관  " + showtime.auditoriumName()
        );

        MovieSummary movie = movieMap.get(showtime.movieId());

        if (movie != null) {
            selectedRating.setText("관람등급  " + movie.rating());
            selectedGenre.setText("장르  " + movie.genre());
            selectedRuntime.setText(
                    "러닝타임  " + movie.runtimeMinutes() + "분"
            );

            loadPoster(movie.posterRef());

        } else {
            selectedRating.setText("");
            selectedGenre.setText("");
            selectedRuntime.setText("");
            posterLabel.setIcon(null);
        }

        seatButton.setEnabled(true);
        seatButton.setBackground(UI.COLOR_RED_BTN);
        seatButton.setForeground(Color.WHITE);
    }

    // =====================================================
    // 포스터 로드
    // =====================================================

    private void loadPoster(String posterRef) {

        if (posterRef == null || posterRef.isBlank()) {
            posterLabel.setIcon(null);
            return;
        }

        URL url = getClass().getResource(posterRef);

        if (url == null) {
            posterLabel.setIcon(null);
            return;
        }

        ImageIcon original = new ImageIcon(url);

        Image scaled = original.getImage().getScaledInstance(
                115,
                160,
                Image.SCALE_SMOOTH
        );

        posterLabel.setIcon(new ImageIcon(scaled));
    }

    // =====================================================
    // 선택 초기화
    // =====================================================

    private void clearSelection() {
        selectedShowtime = null;

        selectedTitle.setText("영화를 선택해 주세요.");

        selectedRating.setText("");
        selectedGenre.setText("");
        selectedRuntime.setText("");

        selectedDateLabel.setText("");
        selectedTime.setText("");
        selectedHall.setText("");

        posterLabel.setIcon(null);

        seatButton.setEnabled(false);
        seatButton.setBackground(UI.COLOR_DISABLED_BTN);
        seatButton.setForeground(UI.COLOR_TEXT_SUB);

        showtimeGroup.clearSelection();
    }

    // =====================================================
    // 공통 UI
    // =====================================================

    private JLabel createSectionLabel(String text) {
        JLabel label = new JLabel(text);

        label.setFont(UI.FONT_SUBTITLE);
        label.setForeground(UI.COLOR_TEXT_MAIN);

        return label;
    }

    private JToggleButton createFilterButton(String text) {
    	JToggleButton button = new JToggleButton(
                "<html><center>" + text.replace("\n", "<br>")
                        + "</center></html>"
        ) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                super.paintComponent(g);
            }
        };

        button.setFont(new Font(UI.FONT, Font.BOLD, 12));

        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBackground(Color.WHITE);
        button.setForeground(UI.COLOR_TEXT_MAIN);

        button.setFocusPainted(false);

        button.setBorder(
                new LineBorder(UI.COLOR_BORDER, 1, true)
        );

        button.setPreferredSize(new Dimension(100, 38));

        button.addItemListener(e -> {
            if (button.isSelected()) {
                button.setBackground(UI.COLOR_SELECTED_BTN);
                button.setForeground(UI.COLOR_RED_BTN);
                button.setBorder(new LineBorder(UI.COLOR_RED_BTN, 1, true));

            } else {
                button.setBackground(Color.WHITE);
                button.setForeground(UI.COLOR_TEXT_MAIN);
                button.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
            }
        });

        return button;
    }

    private JSeparator createDivider() {
        JSeparator separator = new JSeparator();
        separator.setForeground(UI.COLOR_BORDER);
        return separator;
    }

    private static String errorMessage(MovieErrorCode error) {

        return switch (error) {
            case NETWORK_ERROR ->
                    "서버에 연결하지 못했습니다.";
            case REQUEST_TIMEOUT ->
                    "서버 응답 시간이 초과되었습니다.";
            case INVALID_INPUT ->
                    "조회 조건이 올바르지 않습니다.";
            case MOVIE_NOT_FOUND ->
                    "영화 정보를 찾을 수 없습니다.";
            case SERVER_ERROR ->
                    "서버 오류가 발생했습니다.";
        };
    }
    public ShowtimeSummary getSelectedShowtime() {
        return selectedShowtime;
    }

    public MovieSummary getSelectedMovie() {
        return selectedShowtime == null ? null : movieMap.get(selectedShowtime.movieId());
    }
    
    public void applyQuickFilter(MovieSummary movie, LocalDate date, TimeBand timeBand) {
        this.filterMovieId = (movie != null) ? movie.movieId() : null;
        this.selectedTimeBand = (timeBand != null) ? timeBand : TimeBand.ALL;

        if (timeComboBox != null) {
            int bandIndex = switch (this.selectedTimeBand) {
                case ALL -> 0;
                case MORNING -> 1;
                case AFTERNOON -> 2;
                case EVENING -> 3;
                case LATE -> 4;
            };
            timeComboBox.setSelectedIndex(bandIndex);
        }

        LocalDate targetDate = (date != null) ? date : LocalDate.now(CINEMA_ZONE);
        for (int i = 0; i < availableDates.size(); i++) {
            if (availableDates.get(i).equals(targetDate)) {
                dateButtons.get(i).setSelected(true);
                break;
            }
        }

        loadShowtimes(targetDate);
    }
}
