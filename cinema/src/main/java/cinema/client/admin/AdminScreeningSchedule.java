package cinema.client.admin;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import cinema.client.UI;

public final class AdminScreeningSchedule extends JPanel {
	private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final String[] AUDITORIUMS = { "1관", "2관", "3관" };

    // 백엔드 소켓 API 연동 전까지 임시 목업 데이터를 사용하기 위한 전환 플래그
    private static final boolean USE_MOCK_DATA = true;

    /** 추후 백엔드 상영 편성 API(조회/저장/수정)와 직접 매핑할 전용 DTO */
    public static final class ScheduleApiPayload {
        public Long showtimeId;
        public long movieId;
        public String movieTitle;
        public String auditoriumName;
        public LocalDate screeningDate;
        public LocalDateTime startsAt;
        public LocalDateTime endsAt;
        public int runtimeMinutes;

        public ScheduleApiPayload(
                Long showtimeId,
                long movieId,
                String movieTitle,
                String auditoriumName,
                LocalDate screeningDate,
                LocalDateTime startsAt,
                LocalDateTime endsAt,
                int runtimeMinutes
        ) {
            this.showtimeId = showtimeId;
            this.movieId = movieId;
            this.movieTitle = movieTitle;
            this.auditoriumName = auditoriumName;
            this.screeningDate = screeningDate;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
            this.runtimeMinutes = runtimeMinutes;
        }
    }

    private static final class MovieOption {
        final long movieId;
        final String title;
        final int runtimeMinutes;

        MovieOption(long movieId, String title, int runtimeMinutes) {
            this.movieId = movieId;
            this.title = title;
            this.runtimeMinutes = runtimeMinutes;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private static final class ScheduleItem {
        final long scheduleId;
        long movieId;
        LocalDate date;
        String movieTitle;
        String auditorium;
        LocalTime startTime;
        int runtimeMinutes;

        ScheduleItem(
                long scheduleId,
                long movieId,
                LocalDate date,
                String movieTitle,
                String auditorium,
                LocalTime startTime,
                int runtimeMinutes
        ) {
            this.scheduleId = scheduleId;
            this.movieId = movieId;
            this.date = date;
            this.movieTitle = movieTitle;
            this.auditorium = auditorium;
            this.startTime = startTime;
            this.runtimeMinutes = runtimeMinutes;
        }

        LocalDateTime getStartsAt() {
            return LocalDateTime.of(date, startTime);
        }

        LocalDateTime getEndsAt() {
            return getStartsAt().plusMinutes(runtimeMinutes);
        }

        String formatTimeRange() {
            LocalDateTime startDt = getStartsAt();
            LocalDateTime endDt = getEndsAt();
            boolean nextDay = !endDt.toLocalDate().equals(startDt.toLocalDate());
            String endStr = nextDay
                    ? endDt.toLocalDate() + " " + endDt.toLocalTime().format(TIME_FMT)
                    : endDt.toLocalTime().format(TIME_FMT);
            return startTime.format(TIME_FMT) + "–" + endStr;
        }

        ScheduleApiPayload toApiPayload() {
            return new ScheduleApiPayload(
                    scheduleId,
                    movieId,
                    movieTitle,
                    auditorium,
                    date,
                    getStartsAt(),
                    getEndsAt(),
                    runtimeMinutes
            );
        }
    }

    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;

    private final List<MovieOption> movieOptions = new ArrayList<>();
    private final List<ScheduleItem> schedules = new ArrayList<>();
    private long nextScheduleId = 100L;

    private LocalDate selectedDate = LocalDate.of(2026, 12, 13);
    private boolean groupByAuditorium = false;
    private ScheduleItem editingItem = null;

    // 상단 시간표 카드 컴포넌트
    private final JLabel scheduleSummaryLabel = new JLabel();
    private final JTextField dateField = new JTextField(10);
    private final JButton byMovieBtn = new JButton("영화별");
    private final JButton byAuditoriumBtn = new JButton("상영관별");
    private final JPanel tableWrapper = new JPanel(new BorderLayout());

    // 하단 회차 추가/수정 카드 컴포넌트
    private final JLabel formHeaderLabel = new JLabel("회차 추가");
    private final JComboBox<MovieOption> movieCombo = new JComboBox<>();
    private final JComboBox<String> auditoriumCombo = new JComboBox<>(AUDITORIUMS);
    private final JTextField startTimeField = new JTextField();
    private final JLabel endTimeDisplayLabel = new JLabel("시작 시각을 선택해 주세요.");
    private final JButton saveScheduleBtn = new JButton("편성 저장");
    private final JButton closeEditBtn = new JButton("편집 닫기");
    private final JButton deleteScheduleBtn = new JButton("회차 삭제");

    public AdminScreeningSchedule(Consumer<String> onSelectTab, Runnable onAdminLogout) {
        super(new BorderLayout(0, 16));
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));
        
