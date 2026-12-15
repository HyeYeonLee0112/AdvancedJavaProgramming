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
import java.awt.AlphaComposite;
import java.awt.FontMetrics;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import cinema.client.UI;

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
    private BufferedImage prevBackdropImage;
    private float focusY = 0.5f;
    private float prevFocusY;
    private String prevMovieTitle;
    private float fadeAlpha = 1.0f;
    private Timer fadeTimer;

    // UI 컴포넌트
    private JLabel titleLabel;
    private JLabel metaLabel;
    private JLabel synopsisLabel;
    private JButton reserveButton;
    private JButton detailButton;
    private static final int SYNOPSIS_MAX_WIDTH = 320;
    
    public HeroBannerPanel() {
        setLayout(new BorderLayout());
        setOpaque(false); // 둥근 모서리 바깥쪽 투명 처리
        setPreferredSize(new Dimension(0, 190));
        setMinimumSize(new Dimension(0, 190));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, 190));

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
        contentPanel.setBorder(BorderFactory.createEmptyBorder(14, 28, 14, 20));

        // 1. 상단 태그 ("추천 상영작")
        JLabel tagLabel = UI.addLabel("추천 상영작", UI.COLOR_SELECTED_SEAT, new Font(UI.FONT, Font.BOLD, 11));
        tagLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 2. 영화 제목
        titleLabel = UI.addLabel(movieTitle, Color.WHITE, new Font(UI.FONT, Font.BOLD, 24));
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 3. 관람등급 / 장르 / 러닝타임
        metaLabel = UI.addLabel(formatMetaText(), Color.LIGHT_GRAY, new Font(UI.FONT, Font.PLAIN, 12));
        metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 4. 줄거리 요약
        synopsisLabel = UI.addLabel(formatSynopsisHtml(synopsis), UI.COLOR_TEXT_SUB, new Font(UI.FONT, Font.PLAIN, 12));
        synopsisLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 5. 버튼 영역 (가로 배치)
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttonPanel.setOpaque(false);
        buttonPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        reserveButton = UI.createBannerButton("예매", UI.COLOR_RED_BTN);
        detailButton = UI.createBannerButton("영화 상세", UI.COLOR_DARK_BTN);

        buttonPanel.add(reserveButton);
        buttonPanel.add(detailButton);

        // 컴포넌트 간 수직 여백 배치
        contentPanel.add(tagLabel);
        contentPanel.add(Box.createVerticalStrut(3));
        contentPanel.add(titleLabel);
        contentPanel.add(Box.createVerticalStrut(3));
        contentPanel.add(metaLabel);
        contentPanel.add(Box.createVerticalStrut(5));
        contentPanel.add(synopsisLabel);
        contentPanel.add(Box.createVerticalStrut(10));
        contentPanel.add(buttonPanel);

        add(contentPanel, BorderLayout.WEST);
    }
    
 // API 데이터를 받아 화면을 갱신하는 메서드
    public void updateBannerData(String title, String age, String genre, String time, String synopsis, String imageUrl) {
        boolean sameBackdrop = java.util.Objects.equals(backdropUrl, imageUrl)
                && java.util.Objects.equals(movieTitle, title);
        String previousTitle = this.movieTitle;

        this.movieTitle = title;
        this.ageRating = age;
        this.genre = genre;
        this.runningTime = time;
        this.synopsis = synopsis;
        this.backdropUrl = imageUrl;

        titleLabel.setText(this.movieTitle);
        metaLabel.setText(formatMetaText());
        synopsisLabel.setText(formatSynopsisHtml(this.synopsis));

        // 상세 조회가 끝나도 같은 배너를 다시 읽거나 전환하지 않음
        if (sameBackdrop) return;
        this.prevMovieTitle = previousTitle;
        if (imageUrl != null && !imageUrl.isEmpty()) {
            loadImage(imageUrl);
        } else {
            showBackdrop(imageUrl, null);
        }
    }

    private void startFadeAnimation() {
        if (fadeTimer != null && fadeTimer.isRunning()) {
            fadeTimer.stop();
        }
        fadeAlpha = 0.0f;
        fadeTimer = new Timer(20, e -> {
            fadeAlpha += 0.08f;
            if (fadeAlpha >= 1.0f) {
                fadeAlpha = 1.0f;
                prevBackdropImage = null;
                fadeTimer.stop();
            }
            repaint();
        });
        fadeTimer.start();
    }

    private String formatMetaText() {
        return String.format("%s  /  %s  /  %s", ageRating, genre, runningTime);
    }
    
    private String formatSynopsisHtml(String text) {
        String safe = (text == null) ? "" : text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        return "<html><div style='width:" + SYNOPSIS_MAX_WIDTH + "px;'>" + safe + "</div></html>";
    }

    // 가로로 긴 배너에서도 주요 인물이 보이도록 원본 높이 기준으로 중심을 지정함
    private float backdropFocus(String path) {
        if (path == null) return 0.5f;
        return switch (path) {
            case "/movies/interstellar-hero.jpg", "/movies/soul-hero.jpg" -> 0.25f;
            case "/movies/lalaland-hero.jpg" -> 0.36f;
            case "/movies/parasite-hero.jpg", "/movies/extreme-job-hero.jpg",
                 "/movies/train-to-busan-hero.jpg", "/movies/your-name-hero.jpg",
                 "/movies/final-interview-hero.jpg", "/movies/coco-hero.jpg" -> 0.31f;
            case "/movies/inception-hero.jpg" -> 0.32f;
            case "/movies/fall2-hero.jpg" -> 0.45f;
            default -> 0.5f;
        };
    }

    private void loadImage(String resourcePath) {
        new Thread(() -> {
            BufferedImage image = readBackdrop(resourcePath);
            SwingUtilities.invokeLater(() -> showBackdrop(resourcePath, image));
        }).start();
    }

    private BufferedImage readBackdrop(String path) {
        URL url = getClass().getResource(path);
        try {
            return url == null ? null : ImageIO.read(url);
        } catch (java.io.IOException e) {
            System.err.println("추천 상영작 배경을 읽지 못했습니다. " + path);
            return null;
        }
    }

    // 늦게 도착한 이전 영화의 이미지가 현재 배너를 덮지 않도록 확인함
    private void showBackdrop(String path, BufferedImage image) {
        if (!java.util.Objects.equals(path, backdropUrl)) return;
        prevBackdropImage = backdropImage;
        prevFocusY = focusY;
        focusY = backdropFocus(path);
        backdropImage = image;
        startFadeAnimation();
    }

    private void drawRightBackdrop(Graphics2D g2, BufferedImage img, String fallbackTitle, float focus, int oneThirdX, int imageAreaWidth, int h) {
        if (img != null) {
            double imgAspect = (double) img.getWidth() / img.getHeight();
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
                drawY = Math.max(h - drawH, Math.min(0, Math.round(h / 2f - drawH * focus)));
            }
            g2.drawImage(img, drawX, drawY, drawW, drawH, null);
        } else {
            // 이미지가 없는 영화는 우측 2/3 영역에 어두운 배경 + 영화 제목 텍스트 표시
            g2.setColor(new Color(38, 46, 62));
            g2.fillRect(oneThirdX, 0, imageAreaWidth, h);

            if (fallbackTitle != null) {
                g2.setColor(new Color(255, 255, 255, 75));
                g2.setFont(new Font(UI.FONT, Font.BOLD, 26));
                FontMetrics fm = g2.getFontMetrics();
                int textX = oneThirdX + (imageAreaWidth - fm.stringWidth(fallbackTitle)) / 2;
                int textY = (h + fm.getAscent() - fm.getDescent()) / 2;
                g2.drawString(fallbackTitle, textX, textY);
            }
        }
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

        int oneThirdX = w / 3;
        int imageAreaWidth = w - oneThirdX;

        // 1. 우측 2/3 영역 그리기 (페이드 전환 지원)
        if (fadeAlpha < 1.0f) {
            drawRightBackdrop(g2, prevBackdropImage, prevMovieTitle, prevFocusY, oneThirdX, imageAreaWidth, h);
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, fadeAlpha));
            drawRightBackdrop(g2, backdropImage, movieTitle, focusY, oneThirdX, imageAreaWidth, h);
            g2.setComposite(AlphaComposite.SrcOver);
        } else {
            drawRightBackdrop(g2, backdropImage, movieTitle, focusY, oneThirdX, imageAreaWidth, h);
        }

        // 2. 좌측 1/3 영역 단색 채우기 (COLOR_NAV_BG)
        g2.setColor(UI.COLOR_NAV_BG);
        g2.fillRect(0, 0, oneThirdX, h);

        // 3. 1/3 지점 경계면 그라데이션 처리 (단색 -> 투명)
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
