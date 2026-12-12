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
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;

import cinema.client.UI;

public final class AdminStatistics extends JPanel {

    // 백엔드 소켓 API 연동 전까지 임시 목업 데이터를 사용하기 위한 전환 플래그
    private static final boolean USE_MOCK_DATA = true;

    /** 추후 백엔드 영화별 통계 API 응답 1건과 매핑할 전용 DTO */
    public static final class MovieStatApiDto {
        public long movieId;
        public String title;
        public String status; // SHOWING, UPCOMING, ENDED, SUSPENDED
        public int cumulativeAudience;
        public int confirmedBookings;
        public int confirmedAudience;
        public int canceledBookings;

        public MovieStatApiDto(
                long movieId,
                String title,
                String status,
                int cumulativeAudience,
                int confirmedBookings,
                int confirmedAudience,
                int canceledBookings
        ) {
            this.movieId = movieId;
            this.title = title;
            this.status = status;
            this.cumulativeAudience = cumulativeAudience;
            this.confirmedBookings = confirmedBookings;
            this.confirmedAudience = confirmedAudience;
            this.canceledBookings = canceledBookings;
        }
    }

    /** 추후 백엔드 전체 통계 API 응답과 매핑할 전용 DTO */
    public static final class AdminStatisticsApiPayload {
        public int totalCumulativeAudience;
        public int totalConfirmedBookings;
        public int totalConfirmedAudience;
        public int totalCanceledBookings;
        public List<MovieStatApiDto> movieStats;

        public AdminStatisticsApiPayload(
                int totalCumulativeAudience,
                int totalConfirmedBookings,
                int totalConfirmedAudience,
                int totalCanceledBookings,
                List<MovieStatApiDto> movieStats
        ) {
            this.totalCumulativeAudience = totalCumulativeAudience;
            this.totalConfirmedBookings = totalConfirmedBookings;
            this.totalConfirmedAudience = totalConfirmedAudience;
            this.totalCanceledBookings = totalCanceledBookings;
            this.movieStats = movieStats;
        }
    }

    private final Consumer<String> onSelectTab;
    private final Runnable onAdminLogout;

    private final List<MovieStatApiDto> movieStatList = new ArrayList<>();

    // 상단 전체 통계 카드 값 라벨
    private final JLabel totalCumulativeValue = new JLabel("0명");
    private final JLabel totalConfirmedBookingsValue = new JLabel("0건");
    private final JLabel totalConfirmedAudienceValue = new JLabel("0명");
    private final JLabel totalCanceledBookingsValue = new JLabel("0건");

    // 하단 영화별 통계 테이블 컨테이너
    private final JPanel tableContainer = new JPanel();

    public AdminStatistics(Consumer<String> onSelectTab, Runnable onAdminLogout) {
        super(new BorderLayout(0, 16));
        this.onSelectTab = Objects.requireNonNull(onSelectTab, "onSelectTab");
        this.onAdminLogout = Objects.requireNonNull(onAdminLogout, "onAdminLogout");

        setBackground(UI.COLOR_BG);
        setBorder(new EmptyBorder(24, 40, 24, 40));

        add(createTopHeaderAndTabs(), BorderLayout.NORTH);
        add(createScrollableBody(), BorderLayout.CENTER);

        if (USE_MOCK_DATA) {
            initDummyData();
        } else {
            loadStatisticsFromApi();
        }
    }

    private void initDummyData() {
        List<MovieStatApiDto> items = new ArrayList<>();
        items.add(new MovieStatApiDto(1L, "듄", "SHOWING", 1, 1, 1, 0));
        items.add(new MovieStatApiDto(2L, "극장판 치이카와: 인어 섬의 비밀", "SHOWING", 0, 0, 0, 1));
        items.add(new MovieStatApiDto(3L, "라라랜드", "SHOWING", 0, 0, 0, 0));
        items.add(new MovieStatApiDto(4L, "최종면접", "SHOWING", 0, 0, 0, 0));
        items.add(new MovieStatApiDto(5L, "폴2: 데드포인트", "SHOWING", 0, 0, 0, 0));

        applyStatisticsData(new AdminStatisticsApiPayload(1, 1, 1, 1, items));
    }