        if (USE_MOCK_DATA) {
            initDummyData();
        } else {
            loadSchedulesFromApi(selectedDate);
        }

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createScrollableBody(), BorderLayout.CENTER);

        updateViewModeButtons();
        refreshScheduleTable();
        updateFormModeUI();
    }

    private void initDummyData() {
        movieOptions.add(new MovieOption(1L, "듄", 155));
        movieOptions.add(new MovieOption(2L, "극장판 치이카와: 인어 섬의 비밀", 99));
        movieOptions.add(new MovieOption(3L, "폴2: 데드포인트", 98));
        movieOptions.add(new MovieOption(4L, "최종면접", 107));
        movieOptions.add(new MovieOption(5L, "라라랜드", 128));

        for (MovieOption opt : movieOptions) {
            movieCombo.addItem(opt);
        }

        LocalDate baseDate = LocalDate.of(2026, 12, 13);
        schedules.add(new ScheduleItem(1L, 1L, baseDate, "듄", "1관", LocalTime.of(11, 0), 155));
        schedules.add(new ScheduleItem(2L, 2L, baseDate, "극장판 치이카와: 인어 섬의 비밀", "2관", LocalTime.of(11, 0), 99));
        schedules.add(new ScheduleItem(3L, 3L, baseDate, "폴2: 데드포인트", "1관", LocalTime.of(15, 30), 98));
        schedules.add(new ScheduleItem(4L, 4L, baseDate, "최종면접", "1관", LocalTime.of(19, 0), 107));
        schedules.add(new ScheduleItem(5L, 5L, baseDate, "라라랜드", "2관", LocalTime.of(19, 0), 128));
        schedules.add(new ScheduleItem(6L, 5L, baseDate, "라라랜드", "2관", LocalTime.of(23, 30), 128));
    }

    /** 추후 백엔드 상영 편성 조회 API 연결 진입점 */
    private void loadSchedulesFromApi(LocalDate targetDate) {
        // TODO: SwingWorker에서 adminClient.listSchedules(adminToken, targetDate) 호출 후 schedules 갱신
    }

    private JPanel createTopHeaderAndTabs() {
        JPanel topWrapper = new JPanel(new BorderLayout(0, 16));
        topWrapper.setOpaque(false);

        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);

        JLabel titleLabel = new JLabel("관리자 모드");
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 24));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        titleRow.add(titleLabel, BorderLayout.WEST);

        JButton logoutBtn = UI.createOutlineButton("관리자 로그아웃", 125);
        logoutBtn.setPreferredSize(new Dimension(125, 34));
        logoutBtn.addActionListener(e -> onAdminLogout.run());
        titleRow.add(logoutBtn, BorderLayout.EAST);

        topWrapper.add(titleRow, BorderLayout.NORTH);

        JPanel tabBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 24, 0));
        tabBar.setOpaque(false);
        tabBar.setBorder(new MatteBorder(0, 0, 1, 0, UI.COLOR_BORDER));

        tabBar.add(createTabButton("영화 관리", "ADMIN_HOME", false));
        tabBar.add(createTabButton("상영 편성", "ADMIN_SCHEDULE", true));
        tabBar.add(createTabButton("예매 현황", "ADMIN_STATUS", false));
        tabBar.add(createTabButton("통계", "ADMIN_STATS", false));

        topWrapper.add(tabBar, BorderLayout.CENTER);
        return topWrapper;
    }

    private JButton createTabButton(String text, String targetKey, boolean active) {
        JButton tab = new JButton(text);
        tab.setFont(new Font(UI.FONT, active ? Font.BOLD : Font.PLAIN, 13));
        tab.setForeground(active ? UI.COLOR_RED_BTN : UI.COLOR_TEXT_SUB);
        tab.setContentAreaFilled(false);
        tab.setFocusPainted(false);
        tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        tab.setBorder(active
                ? new CompoundBorder(
                        new MatteBorder(0, 0, 2, 0, UI.COLOR_RED_BTN),
                        new EmptyBorder(8, 2, 8, 2))
                : new EmptyBorder(8, 2, 10, 2));

        if (!active) {
            tab.addActionListener(e -> onSelectTab.accept(targetKey));
        }
        return tab;
    }

    private JScrollPane createScrollableBody() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        JPanel scheduleCard = createScheduleTableCard();
        scheduleCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(scheduleCard);
        body.add(Box.createVerticalStrut(16));

        JPanel formCard = createScheduleFormCard();
        formCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(formCard);

        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    private JPanel createScheduleTableCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        // 상단 헤더 (좌측: 상영 시간표 + 날짜/회차 수, 우측: 편성일 + 영화별/상영관별 토글)
        JPanel headerRow = new JPanel(new BorderLayout(12, 0));
        headerRow.setOpaque(false);

        JPanel leftInfo = new JPanel();
        leftInfo.setLayout(new BoxLayout(leftInfo, BoxLayout.Y_AXIS));
        leftInfo.setOpaque(false);

        JLabel titleLabel = new JLabel("상영 시간표");
        titleLabel.setFont(new Font(UI.FONT, Font.BOLD, 17));
        titleLabel.setForeground(UI.COLOR_TEXT_MAIN);
        leftInfo.add(titleLabel);
        leftInfo.add(Box.createVerticalStrut(4));

        scheduleSummaryLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        scheduleSummaryLabel.setForeground(UI.COLOR_TEXT_SUB);
        leftInfo.add(scheduleSummaryLabel);
        leftInfo.add(Box.createVerticalStrut(10));

        JLabel guideLabel = new JLabel("회차 블록을 클릭하면 하단에서 시간을 수정하거나 삭제할 수 있습니다.");
        guideLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        guideLabel.setForeground(UI.COLOR_TEXT_SUB);
        leftInfo.add(guideLabel);

        headerRow.add(leftInfo, BorderLayout.WEST);

        // 우측 컨트롤 영역
        JPanel rightControls = new JPanel(new GridBagLayout());
        rightControls.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.gridx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(0, 0, 4, 8);

        JLabel dateLabel = new JLabel("편성일");
        dateLabel.setFont(new Font(UI.FONT, Font.BOLD, 11));
        dateLabel.setForeground(UI.COLOR_TEXT_MAIN);
        rightControls.add(dateLabel, gbc);

        gbc.gridy = 1;
        gbc.gridx = 0;
        gbc.insets = new Insets(0, 0, 0, 8);
        dateField.setText(selectedDate.toString());
        dateField.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        dateField.putClientProperty("FlatLaf.style", "arc: 8");
        dateField.setPreferredSize(new Dimension(125, 34));
        dateField.addActionListener(e -> applyDateInput(true));
        dateField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                applyDateInput(true);
            }
        });
        dateField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyDateInput(false);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyDateInput(false);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyDateInput(false);
            }
        });
        rightControls.add(dateField, gbc);

        gbc.gridx = 1;
        gbc.insets = new Insets(0, 0, 0, 6);
        styleToggleButton(byMovieBtn);
        byMovieBtn.addActionListener(e -> {
            if (groupByAuditorium) {
                groupByAuditorium = false;
                updateViewModeButtons();
                refreshScheduleTable();
            }
        });
        rightControls.add(byMovieBtn, gbc);

        gbc.gridx = 2;
        gbc.insets = new Insets(0, 0, 0, 0);
        styleToggleButton(byAuditoriumBtn);
        byAuditoriumBtn.addActionListener(e -> {
            if (!groupByAuditorium) {
                groupByAuditorium = true;
                updateViewModeButtons();
                refreshScheduleTable();
            }
        });
        rightControls.add(byAuditoriumBtn, gbc);

        headerRow.add(rightControls, BorderLayout.EAST);
        card.add(headerRow, BorderLayout.NORTH);

        tableWrapper.setOpaque(false);
        card.add(tableWrapper, BorderLayout.CENTER);
        return card;
    }

    private void applyDateInput(boolean showAlertOnInvalid) {
        String raw = dateField.getText().strip();
        try {
            LocalDate parsed = LocalDate.parse(raw);
            if (!parsed.equals(selectedDate)) {
                selectedDate = parsed;
                if (editingItem != null && !editingItem.date.equals(selectedDate)) {
                    exitEditMode();
                }
                updateCalculatedEndTime();
                refreshScheduleTable();
            }
        } catch (DateTimeParseException ex) {
            if (showAlertOnInvalid) {
                JOptionPane.showMessageDialog(
                        this,
                        "편성일은 YYYY-MM-DD 형식으로 입력해 주세요. (예: 2026-12-13)",
                        "입력 오류",
                        JOptionPane.WARNING_MESSAGE
                );
                dateField.setText(selectedDate.toString());
            }
        }
    }

    private void updateViewModeButtons() {
        applyToggleState(byMovieBtn, !groupByAuditorium);
        applyToggleState(byAuditoriumBtn, groupByAuditorium);
    }

    private void applyToggleState(JButton btn, boolean active) {
        if (active) {
            btn.setBackground(UI.COLOR_SCHEDULE_BLOCK_BG);
            btn.setForeground(UI.COLOR_RED_BTN);
            btn.setFont(new Font(UI.FONT, Font.BOLD, 12));
            btn.setBorder(new LineBorder(UI.COLOR_SCHEDULE_BLOCK_BORDER, 1, true));
        } else {
            btn.setBackground(Color.WHITE);
            btn.setForeground(UI.COLOR_TEXT_MAIN);
            btn.setFont(new Font(UI.FONT, Font.PLAIN, 12));
            btn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        }
    }

    private void refreshScheduleTable() {
        List<ScheduleItem> daySchedules = new ArrayList<>();
        for (ScheduleItem s : schedules) {
            if (s.date.equals(selectedDate)) {
                daySchedules.add(s);
            }
        }

        scheduleSummaryLabel.setText(selectedDate + " · " + daySchedules.size() + "개 회차");

        tableWrapper.removeAll();

        if (daySchedules.isEmpty()) {
            JPanel emptyBox = new JPanel(new BorderLayout());
            emptyBox.setBackground(Color.WHITE);
            emptyBox.setBorder(new CompoundBorder(
                    new LineBorder(UI.COLOR_BORDER, 1, true),
                    new EmptyBorder(32, 16, 32, 16)));
            JLabel emptyMsg = new JLabel("해당 편성일에 등록된 상영 회차가 없습니다.", SwingConstants.CENTER);
            emptyMsg.setFont(UI.FONT_BODY);
            emptyMsg.setForeground(UI.COLOR_TEXT_SUB);
            emptyBox.add(emptyMsg, BorderLayout.CENTER);
            tableWrapper.add(emptyBox, BorderLayout.CENTER);
            tableWrapper.revalidate();
            tableWrapper.repaint();
            return;
        }

        // 시간 열 목록 추출 (오름차순 정렬)
        Set<LocalTime> timeColumnsSet = new TreeSet<>();
        for (ScheduleItem s : daySchedules) {
            timeColumnsSet.add(s.startTime);
        }
        List<LocalTime> timeColumns = new ArrayList<>(timeColumnsSet);

        // 행 그룹 키 목록 구성
        Map<String, List<ScheduleItem>> rowGroups = new LinkedHashMap<>();
        if (groupByAuditorium) {
            for (String aud : AUDITORIUMS) {
                rowGroups.put(aud, new ArrayList<>());
            }
            for (ScheduleItem s : daySchedules) {
                rowGroups.computeIfAbsent(s.auditorium, k -> new ArrayList<>()).add(s);
            }
            // 회차가 하나도 없는 상영관 행은 깔끔하게 제외 (단, 기본 1관·2관은 유지)
            rowGroups.entrySet().removeIf(e -> e.getValue().isEmpty() && "3관".equals(e.getKey()));
        } else {
            for (MovieOption opt : movieOptions) {
                rowGroups.put(opt.title, new ArrayList<>());
            }
            for (ScheduleItem s : daySchedules) {
                rowGroups.computeIfAbsent(s.movieTitle, k -> new ArrayList<>()).add(s);
            }
            rowGroups.entrySet().removeIf(e -> e.getValue().isEmpty());
        }

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(Color.WHITE);
        grid.setBorder(new LineBorder(UI.COLOR_BORDER, 1));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridy = 0;

        // 1. 테이블 헤더 행
        gbc.gridx = 0;
        gbc.weightx = 0.22;
        grid.add(createHeaderCell(groupByAuditorium ? "상영관" : "영화", true), gbc);

        double timeColWeight = 0.78 / Math.max(1, timeColumns.size());
        for (int c = 0; c < timeColumns.size(); c++) {
            gbc.gridx = c + 1;
            gbc.weightx = timeColWeight;
            grid.add(createHeaderCell(timeColumns.get(c).format(TIME_FMT), false), gbc);
        }

        // 2. 데이터 행
        int rowIdx = 1;
        int totalRows = rowGroups.size();
        for (Map.Entry<String, List<ScheduleItem>> entry : rowGroups.entrySet()) {
            boolean isLastRow = (rowIdx == totalRows);
            gbc.gridy = rowIdx;

            // 첫 번째 열 (영화 제목 또는 상영관명)
            gbc.gridx = 0;
            gbc.weightx = 0.22;
            grid.add(createRowTitleCell(entry.getKey(), isLastRow), gbc);

            // 각 시간대 셀
            for (int c = 0; c < timeColumns.size(); c++) {
                LocalTime colTime = timeColumns.get(c);
                List<ScheduleItem> matched = new ArrayList<>();
                for (ScheduleItem s : entry.getValue()) {
                    if (s.startTime.equals(colTime)) {
                        matched.add(s);
                    }
                }

                gbc.gridx = c + 1;
                gbc.weightx = timeColWeight;
                grid.add(createTimeSlotCell(matched, isLastRow), gbc);
            }
            rowIdx++;
        }

        tableWrapper.add(grid, BorderLayout.CENTER);
        tableWrapper.revalidate();
        tableWrapper.repaint();
    }

    private JPanel createHeaderCell(String text, boolean isFirstCol) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBackground(UI.COLOR_TABLE_HEADER_BG);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, isFirstCol ? 0 : 1, 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(10, 14, 10, 14)
        ));

        JLabel label = new JLabel(text);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        cell.add(label, BorderLayout.WEST);
        return cell;
    }

    private JPanel createRowTitleCell(String title, boolean isLastRow) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBackground(Color.WHITE);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, isLastRow ? 0 : 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(14, 14, 14, 14)
        ));

        JLabel label = new JLabel(title);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        label.setVerticalAlignment(SwingConstants.TOP);
        cell.add(label, BorderLayout.NORTH);
        return cell;
    }

    private JPanel createTimeSlotCell(List<ScheduleItem> items, boolean isLastRow) {
        JPanel cell = new JPanel();
        cell.setLayout(new BoxLayout(cell, BoxLayout.Y_AXIS));
        cell.setBackground(Color.WHITE);
        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, 1, isLastRow ? 0 : 1, 0, UI.COLOR_BORDER),
                new EmptyBorder(10, 10, 10, 10)
        ));

        if (items.isEmpty()) {
            JLabel dash = new JLabel("—");
            dash.setFont(new Font(UI.FONT, Font.PLAIN, 12));
            dash.setForeground(UI.COLOR_TEXT_SUB);
            dash.setAlignmentX(Component.LEFT_ALIGNMENT);
            cell.add(dash);
        } else {
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    cell.add(Box.createVerticalStrut(6));
                }
                cell.add(createScheduleBlock(items.get(i)));
            }
        }
        return cell;
    }

    private JPanel createScheduleBlock(ScheduleItem item) {
        boolean isSelected = (editingItem != null && editingItem.scheduleId == item.scheduleId);

        JPanel block = new JPanel();
        block.setLayout(new BoxLayout(block, BoxLayout.Y_AXIS));
        block.setBackground(UI.COLOR_SCHEDULE_BLOCK_BG);
        block.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        block.setAlignmentX(Component.LEFT_ALIGNMENT);
        block.putClientProperty("FlatLaf.style", "arc: 8");
        block.setBorder(new CompoundBorder(
                new LineBorder(
                        isSelected ? UI.COLOR_RED_BTN : UI.COLOR_SCHEDULE_BLOCK_BORDER,
                        isSelected ? 2 : 1,
                        true),
                new EmptyBorder(8, 12, 8, 12)
        ));

        // 상영관별 보기일 때는 영화 제목 표시, 영화별 보기일 때는 상영관 표시 (편집 버튼 없음)
        String primaryText = groupByAuditorium ? item.movieTitle : item.auditorium;
        JLabel primaryLabel = new JLabel(primaryText);
        primaryLabel.setFont(new Font(UI.FONT, Font.BOLD, 12));
        primaryLabel.setForeground(UI.COLOR_TEXT_MAIN);
        primaryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel timeLabel = new JLabel(item.formatTimeRange());
        timeLabel.setFont(new Font(UI.FONT, Font.PLAIN, 11));
        timeLabel.setForeground(UI.COLOR_TEXT_SUB);
        timeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        block.add(primaryLabel);
        block.add(Box.createVerticalStrut(3));
        block.add(timeLabel);
        block.setMaximumSize(new Dimension(Integer.MAX_VALUE, block.getPreferredSize().height));

        block.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                enterEditMode(item);
            }
        });

        return block;
    }

    private JPanel createScheduleFormCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        formHeaderLabel.setFont(new Font(UI.FONT, Font.BOLD, 16));
        formHeaderLabel.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(formHeaderLabel, BorderLayout.NORTH);

        JPanel centerBox = new JPanel();
        centerBox.setLayout(new BoxLayout(centerBox, BoxLayout.Y_AXIS));
        centerBox.setOpaque(false);

        // 4개 입력 컬럼 (영화 / 상영관 / 시작 시각 / 종료 시각) - 창 크기에 맞춰 동적 비율 확장
        JPanel fieldsRow = new JPanel(new GridBagLayout());
        fieldsRow.setOpaque(false);
        fieldsRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;

        // 1) 영화
        gbc.gridx = 0;
        gbc.weightx = 0.36;
        gbc.insets = new Insets(0, 0, 0, 10);
        movieCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        movieCombo.setBackground(Color.WHITE);
        movieCombo.setPreferredSize(new Dimension(120, 36));
        movieCombo.addActionListener(e -> updateCalculatedEndTime());
        fieldsRow.add(wrapLabeledControl("영화", movieCombo), gbc);

        // 2) 상영관
        gbc.gridx = 1;
        gbc.weightx = 0.22;
        gbc.insets = new Insets(0, 0, 0, 10);
        auditoriumCombo.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        auditoriumCombo.setBackground(Color.WHITE);
        auditoriumCombo.setPreferredSize(new Dimension(90, 36));
        fieldsRow.add(wrapLabeledControl("상영관", auditoriumCombo), gbc);

        // 3) 시작 시각
        gbc.gridx = 2;
        gbc.weightx = 0.21;
        gbc.insets = new Insets(0, 0, 0, 10);
        startTimeField.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        startTimeField.putClientProperty("FlatLaf.style", "arc: 8");
        startTimeField.putClientProperty("JTextField.placeholderText", "예: 14:30");
        startTimeField.setPreferredSize(new Dimension(90, 36));
        startTimeField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateCalculatedEndTime();
            }
        });
        fieldsRow.add(wrapLabeledControl("시작 시각", startTimeField), gbc);

        // 4) 종료 시각 (자동 계산 읽기 전용 박스)
        gbc.gridx = 3;
        gbc.weightx = 0.21;
        gbc.insets = new Insets(0, 0, 0, 0);
        JPanel endBox = new JPanel(new BorderLayout());
        endBox.setBackground(UI.COLOR_READONLY_BG);
        endBox.putClientProperty("FlatLaf.style", "arc: 8");
        endBox.setPreferredSize(new Dimension(110, 36));
        endBox.setBorder(new EmptyBorder(0, 12, 0, 12));

        endTimeDisplayLabel.setFont(new Font(UI.FONT, Font.PLAIN, 12));
        endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
        endTimeDisplayLabel.setHorizontalAlignment(SwingConstants.CENTER);
        endBox.add(endTimeDisplayLabel, BorderLayout.CENTER);
        fieldsRow.add(wrapLabeledControl("종료 시각", endBox), gbc);

        centerBox.add(fieldsRow);
        centerBox.add(Box.createVerticalStrut(14));

        // 하단 버튼 행 (편성 저장 + 수정 모드 시 편집 닫기 / 회차 삭제)
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);
        btnRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        saveScheduleBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        saveScheduleBtn.setBackground(UI.COLOR_RED_BTN);
        saveScheduleBtn.setForeground(Color.WHITE);
        saveScheduleBtn.setFocusPainted(false);
        saveScheduleBtn.setBorderPainted(false);
        saveScheduleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        saveScheduleBtn.putClientProperty("FlatLaf.style", "arc: 10");
        saveScheduleBtn.setPreferredSize(new Dimension(96, 36));
        saveScheduleBtn.addActionListener(e -> handleSaveSchedule());

        closeEditBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        closeEditBtn.setBackground(Color.WHITE);
        closeEditBtn.setForeground(UI.COLOR_TEXT_MAIN);
        closeEditBtn.setFocusPainted(false);
        closeEditBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeEditBtn.setBorder(new LineBorder(UI.COLOR_BORDER, 1, true));
        closeEditBtn.setPreferredSize(new Dimension(96, 36));
        closeEditBtn.addActionListener(e -> exitEditMode());

        deleteScheduleBtn.setFont(new Font(UI.FONT, Font.BOLD, 12));
        deleteScheduleBtn.setBackground(Color.WHITE);
        deleteScheduleBtn.setForeground(UI.COLOR_RED_BTN);
        deleteScheduleBtn.setFocusPainted(false);
        deleteScheduleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        deleteScheduleBtn.setBorder(new LineBorder(UI.COLOR_SCHEDULE_BLOCK_BORDER, 1, true));
        deleteScheduleBtn.setPreferredSize(new Dimension(96, 36));
        deleteScheduleBtn.addActionListener(e -> handleDeleteSchedule());

        btnRow.add(saveScheduleBtn);
        btnRow.add(closeEditBtn);
        btnRow.add(deleteScheduleBtn);

        centerBox.add(btnRow);
        card.add(centerBox, BorderLayout.CENTER);
        return card;
    }

    private JPanel wrapLabeledControl(String labelText, Component control) {
        JPanel col = new JPanel(new BorderLayout(0, 6));
        col.setOpaque(false);

        JLabel label = new JLabel(labelText);
        label.setFont(new Font(UI.FONT, Font.BOLD, 11));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        col.add(label, BorderLayout.NORTH);
        col.add(control, BorderLayout.CENTER);
        return col;
    }

    private void updateCalculatedEndTime() {
        String raw = startTimeField.getText().strip();
        MovieOption selectedMovie = (MovieOption) movieCombo.getSelectedItem();

        if (raw.isEmpty() || selectedMovie == null) {
            endTimeDisplayLabel.setText("시작 시각을 선택해 주세요.");
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
            return;
        }

        try {
            LocalTime start = LocalTime.parse(raw, TIME_FMT);
            LocalDateTime startDt = LocalDateTime.of(selectedDate, start);
            LocalDateTime endDt = startDt.plusMinutes(selectedMovie.runtimeMinutes);
            boolean nextDay = !endDt.toLocalDate().equals(selectedDate);

            String text = nextDay
                    ? endDt.toLocalDate() + " " + endDt.toLocalTime().format(TIME_FMT)
                    : endDt.toLocalTime().format(TIME_FMT);
            endTimeDisplayLabel.setText(text);
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_MAIN);
        } catch (DateTimeParseException ex) {
            endTimeDisplayLabel.setText("HH:mm 형식 입력");
            endTimeDisplayLabel.setForeground(UI.COLOR_TEXT_SUB);
        }
    }

    private void enterEditMode(ScheduleItem item) {
        this.editingItem = item;

        for (int i = 0; i < movieCombo.getItemCount(); i++) {
            if (movieCombo.getItemAt(i).title.equals(item.movieTitle)) {
                movieCombo.setSelectedIndex(i);
                break;
            }
        }
        auditoriumCombo.setSelectedItem(item.auditorium);
        startTimeField.setText(item.startTime.format(TIME_FMT));
        updateCalculatedEndTime();

        updateFormModeUI();
        refreshScheduleTable();
    }

    private void exitEditMode() {
        this.editingItem = null;
        startTimeField.setText("");
        updateCalculatedEndTime();
        updateFormModeUI();
        refreshScheduleTable();
    }

    private void updateFormModeUI() {
        boolean isEdit = (editingItem != null);
        formHeaderLabel.setText(isEdit ? "회차 수정" : "회차 추가");
        closeEditBtn.setVisible(isEdit);
        deleteScheduleBtn.setVisible(isEdit);
    }

    private void handleSaveSchedule() {
        MovieOption movie = (MovieOption) movieCombo.getSelectedItem();
        String auditorium = (String) auditoriumCombo.getSelectedItem();
        String rawStart = startTimeField.getText().strip();

        if (movie == null || auditorium == null) {
            return;
        }

        LocalTime parsedStart;
        try {
            parsedStart = LocalTime.parse(rawStart, TIME_FMT);
        } catch (DateTimeParseException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "시작 시각을 HH:mm 형식으로 입력해 주세요. (예: 14:30)",
                    "입력 오류",
                    JOptionPane.WARNING_MESSAGE
            );
            startTimeField.requestFocusInWindow();
            return;
        }

        // 동일 날짜·상영관 시간 겹침 검증
        int newStartMin = parsedStart.getHour() * 60 + parsedStart.getMinute();
        int newEndMin = newStartMin + movie.runtimeMinutes;

        for (ScheduleItem existing : schedules) {
            if (editingItem != null && existing.scheduleId == editingItem.scheduleId) {
                continue;
            }
            if (!existing.date.equals(selectedDate) || !existing.auditorium.equals(auditorium)) {
                continue;
            }
            int exStartMin = existing.startTime.getHour() * 60 + existing.startTime.getMinute();
            int exEndMin = exStartMin + existing.runtimeMinutes;

            if (newStartMin < exEndMin && newEndMin > exStartMin) {
                JOptionPane.showMessageDialog(
                        this,
                        auditorium + "에 이미 겹치는 상영 회차(" + existing.movieTitle + " "
                                + existing.formatTimeRange() + ")가 있습니다.",
                        "편성 시간 충돌",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
        }
        
        if (editingItem != null) {
            editingItem.movieId = movie.movieId;
            editingItem.movieTitle = movie.title;
            editingItem.auditorium = auditorium;
            editingItem.startTime = parsedStart;
            editingItem.runtimeMinutes = movie.runtimeMinutes;
            saveScheduleToApi(editingItem.toApiPayload(), true);
            exitEditMode();
            JOptionPane.showMessageDialog(this, "상영 회차를 수정했습니다.");
        } else {
            ScheduleItem created = new ScheduleItem(
                    nextScheduleId++,
                    movie.movieId,
                    selectedDate,
                    movie.title,
                    auditorium,
                    parsedStart,
                    movie.runtimeMinutes
            );
            schedules.add(created);
            saveScheduleToApi(created.toApiPayload(), false);
            startTimeField.setText("");
            updateCalculatedEndTime();
            refreshScheduleTable();
            JOptionPane.showMessageDialog(this, "새 상영 회차를 편성했습니다.");
        }
    }

    private void handleDeleteSchedule() {
        if (editingItem == null) {
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(
                this,
                editingItem.movieTitle + " (" + editingItem.auditorium + " "
                        + editingItem.formatTimeRange() + ") 회차를 삭제할까요?",
                "회차 삭제 확인",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        long targetId = editingItem.scheduleId;
        deleteScheduleFromApi(targetId);
        schedules.removeIf(s -> s.scheduleId == targetId);
        exitEditMode();
        JOptionPane.showMessageDialog(this, "상영 회차를 삭제했습니다.");
    }

    /** 추후 백엔드 상영 회차 등록/수정 API 연결 진입점 */
    private void saveScheduleToApi(ScheduleApiPayload payload, boolean isUpdate) {
        if (USE_MOCK_DATA) {
            return;
        }
        // TODO: SwingWorker에서 adminClient.createSchedule / updateSchedule(adminToken, payload) 호출
    }

    /** 추후 백엔드 상영 회차 삭제 API 연결 진입점 */
    private void deleteScheduleFromApi(long showtimeId) {
        if (USE_MOCK_DATA) {
            return;
        }
        // TODO: SwingWorker에서 adminClient.deleteSchedule(adminToken, showtimeId) 호출
    }

    private JPanel createWhiteCardPanel() {
        JPanel panel = new JPanel();
        panel.setBackground(Color.WHITE);
        panel.setBorder(new CompoundBorder(
                new LineBorder(UI.COLOR_BORDER, 1),
                new EmptyBorder(20, 22, 20, 22)
        ));
        panel.putClientProperty("FlatLaf.style", "arc: 16");
        return panel;
    }

    private void styleToggleButton(JButton btn) {
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty("FlatLaf.style", "arc: 8");
        btn.setPreferredSize(new Dimension(76, 34));
    }
}