package cinema.client.home;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.net.URL;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

import cinema.client.auth.UI;

public class HeroBannerPanel extends JPanel {

    // ======================= API 데이터 변수 선언부 =======================
    private String movieTitle;      // api 변수 (영화 제목)
    private String ageRating;       // api 변수 (관람 등급, 예: 12세 관람가)
    private String genre;           // api 변수 (장르, 예: SF)
    private String runningTime;     // api 변수 (상영 시간, 예: 155분)
    private String synopsis;        // api 변수 (한 줄 줄거리)
    private String backdropUrl;     // api 변수 (배경 이미지 URL 또는 경로)
    // ==================================================================

    private BufferedImage backdropImage;

    // UI 컴포넌트
    private JLabel titleLabel;
    private JLabel metaLabel;
    private JLabel synopsisLabel;
    private JButton reserveButton;
    private JButton detailButton;

    public HeroBannerPanel() {
        setLayout(new BorderLayout());
        setOpaque(false); // 둥근 모서리 바깥쪽 투명 처리
        setPreferredSize(new Dimension(1000, 230));

        // 초기 더미 데이터 (API 연동 전 확인용)
        this.movieTitle = "듄";
        this.ageRating = "12세 관람가";
        this.genre = "SF";
        this.runningTime = "155분";
        this.synopsis = "사막 행성 아라키스에서 폴이 자신의 운명과 마주한다.";

        initUI();
    }

    private void initUI() {
        // 좌측 텍스트 및 버튼이 들어갈 투명 컨테이너
        JPanel contentPanel = new JPanel();
        contentPanel.setLayout(new BoxLayout(contentPanel, BoxLayout.Y_AXIS));
        contentPanel.setOpaque(false);
        contentPanel.setBorder(BorderFactory.createEmptyBorder(26, 36, 26, 20));

        // 1. 상단 태그 ("추천 상영작")
        JLabel tagLabel = UI.addLabel("추천 상영작", UI.COLOR_SELECTED_SEAT, new Font(UI.FONT, Font.BOLD, 12));
        tagLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 2. 영화 제목
        titleLabel = UI.addLabel(movieTitle, Color.WHITE, UI.FONT_BANNER_TITLE);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 3. 관람등급 / 장르 / 러닝타임
        metaLabel = UI.addLabel(formatMetaText(), Color.LIGHT_GRAY, new Font(UI.FONT, Font.PLAIN, 13));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 4. 줄거리 요약
        synopsisLabel = UI.addLabel(synopsis, UI.COLOR_TEXT_SUB, UI.FONT_BODY);
        synopsisLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 5. 버튼 영역 (가로 배치)
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttonPanel.setOpaque(false);
        buttonPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        reserveButton = UI.createBannerButton(movieTitle + " 예매", UI.COLOR_RED_BTN);
        detailButton = UI.createBannerButton("영화 상세", UI.COLOR_DARK_BTN);

        buttonPanel.add(reserveButton);
        buttonPanel.add(detailButton);

        // 컴포넌트 간 수직 여백 배치
        contentPanel.add(tagLabel);
        contentPanel.add(Box.createVerticalStrut(8));
        contentPanel.add(titleLabel);
        contentPanel.add(Box.createVerticalStrut(8));
        contentPanel.add(metaLabel);
        contentPanel.add(Box.createVerticalStrut(10));
        contentPanel.add(synopsisLabel);
        contentPanel.add(Box.createVerticalStrut(18));
        contentPanel.add(buttonPanel);

        add(contentPanel, BorderLayout.WEST);
    }

    // API 데이터를 받아 화면을 갱신하는 메서드
    public void updateBannerData(String title, String age, String genre, String time, String synopsis, String imageUrl) {
        this.movieTitle = title;
        this.ageRating = age;
        this.genre = genre;
        this.runningTime = time;
        this.synopsis = synopsis;
        this.backdropUrl = imageUrl;

        titleLabel.setText(this.movieTitle);
        metaLabel.setText(formatMetaText());
        synopsisLabel.setText(this.synopsis);
        reserveButton.setText(this.movieTitle + " 예매");

        loadImage("/movies/dune.jpg");
        repaint();
    }

    private String formatMetaText() {
        return String.format("%s  /  %s  /  %s", ageRating, genre, runningTime);
    }

    private void loadImage(String resourcePath) {
    	if (resourcePath == null || resourcePath.isEmpty()) return;

        new Thread(() -> {
            try {
                URL imageUrl = getClass().getResource(resourcePath);

                if (imageUrl == null) {
                    System.out.println("이미지를 찾을 수 없습니다: " + resourcePath);
                    return;
                }

                BufferedImage img = ImageIO.read(imageUrl);
                this.backdropImage = img;

                repaint();

            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        int w = getWidth();
        int h = getHeight();

        // 배너 전체 모서리 둥글게 클리핑 (arc: 16)
        g2.setClip(new RoundRectangle2D.Float(0, 0, w, h, 16, 16));

        // 1. 우측 2/3 영역에 영화 배경 이미지 그리기
        int oneThirdX = w / 3;
        int imageAreaWidth = w - oneThirdX;

        if (backdropImage != null) {
            // 우측 2/3 영역 비율에 맞춰 이미지 크롭/스케일링
            double imgAspect = (double) backdropImage.getWidth() / backdropImage.getHeight();
            double areaAspect = (double) imageAreaWidth / h;

            int drawW, drawH, drawX, drawY;
            if (imgAspect > areaAspect) {
                drawH = h;
                drawW = (int) (h * imgAspect);
                drawX = oneThirdX + (imageAreaWidth - drawW) / 2;
                drawY = 0;
            } else {
                drawW = imageAreaWidth;
                drawH = (int) (imageAreaWidth / imgAspect);
                drawX = oneThirdX;
                drawY = (h - drawH) / 2;
            }
            g2.drawImage(backdropImage, drawX, drawY, drawW, drawH, null);
        } else {
            // 이미지가 아직 로드되지 않았을 때의 기본 우측 배경색
            g2.setColor(new Color(40, 50, 68));
            g2.fillRect(oneThirdX, 0, imageAreaWidth, h);
        }

        // 2. 좌측 1/3 영역 단색 채우기 (COLOR_NAV_BG)
        g2.setColor(UI.COLOR_NAV_BG);
        g2.fillRect(0, 0, oneThirdX, h);

        // 3. 1/3 지점 경계면 그라데이션 처리 (단색 -> 투명)
        // 1/3 지점부터 시작해 배너 전체 너비의 약 55% 지점까지 부드럽게 풀어줌
        int gradientStart = oneThirdX;
        int gradientEnd = (int) (w * 0.55); 

        Color solidNav = UI.COLOR_NAV_BG;
        Color transparentNav = new Color(solidNav.getRed(), solidNav.getGreen(), solidNav.getBlue(), 0);

        GradientPaint gradient = new GradientPaint(
                gradientStart, 0, solidNav,
                gradientEnd, 0, transparentNav
        );
        g2.setPaint(gradient);
        g2.fillRect(gradientStart, 0, gradientEnd - gradientStart, h);

        g2.dispose();
    }

    // 버튼 이벤트 연결용 Getter
    public JButton getReserveButton() {
        return reserveButton;
    }

    public JButton getDetailButton() {
        return detailButton;
    }
}