    /** 추후 백엔드 통계 조회 API 연결 진입점 */
    public void loadStatisticsFromApi() {
        if (USE_MOCK_DATA) {
            return;
        }
        // TODO: SwingWorker에서 adminClient.getStatistics(adminToken) 호출 후 applyStatisticsData(payload) 반영
    }

    /** API 또는 목업 데이터를 받아 상단 KPI와 하단 영화별 통계 테이블을 갱신함 */
    public void applyStatisticsData(AdminStatisticsApiPayload payload) {
        totalCumulativeValue.setText(String.format("%,d명", payload.totalCumulativeAudience));
        totalConfirmedBookingsValue.setText(String.format("%,d건", payload.totalConfirmedBookings));
        totalConfirmedAudienceValue.setText(String.format("%,d명", payload.totalConfirmedAudience));
        totalCanceledBookingsValue.setText(String.format("%,d건", payload.totalCanceledBookings));

        movieStatList.clear();
        if (payload.movieStats != null) {
            movieStatList.addAll(payload.movieStats);
        }
        rebuildMovieStatsTable();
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
        tabBar.add(createTabButton("상영 편성", "ADMIN_SCHEDULE", false));
        tabBar.add(createTabButton("예매 현황", "ADMIN_STATUS", false));
        tabBar.add(createTabButton("통계", "ADMIN_STATS", true));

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

        JPanel overallCard = createOverallStatsCard();
        overallCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(overallCard);
        body.add(Box.createVerticalStrut(16));

        JPanel byMovieCard = createMovieStatsCard();
        byMovieCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(byMovieCard);

        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    private JPanel createOverallStatsCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        JLabel header = new JLabel("전체 통계");
        header.setFont(new Font(UI.FONT, Font.BOLD, 17));
        header.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(header, BorderLayout.NORTH);

        JPanel kpiGrid = new JPanel(new GridLayout(1, 4, 14, 0));
        kpiGrid.setOpaque(false);

        kpiGrid.add(createKpiBox("누적 관객 수", totalCumulativeValue, UI.COLOR_RED_BTN, "상영을 마친 확정 예매 기준"));
        kpiGrid.add(createKpiBox("확정 예매", totalConfirmedBookingsValue, UI.COLOR_TEXT_MAIN, null));
        kpiGrid.add(createKpiBox("확정 예매 인원", totalConfirmedAudienceValue, UI.COLOR_TEXT_MAIN, "예정 회차 포함"));
        kpiGrid.add(createKpiBox("취소 예매", totalCanceledBookingsValue, UI.COLOR_TEXT_MAIN, null));

        card.add(kpiGrid, BorderLayout.CENTER);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
        return card;
    }

    private JPanel createKpiBox(String titleText, JLabel valueLabel, Color valueColor, String subNote) {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UI.COLOR_READONLY_BG);
        box.putClientProperty("FlatLaf.style", "arc: 12");
        box.setBorder(new EmptyBorder(16, 18, 16, 18));

        JLabel title = new JLabel(titleText);
        title.setFont(new Font(UI.FONT, Font.BOLD, 11));
        title.setForeground(UI.COLOR_TEXT_SUB);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        valueLabel.setFont(new Font(UI.FONT, Font.BOLD, 24));
        valueLabel.setForeground(valueColor);
        valueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        box.add(title);
        box.add(Box.createVerticalStrut(8));
        box.add(valueLabel);

        if (subNote != null && !subNote.isEmpty()) {
            box.add(Box.createVerticalStrut(8));
            JLabel note = new JLabel(subNote);
            note.setFont(new Font(UI.FONT, Font.PLAIN, 10));
            note.setForeground(UI.COLOR_TEXT_SUB);
            note.setAlignmentX(Component.LEFT_ALIGNMENT);
            box.add(note);
        } else {
            box.add(Box.createVerticalStrut(20));
        }

