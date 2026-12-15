package cinema.client.booking;

import cinema.client.UI;
import cinema.client.transport.MovieClient;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import cinema.dto.movie.TimeBand;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.LongConsumer;

// 한 영화의 날짜별 상영 회차를 보여 주고 선택한 회차를 좌석 화면에 전달함
public class SingleMovieBookingPanel extends JPanel {
    private static final ZoneId CINEMA_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_BTN_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter DATE_HEADER_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E) 상영시간", Locale.KOREAN);
    private static final DateTimeFormatter DATE_SELECT_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    private final MovieClient movieClient;
    private final List<MovieSummary> movies;
    private final LongConsumer openSeats;

    private MovieSummary selectedMovie;
    private LocalDate firstDisplayedDate;
    private LocalDate selectedDate;
    private TimeBand selectedTimeBand = TimeBand.ALL;
    private ShowtimeSummary selectedShowtime;

    private List<ShowtimeSummary> activeShowtimes = new ArrayList<>();
    // 화면의 줄거리와 상세 창에서 같은 조회 결과를 사용하도록 영화 번호별로 보관함
    private final Map<Long, MovieDetail> movieDetails = new HashMap<>();

    private SwingWorker<ShowtimeListResult, Void> activeShowtimeLoad;
    private SwingWorker<MovieDetailResult, Void> activeDetailLoad;

    // 상단 필터
    private JComboBox<MovieSummary> movieComboBox;
    private JComboBox<String> timeComboBox;
    private final List<JToggleButton> dateButtons = new ArrayList<>();

    // 좌측 영화 상세 및 상영관별 회차 영역
    private final JLabel moviePosterLabel = new JLabel();
    private final JLabel movieTitleLabel = new JLabel();
    private final JButton movieInfoButton = new JButton("영화 정보");
    private final JLabel movieMetaLabel = new JLabel();
    private final JLabel movieSynopsisLabel = new JLabel();
    private final JLabel scheduleDateTitleLabel = new JLabel();
    private final JPanel auditoriumListPanel = new JPanel();
    private final ButtonGroup showtimeGroup = new ButtonGroup();

    // 우측 선택 내역 영역
    private final JLabel sidePosterLabel = new JLabel();
    private final JLabel sideTitleLabel = new JLabel();
    private final JLabel sideDateLabel = new JLabel("상영일  미선택");
    private final JLabel sideTimeHallLabel = new JLabel("회차  미선택");
    private final JLabel sideSeatLabel = new JLabel("좌석  미선택");
    private final JButton seatButton = new JButton("좌석 선택");

    public SingleMovieBookingPanel(
            MovieClient movieClient,
            List<MovieSummary> movies,
            LongConsumer openSeats
    ) {
        this.movieClient = movieClient;
        this.movies = movies == null ? List.of() : new ArrayList<>(movies);
        this.openSeats = openSeats;
        this.firstDisplayedDate = LocalDate.now(CINEMA_ZONE);
        this.selectedDate = firstDisplayedDate;

        if (!this.movies.isEmpty()) {
            this.selectedMovie = this.movies.get(0);
        }

        createPanel();

        if (selectedMovie != null) {
            selectMovie(selectedMovie);
        }
    }

    // 홈·영화 목록·현재 화면에서 고른 영화를 표시하고 해당 관람일의 회차를 조회함
    public void selectMovie(MovieSummary movie) {
        if (movie == null) {
            return;
        }
        boolean movieChanged = selectedMovie == null || selectedMovie.movieId() != movie.movieId();
        if (movieChanged) {
            // 이전 영화의 관람일이 이어지지 않도록 오늘을 새 영화의 첫 관람일로 설정함
            firstDisplayedDate = LocalDate.now(CINEMA_ZONE);
            selectedDate = firstDisplayedDate;
            for (int i = 0; i < dateButtons.size(); i++) {
                dateButtons.get(i).setText(firstDisplayedDate.plusDays(i).format(DATE_BTN_FORMAT));
            }
            dateButtons.get(0).setSelected(true);
            scheduleDateTitleLabel.setText(selectedDate.format(DATE_HEADER_FORMAT));
        }
        this.selectedMovie = movie;

        if (movieComboBox != null) {
            for (int i = 0; i < movieComboBox.getItemCount(); i++) {
                MovieSummary item = movieComboBox.getItemAt(i);
                if (item != null && item.movieId() == movie.movieId()) {
                    movieComboBox.setSelectedIndex(i);
                    break;
                }
            }
        }

        updateMovieInfoArea(movie);
        updateSideMovieInfo(movie);
        loadShowtimes();
    }

    // =====================================================
    // 전체 레이아웃 구성
    // =====================================================

    private void createPanel() {
        setLayout(new BorderLayout(0, 14));
        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(22, 32, 24, 32));

        // 상단 헤더 + 필터 영역
        JPanel topWrapper = new JPanel(new BorderLayout(0, 14));
        topWrapper.setOpaque(false);
        topWrapper.add(createHeaderBar(), BorderLayout.NORTH);
        topWrapper.add(createFilterBar(), BorderLayout.CENTER);

        // 하단 본문: 좌측(영화정보 + 상영관별 회차) / 우측(선택 내역)
        JPanel bodyWrapper = new JPanel(new BorderLayout(16, 0));
        bodyWrapper.setOpaque(false);
        bodyWrapper.add(createLeftMainArea(), BorderLayout.CENTER);
        bodyWrapper.add(createSelectionArea(), BorderLayout.EAST);

        add(topWrapper, BorderLayout.NORTH);
        add(bodyWrapper, BorderLayout.CENTER);
    }

    // =====================================================
    // 1. 상단 타이틀 & 단계 표시기 (서브타이틀 제거됨)
    // =====================================================

    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel title = new JLabel("영화별 회차");
        title.setFont(UI.FONT_TITLE);
        title.setForeground(UI.COLOR_TEXT_MAIN);

        header.add(title, BorderLayout.WEST);
        header.add(createStepIndicator(), BorderLayout.EAST);

        return header;
    }

    private JPanel createStepIndicator() {
        JPanel stepPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        stepPanel.setOpaque(false);

        String[] steps = {"회차 선택", "인원·좌석", "내용 확인", "결제"};

        for (int i = 0; i < steps.length; i++) {
            JLabel stepLabel = new JLabel(steps[i]);
            if (i == 0) {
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
    // 2. 상단 필터 바 (영화 / 상영일 / 시간대)
    // =====================================================

    private JPanel createFilterBar() {
    	JPanel filterPanel = UI.createCardPanel(14, 18, 14, 18);
    	filterPanel.setLayout(new BorderLayout());

        JPanel leftControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
        leftControls.setOpaque(false);

        // 영화 JComboBox
        JPanel movieBox = new JPanel(new BorderLayout(8, 0));
        movieBox.setOpaque(false);
        JLabel movieLabel = createSectionLabel("영화");

        movieComboBox = new JComboBox<>(movies.toArray(new MovieSummary[0]));
        movieComboBox.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        movieComboBox.setPreferredSize(new Dimension(210, 36));
        movieComboBox.setBackground(Color.WHITE);
        movieComboBox.setForeground(UI.COLOR_TEXT_MAIN);
        movieComboBox.setFocusable(false);
        movieComboBox.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        movieComboBox.addActionListener(e -> {
            MovieSummary chosen = (MovieSummary) movieComboBox.getSelectedItem();
            boolean movieChanged = chosen != null && (selectedMovie == null || chosen.movieId() != selectedMovie.movieId());
            if (movieChanged) {
                selectMovie(chosen);
            }
        });

        movieBox.add(movieLabel, BorderLayout.WEST);
        movieBox.add(movieComboBox, BorderLayout.CENTER);

        // 상영일 버튼 그룹
        JPanel dateBox = new JPanel(new BorderLayout(8, 0));
        dateBox.setOpaque(false);
        JLabel dateLabel = createSectionLabel("상영일");

        JPanel dateBtnGrid = new JPanel(new GridLayout(1, 3, 8, 0));
        dateBtnGrid.setOpaque(false);
        ButtonGroup dateGroup = new ButtonGroup();
        dateButtons.clear();

        for (int i = 0; i < 3; i++) {
            int dayOffset = i;
            LocalDate date = firstDisplayedDate.plusDays(dayOffset);
            JToggleButton btn = createDateButton(date.format(DATE_BTN_FORMAT));
            btn.setSelected(i == 0);
            dateGroup.add(btn);
            dateBtnGrid.add(btn);
            dateButtons.add(btn);

            btn.addActionListener(e -> {
                LocalDate buttonDate = firstDisplayedDate.plusDays(dayOffset);
                boolean dateChanged = !buttonDate.equals(selectedDate);
                if (dateChanged) {
                    selectedDate = buttonDate;
                    scheduleDateTitleLabel.setText(selectedDate.format(DATE_HEADER_FORMAT));
                    loadShowtimes();
                }
            });
        }

        dateBox.add(dateLabel, BorderLayout.WEST);
        dateBox.add(dateBtnGrid, BorderLayout.CENTER);

        // 시간대 JComboBox
        JPanel timeBox = new JPanel(new BorderLayout(8, 0));
        timeBox.setOpaque(false);
        JLabel timeLabel = createSectionLabel("시간대");

        String[] timeNames = {"전체", "오전", "오후", "저녁", "심야"};
        TimeBand[] timeBands = {
                TimeBand.ALL,
                TimeBand.MORNING,
                TimeBand.AFTERNOON,
                TimeBand.EVENING,
                TimeBand.LATE
        };

        timeComboBox = new JComboBox<>(timeNames);
        timeComboBox.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        timeComboBox.setPreferredSize(new Dimension(100, 36));
        timeComboBox.setBackground(Color.WHITE);
        timeComboBox.setForeground(UI.COLOR_TEXT_MAIN);
        timeComboBox.setFocusable(false);
        timeComboBox.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        timeComboBox.addActionListener(e -> {
            int idx = timeComboBox.getSelectedIndex();
            selectedTimeBand = timeBands[idx];
            clearShowtimeSelection();
            if (activeShowtimeLoad != null) {
                return;
            }
            renderAuditoriumShowtimes(activeShowtimes);
        });

        timeBox.add(timeLabel, BorderLayout.WEST);
        timeBox.add(timeComboBox, BorderLayout.CENTER);

        leftControls.add(movieBox);
        leftControls.add(dateBox);
        leftControls.add(timeBox);

        filterPanel.add(leftControls, BorderLayout.WEST);
        return filterPanel;
    }

    // =====================================================
    // 3. 좌측 메인 영역 (영화 정보 + 날짜별 상영관/회차)
    // =====================================================

    private JPanel createLeftMainArea() {
    	JPanel card = UI.createCardPanel();
    	card.setLayout(new BorderLayout(0, 18));

        // 상단: 영화 정보 (포스터 + 제목/메타/한줄줄거리)
        JPanel movieInfoHeader = new JPanel(new BorderLayout(18, 0));
        movieInfoHeader.setOpaque(false);

        moviePosterLabel.setPreferredSize(new Dimension(92, 130));
        moviePosterLabel.setMinimumSize(new Dimension(92, 130));
        moviePosterLabel.setHorizontalAlignment(SwingConstants.CENTER);
        moviePosterLabel.setOpaque(true);
        moviePosterLabel.setBackground(UI.COLOR_DISABLED_BTN);

        JPanel textInfo = new JPanel();
        textInfo.setLayout(new BoxLayout(textInfo, BoxLayout.Y_AXIS));
        textInfo.setOpaque(false);

        movieTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 20));
        movieTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        movieTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieMetaLabel.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        movieMetaLabel.setForeground(UI.COLOR_TEXT_SUB);
        movieMetaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieSynopsisLabel.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        movieSynopsisLabel.setForeground(UI.COLOR_TEXT_MAIN);
        movieSynopsisLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        movieInfoButton.setEnabled(false);
        movieInfoButton.addActionListener(e -> showMovieInfo(movieDetails.get(selectedMovie.movieId())));
        JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleRow.add(movieTitleLabel);
        titleRow.add(Box.createHorizontalStrut(12));
        titleRow.add(movieInfoButton);
        textInfo.add(titleRow);
        textInfo.add(Box.createVerticalStrut(6));
        textInfo.add(movieMetaLabel);
        textInfo.add(Box.createVerticalStrut(12));
        textInfo.add(movieSynopsisLabel);

        movieInfoHeader.add(moviePosterLabel, BorderLayout.WEST);
        movieInfoHeader.add(textInfo, BorderLayout.CENTER);

        // 하단: 날짜 타이틀 + 상영관별 회차 스크롤 영역
        JPanel scheduleContainer = new JPanel(new BorderLayout(0, 12));
        scheduleContainer.setOpaque(false);

        scheduleDateTitleLabel.setText(selectedDate.format(DATE_HEADER_FORMAT));
        scheduleDateTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 16));
        scheduleDateTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);

        ScrollableListPanel scrollableList = new ScrollableListPanel();
        scrollableList.setLayout(new BoxLayout(scrollableList, BoxLayout.Y_AXIS));
        scrollableList.setOpaque(false);

        auditoriumListPanel.setLayout(new BoxLayout(auditoriumListPanel, BoxLayout.Y_AXIS));
        auditoriumListPanel.setOpaque(false);
        scrollableList.add(auditoriumListPanel);

        JScrollPane scrollPane = new JScrollPane(scrollableList);
        scrollPane.setBorder(null);
        scrollPane.setOpaque(false);
        scrollPane.getViewport().setOpaque(false);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);

        scheduleContainer.add(scheduleDateTitleLabel, BorderLayout.NORTH);
        scheduleContainer.add(scrollPane, BorderLayout.CENTER);

        card.add(movieInfoHeader, BorderLayout.NORTH);
        card.add(scheduleContainer, BorderLayout.CENTER);

        return card;
    }

    // =====================================================
    // 4. 우측 선택 내역 패널
    // =====================================================

    private JPanel createSelectionArea() {
    	JPanel panel = UI.createCardPanel(18, 16, 16, 16);
    	panel.setLayout(new BorderLayout(0, 14));
    	panel.setPreferredSize(new Dimension(235, 0));

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        JLabel title = createSectionLabel("선택 내역");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 포스터 + 영화제목/선택정보 가로 배치
        JPanel movieRow = new JPanel(new BorderLayout(12, 0));
        movieRow.setOpaque(false);
        movieRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        movieRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));

        sidePosterLabel.setPreferredSize(new Dimension(64, 92));
        sidePosterLabel.setMinimumSize(new Dimension(64, 92));
        sidePosterLabel.setHorizontalAlignment(SwingConstants.CENTER);
        sidePosterLabel.setOpaque(true);
        sidePosterLabel.setBackground(UI.COLOR_DISABLED_BTN);

        JPanel miniInfo = new JPanel();
        miniInfo.setOpaque(false);
        miniInfo.setLayout(new BoxLayout(miniInfo, BoxLayout.Y_AXIS));

        sideTitleLabel.setFont(new Font(UI.FONT, Font.BOLD, 15));
        sideTitleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        sideTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        sideDateLabel.setFont(UI.FONT_BODY);
        sideDateLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideDateLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        sideTimeHallLabel.setFont(UI.FONT_BODY);
        sideTimeHallLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideTimeHallLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        miniInfo.add(sideTitleLabel);
        miniInfo.add(Box.createVerticalStrut(6));
        miniInfo.add(sideDateLabel);
        miniInfo.add(Box.createVerticalStrut(4));
        miniInfo.add(sideTimeHallLabel);

        movieRow.add(sidePosterLabel, BorderLayout.WEST);
        movieRow.add(miniInfo, BorderLayout.CENTER);

        JSeparator divider = new JSeparator();
        divider.setForeground(UI.COLOR_BORDER);
        divider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        divider.setAlignmentX(Component.LEFT_ALIGNMENT);

        sideSeatLabel.setFont(UI.FONT_BODY);
        sideSeatLabel.setForeground(UI.COLOR_TEXT_SUB);
        sideSeatLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        content.add(title);
        content.add(Box.createVerticalStrut(16));
        content.add(movieRow);
        content.add(Box.createVerticalStrut(18));
        content.add(divider);
        content.add(Box.createVerticalStrut(16));
        content.add(sideSeatLabel);

        seatButton.setFont(new Font(UI.FONT, Font.BOLD, 13));
        seatButton.setBackground(UI.COLOR_DISABLED_BTN);
        seatButton.setForeground(UI.COLOR_TEXT_SUB);
        seatButton.setFocusPainted(false);
        seatButton.setBorderPainted(false);
        seatButton.setPreferredSize(new Dimension(200, 42));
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

    // =====================================================
    // 데이터 조회 및 화면 바인딩
    // =====================================================

    private void updateMovieInfoArea(MovieSummary movie) {
        movieTitleLabel.setText(movie.title());
        movieMetaLabel.setText(
                movie.rating() + "   /   " + movie.genre() + "   /   " + movie.runtimeMinutes() + "분"
        );
        setScaledPoster(moviePosterLabel, movie.posterRef(), 92, 130);

        MovieDetail cachedDetail = movieDetails.get(movie.movieId());
        boolean detailAvailable = cachedDetail != null;
        movieInfoButton.setEnabled(detailAvailable);
        if (detailAvailable) {
            movieSynopsisLabel.setText(formatSynopsisHtml(cachedDetail.synopsis()));
            return;
        }

        movieSynopsisLabel.setText("줄거리를 불러오는 중입니다...");
        if (activeDetailLoad != null) {
            activeDetailLoad.cancel(true);
        }

        long targetId = movie.movieId();
        activeDetailLoad = new SwingWorker<>() {
            @Override
            protected MovieDetailResult doInBackground() {
                return movieClient.getMovie(targetId);
            }

            @Override
            protected void done() {
                // 빠르게 영화를 바꾸어도 이전 조회가 현재 영화의 버튼과 줄거리를 바꾸지 않도록 확인함
                boolean obsolete = isCancelled() || activeDetailLoad != this || selectedMovie.movieId() != targetId;
                if (obsolete) {
                    return;
                }
                try {
                    MovieDetailResult result = get();
                    if (result.success() && result.movie() != null) {
                        MovieDetail detail = result.movie();
                        movieDetails.put(targetId, detail);
                        movieSynopsisLabel.setText(formatSynopsisHtml(detail.synopsis()));
                        movieInfoButton.setEnabled(true);
                    } else {
                        movieSynopsisLabel.setText(errorMessage(result.errorCode()));
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    movieSynopsisLabel.setText("영화 정보를 불러오지 못했습니다.");
                }
            }
        };
        activeDetailLoad.execute();
    }

    // 현재 영화의 상세정보를 열고 창을 닫으면 보던 날짜와 회차로 복귀함
    private void showMovieInfo(MovieDetail detail) {
        MovieSummary movie = detail.summary();
        JPanel content = new JPanel(new BorderLayout(18, 12));
        JLabel poster = new JLabel();
        setScaledPoster(poster, movie.posterRef(), 126, 178);
        content.add(poster, BorderLayout.WEST);

        JPanel description = new JPanel(new BorderLayout(0, 10));
        JPanel facts = new JPanel(new GridLayout(0, 1, 0, 3));
        JLabel title = new JLabel(movie.title());
        title.setFont(UI.FONT_TITLE);
        facts.add(title);
        boolean hasEnglishTitle = movie.englishTitle() != null && !movie.englishTitle().isBlank();
        if (hasEnglishTitle) {
            facts.add(new JLabel(movie.englishTitle()));
        }
        facts.add(new JLabel(movie.genre() + "  /  " + movie.rating() + "  /  " + movie.runtimeMinutes() + "분"));
        boolean hasReleaseDate = movie.releaseDate() != null;
        if (hasReleaseDate) {
            facts.add(new JLabel((movie.rerelease() ? "재개봉 " : "개봉 ") + movie.releaseDate()));
        }
        description.add(facts, BorderLayout.NORTH);
        JTextArea synopsis = new JTextArea(detail.synopsis(), 5, 30);
        synopsis.setEditable(false);
        synopsis.setLineWrap(true);
        synopsis.setWrapStyleWord(true);
        synopsis.setCaretPosition(0);
        description.add(new JScrollPane(synopsis), BorderLayout.CENTER);

        String url = detail.officialUrl();
        boolean hasOfficialUrl = url != null && (url.startsWith("https://") || url.startsWith("http://"));
        if (hasOfficialUrl) {
            JButton officialInfo = new JButton("공식 영화 정보");
            officialInfo.addActionListener(e -> {
                try {
                    Desktop.getDesktop().browse(URI.create(url));
                } catch (IOException | UnsupportedOperationException | IllegalArgumentException | SecurityException ex) {
                    JOptionPane.showMessageDialog(officialInfo, "공식 영화 정보 페이지를 열 수 없습니다.");
                }
            });
            description.add(officialInfo, BorderLayout.SOUTH);
        }
        content.add(description, BorderLayout.CENTER);
        JOptionPane.showOptionDialog(this, content, movie.title() + " - 상세정보", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, new String[]{"닫기"}, "닫기");
    }

    private void updateSideMovieInfo(MovieSummary movie) {
        sideTitleLabel.setText(movie.title());
        setScaledPoster(sidePosterLabel, movie.posterRef(), 64, 92);
        clearShowtimeSelection();
    }

    private void loadShowtimes() {
        if (selectedMovie == null) {
            return;
        }
        if (activeShowtimeLoad != null) {
            activeShowtimeLoad.cancel(true);
        }

        activeShowtimes.clear();
        clearShowtimeSelection();
        auditoriumListPanel.removeAll();
        JLabel loading = new JLabel("상영 일정을 불러오는 중입니다...");
        loading.setFont(UI.FONT_BODY);
        loading.setForeground(UI.COLOR_TEXT_SUB);
        loading.setBorder(new EmptyBorder(16, 4, 16, 4));
        auditoriumListPanel.add(loading);
        auditoriumListPanel.revalidate();
        auditoriumListPanel.repaint();

        long movieId = selectedMovie.movieId();
        LocalDate date = selectedDate;

        activeShowtimeLoad = new SwingWorker<>() {
            @Override
            protected ShowtimeListResult doInBackground() {
                return movieClient.listShowtimes(
                        new ShowtimeQuery(movieId, date, TimeBand.ALL)
                );
            }

            @Override
            protected void done() {
                if (activeShowtimeLoad != this) {
                    return;
                }
                try {
                    ShowtimeListResult result = get();
                    if (result.success()) {
                        activeShowtimes = new ArrayList<>(result.showtimes());
                        renderAuditoriumShowtimes(activeShowtimes);
                    } else {
                        showEmptyMessage(errorMessage(result.errorCode()));
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    showEmptyMessage("상영 일정을 불러오지 못했습니다.");
                } finally {
                    if (activeShowtimeLoad == this) {
                        activeShowtimeLoad = null;
                    }
                }
            }
        };
        activeShowtimeLoad.execute();
    }

    private void renderAuditoriumShowtimes(List<ShowtimeSummary> showtimes) {
        auditoriumListPanel.removeAll();
        showtimeGroup.clearSelection();

        List<ShowtimeSummary> filtered = new ArrayList<>();
        for (ShowtimeSummary s : showtimes) {
            if (matchesTimeBand(s)) {
                filtered.add(s);
            }
        }

        if (filtered.isEmpty()) {
            showEmptyMessage("선택한 조건에 해당하는 상영 회차가 없습니다.");
            return;
        }

        // 상영관별 그룹핑 (예: 1관, 2관)
        Map<String, List<ShowtimeSummary>> byAuditorium = new LinkedHashMap<>();
        for (ShowtimeSummary s : filtered) {
            byAuditorium.computeIfAbsent(s.auditoriumName(), k -> new ArrayList<>()).add(s);
        }

        for (Map.Entry<String, List<ShowtimeSummary>> entry : byAuditorium.entrySet()) {
            auditoriumListPanel.add(createAuditoriumRow(entry.getKey(), entry.getValue()));
            auditoriumListPanel.add(Box.createVerticalStrut(10));
        }

        auditoriumListPanel.revalidate();
        auditoriumListPanel.repaint();
    }

    private JPanel createAuditoriumRow(String auditoriumName, List<ShowtimeSummary> list) {
        JPanel row = new JPanel(new BorderLayout(16, 0));
        row.setBackground(UI.COLOR_BG);
        row.setBorder(new EmptyBorder(12, 16, 12, 16));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel hallLabel = new JLabel(auditoriumName);
        hallLabel.setFont(new Font(UI.FONT, Font.BOLD, 14));
        hallLabel.setForeground(UI.COLOR_TEXT_MAIN);
        hallLabel.setPreferredSize(new Dimension(48, 36));

        JPanel btnFlow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        btnFlow.setOpaque(false);

        for (ShowtimeSummary showtime : list) {
            btnFlow.add(createShowtimeButton(showtime));
        }

        row.add(hallLabel, BorderLayout.WEST);
        row.add(btnFlow, BorderLayout.CENTER);

        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private JToggleButton createShowtimeButton(ShowtimeSummary showtime) {
        String start = showtime.startsAt().format(TIME_FORMAT);

        String seatText = switch (showtime.status()) {
            case AVAILABLE -> showtime.remainingSeats() + "석";
            case CLOSED -> "종료";
            case SOLD_OUT -> "매진";
        };

        boolean isPast = showtime.startsAt().isBefore(LocalDateTime.now(CINEMA_ZONE));
        boolean available = showtime.status() == ShowtimeStatus.AVAILABLE && !isPast;

        String label = start + "  /  " + seatText;

        JToggleButton button = new JToggleButton(label) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };

        button.setFont(new Font(UI.FONT, Font.BOLD, 12));
        button.setPreferredSize(new Dimension(118, 36));
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        button.setEnabled(available);

        if (!available) {
            button.setBackground(UI.COLOR_DISABLED_BTN);
            button.setForeground(UI.COLOR_TEXT_SUB);
        } else {
            button.setBackground(Color.WHITE);
            button.setForeground(UI.COLOR_TEXT_MAIN);
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        button.addItemListener(e -> {
            if (button.isSelected()) {
                button.setBackground(UI.COLOR_SELECTED_BTN);
                button.setForeground(UI.COLOR_RED_BTN);
                button.setBorder(new LineBorder(UI.COLOR_RED_BTN, 1, true));
            } else if (button.isEnabled()) {
                button.setBackground(Color.WHITE);
                button.setForeground(UI.COLOR_TEXT_MAIN);
                button.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
            }
        });

        button.addActionListener(e -> {
            if (button.isSelected()) {
                onSelectShowtime(showtime);
            }
        });

        showtimeGroup.add(button);
        return button;
    }

    private void onSelectShowtime(ShowtimeSummary showtime) {
        this.selectedShowtime = showtime;

        sideDateLabel.setText(showtime.startsAt().toLocalDate().format(DATE_SELECT_FORMAT));
        sideDateLabel.setForeground(UI.COLOR_TEXT_MAIN);

        sideTimeHallLabel.setText(
                showtime.startsAt().format(TIME_FORMAT) + "  /  " + showtime.auditoriumName()
        );
        sideTimeHallLabel.setForeground(UI.COLOR_TEXT_MAIN);

        seatButton.setEnabled(true);
        seatButton.setBackground(UI.COLOR_RED_BTN);
        seatButton.setForeground(Color.WHITE);
        seatButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private void clearShowtimeSelection() {
        this.selectedShowtime = null;
        showtimeGroup.clearSelection();

        sideDateLabel.setText("상영일  미선택");
        sideDateLabel.setForeground(UI.COLOR_TEXT_SUB);

        sideTimeHallLabel.setText("회차  미선택");
        sideTimeHallLabel.setForeground(UI.COLOR_TEXT_SUB);

        seatButton.setEnabled(false);
        seatButton.setBackground(UI.COLOR_DISABLED_BTN);
        seatButton.setForeground(UI.COLOR_TEXT_SUB);
    }

    // =====================================================
    // 유틸 메서드
    // =====================================================

    private boolean matchesTimeBand(ShowtimeSummary showtime) {
        int hour = showtime.startsAt().getHour();
        return switch (selectedTimeBand) {
            case ALL -> true;
            case MORNING -> hour >= 6 && hour < 12;
            case AFTERNOON -> hour >= 12 && hour < 18;
            case EVENING -> hour >= 18 && hour < 22;
            case LATE -> hour >= 22 || hour < 6;
        };
    }

    private void showEmptyMessage(String msg) {
        auditoriumListPanel.removeAll();
        JLabel label = new JLabel(msg);
        label.setFont(UI.FONT_BODY);
        label.setForeground(UI.COLOR_TEXT_SUB);
        label.setBorder(new EmptyBorder(20, 4, 20, 4));
        auditoriumListPanel.add(label);
        auditoriumListPanel.revalidate();
        auditoriumListPanel.repaint();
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

    private String formatSynopsisHtml(String text) {
        return "<html><div style='width:380px;'>" + (text == null ? "" : text) + "</div></html>";
    }

    private JLabel createSectionLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(UI.FONT_SUBTITLE);
        label.setForeground(UI.COLOR_TEXT_MAIN);
        return label;
    }

    private JToggleButton createDateButton(String text) {
        JToggleButton button = new JToggleButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };

        button.setFont(new Font(UI.FONT, Font.BOLD, 12));
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBackground(Color.WHITE);
        button.setForeground(UI.COLOR_TEXT_MAIN);
        button.setFocusPainted(false);
        button.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        button.setPreferredSize(new Dimension(105, 36));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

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
    
    public void updateMovies(List<MovieSummary> updatedMovies) {
        long prevSelectedId = (selectedMovie != null) ? selectedMovie.movieId() : -1L;

        this.movies.clear();
        if (updatedMovies != null) {
            this.movies.addAll(updatedMovies);
        }
        this.movieDetails.clear();

        if (movieComboBox != null) {
            movieComboBox.setModel(new DefaultComboBoxModel<>(this.movies.toArray(new MovieSummary[0])));
        }

        if (!this.movies.isEmpty()) {
            MovieSummary nextSelected = this.movies.stream()
                    .filter(m -> m.movieId() == prevSelectedId)
                    .findFirst()
                    .orElse(this.movies.get(0));
            selectMovie(nextSelected);
        }
    }

    private static String errorMessage(MovieErrorCode error) {
        return switch (error) {
            case NETWORK_ERROR -> "서버에 연결하지 못했습니다.";
            case REQUEST_TIMEOUT -> "서버 응답 시간이 초과되었습니다.";
            case INVALID_INPUT -> "조회 조건이 올바르지 않습니다.";
            case MOVIE_NOT_FOUND -> "영화 정보를 찾을 수 없습니다.";
            case SERVER_ERROR -> "서버 오류가 발생했습니다.";
        };
    }

    // 창 크기 축소 시 가로 스크롤 없이 폭에 맞춰 줄어들도록 하는 스크롤 내부 패널
    private static class ScrollableListPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
    
    public ShowtimeSummary getSelectedShowtime() { return selectedShowtime; }
    public MovieSummary getSelectedMovie() { return selectedMovie; }
}