        return box;
    }

    private JPanel createMovieStatsCard() {
        JPanel card = createWhiteCardPanel();
        card.setLayout(new BorderLayout(0, 14));

        JLabel header = new JLabel("영화별 통계");
        header.setFont(new Font(UI.FONT, Font.BOLD, 17));
        header.setForeground(UI.COLOR_TEXT_MAIN);
        card.add(header, BorderLayout.NORTH);

        tableContainer.setLayout(new BoxLayout(tableContainer, BoxLayout.Y_AXIS));
        tableContainer.setBackground(Color.WHITE);
        card.add(tableContainer, BorderLayout.CENTER);

        return card;
    }
    
    private void rebuildMovieStatsTable() {
        tableContainer.removeAll();

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(Color.WHITE);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);

        double[] colWeights = { 0.44, 0.14, 0.14, 0.14, 0.14 };

        // 1. 테이블 헤더 행 (gridy = 0, 누적 관객 수 옆 화살표 없음)
        addTableCell(grid, createHeaderLabel("영화", SwingConstants.LEFT),
                0, 0, colWeights[0], UI.COLOR_TABLE_HEADER_BG, true, false, true);
        addTableCell(grid, createHeaderLabel("누적 관객 수", SwingConstants.RIGHT),
                1, 0, colWeights[1], UI.COLOR_TABLE_HEADER_BG, false, false, true);
        addTableCell(grid, createHeaderLabel("확정 예매", SwingConstants.RIGHT),
                2, 0, colWeights[2], UI.COLOR_TABLE_HEADER_BG, false, false, true);
        addTableCell(grid, createHeaderLabel("확정 예매 인원", SwingConstants.RIGHT),
                3, 0, colWeights[3], UI.COLOR_TABLE_HEADER_BG, false, false, true);
        addTableCell(grid, createHeaderLabel("취소 예매", SwingConstants.RIGHT),
                4, 0, colWeights[4], UI.COLOR_TABLE_HEADER_BG, false, true, true);

        // 2. 데이터 행 (gridy = 1 ~ N)
        if (movieStatList.isEmpty()) {
            GridBagConstraints emptyGbc = new GridBagConstraints();
            emptyGbc.gridx = 0;
            emptyGbc.gridy = 1;
            emptyGbc.gridwidth = 5;
            emptyGbc.weightx = 1.0;
            emptyGbc.fill = GridBagConstraints.HORIZONTAL;

            JPanel emptyRow = new JPanel(new BorderLayout());
            emptyRow.setBackground(Color.WHITE);
            emptyRow.setBorder(new EmptyBorder(28, 14, 28, 14));
            JLabel emptyMsg = new JLabel("집계된 영화 통계 데이터가 없습니다.", SwingConstants.CENTER);
            emptyMsg.setFont(UI.FONT_BODY);
            emptyMsg.setForeground(UI.COLOR_TEXT_SUB);
            emptyRow.add(emptyMsg, BorderLayout.CENTER);
            grid.add(emptyRow, emptyGbc);
        } else {
            for (int i = 0; i < movieStatList.size(); i++) {
                MovieStatApiDto item = movieStatList.get(i);
                int rowY = i + 1;
                boolean hasBottomBorder = (i < movieStatList.size() - 1);

                // 1열: 영화 제목 + 상태 배지
                JPanel movieCell = new JPanel();
                movieCell.setLayout(new BoxLayout(movieCell, BoxLayout.Y_AXIS));
                movieCell.setOpaque(false);

                JLabel titleLbl = new JLabel(item.title);
                titleLbl.setFont(new Font(UI.FONT, Font.BOLD, 13));
                titleLbl.setForeground(UI.COLOR_TEXT_MAIN);
                titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
                movieCell.add(titleLbl);
                movieCell.add(Box.createVerticalStrut(5));

                JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
                badgeWrap.setOpaque(false);
                badgeWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
                badgeWrap.add(createStatusBadge(item.status));
                movieCell.add(badgeWrap);

                addTableCell(grid, movieCell,
                        0, rowY, colWeights[0], Color.WHITE, true, false, hasBottomBorder);
                addTableCell(grid, createValueLabel(String.format("%,d명", item.cumulativeAudience)),
                        1, rowY, colWeights[1], Color.WHITE, false, false, hasBottomBorder);
                addTableCell(grid, createValueLabel(String.format("%,d건", item.confirmedBookings)),
                        2, rowY, colWeights[2], Color.WHITE, false, false, hasBottomBorder);
                addTableCell(grid, createValueLabel(String.format("%,d명", item.confirmedAudience)),
                        3, rowY, colWeights[3], Color.WHITE, false, false, hasBottomBorder);
                addTableCell(grid, createValueLabel(String.format("%,d건", item.canceledBookings)),
                        4, rowY, colWeights[4], Color.WHITE, false, true, hasBottomBorder);
            }
        }

        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, grid.getPreferredSize().height));
        tableContainer.add(grid);

        tableContainer.revalidate();
        tableContainer.repaint();
    }

    private void addTableCell(
            JPanel grid,
            Component comp,
            int gridx,
            int gridy,
            double weightx,
            Color bg,
            boolean isFirstCol,
            boolean isLastCol,
            boolean hasBottomBorder
    ) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setBackground(bg);

        int padTop = (gridy == 0) ? 12 : 14;
        int padBottom = (gridy == 0) ? 12 : 14;
        int padLeft = isFirstCol ? 16 : 8;
        int padRight = isLastCol ? 16 : 8;

        cell.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, hasBottomBorder ? 1 : 0, 0, UI.COLOR_BORDER),
                new EmptyBorder(padTop, padLeft, padBottom, padRight)
        ));
        cell.add(comp, BorderLayout.CENTER);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = gridx;
        gbc.gridy = gridy;
        gbc.weightx = weightx;
        gbc.fill = GridBagConstraints.BOTH;
        grid.add(cell, gbc);
    }

    private JLabel createHeaderLabel(String text, int align) {
        JLabel label = new JLabel(text, align);
        label.setFont(new Font(UI.FONT, Font.BOLD, 12));
        label.setForeground(UI.COLOR_TEXT_SUB);
        return label;
    }

    private JLabel createValueLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.RIGHT);
        label.setFont(new Font(UI.FONT, Font.PLAIN, 13));
        label.setForeground(UI.COLOR_TEXT_MAIN);
        return label;
    }

    private JLabel createStatusBadge(String status) {
        String labelText;
        Color bg;
        Color fg;

        switch (status) {
            case "UPCOMING" -> {
                labelText = "개봉 예정";
                bg = UI.COLOR_BADGE_UPCOMING_BG;
                fg = UI.COLOR_BADGE_UPCOMING_FG;
            }
            case "ENDED" -> {
                labelText = "종영";
                bg = UI.COLOR_BADGE_ENDED_BG;
                fg = UI.COLOR_BADGE_ENDED_FG;
            }
            case "SUSPENDED" -> {
                labelText = "판매 중지";
                bg = UI.COLOR_BADGE_ENDED_BG;
                fg = UI.COLOR_BADGE_ENDED_FG;
            }
            default -> {
                labelText = "상영 중";
                bg = UI.COLOR_BADGE_SHOWING_BG;
                fg = UI.COLOR_BADGE_SHOWING_FG;
            }
        }

        JLabel badge = new JLabel(labelText, SwingConstants.CENTER);
        badge.setFont(new Font(UI.FONT, Font.BOLD, 10));
        badge.setOpaque(true);
        badge.setBackground(bg);
        badge.setForeground(fg);
        badge.setBorder(new EmptyBorder(3, 8, 3, 8));
        return badge;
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
}