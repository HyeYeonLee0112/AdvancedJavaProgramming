package cinema.client.check;

import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Image;
import java.net.URL;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

// 홈 화면에서 영화 목록과 상세 API를 호출하는 방법을 작은 Swing 창으로 보여 줌.
public final class MovieHomeExample extends JPanel {
    private final MovieClient movieClient;
    private final JLabel status = new JLabel("상영작을 불러오는 중…");
    private final JList<MovieSummary> movieList = new JList<>();
    private final JButton detailButton = new JButton("영화 정보");
    private final JTextArea detailText = new JTextArea(14, 34);
    private final JLabel poster = new JLabel("", JLabel.CENTER);
    private final JLabel backdrop = new JLabel("", JLabel.CENTER);

    // 조회 결과와 앱에서 읽어 온 이미지를 화면을 갱신하는 쪽으로 전달함.
    private record MoviePreview(MovieDetailResult result, ImageIcon poster, ImageIcon backdrop) {
    }

    // 소켓으로 영화 정보를 조회하는 예제 창을 엶.
    public static void main(String[] args) {
        FlatLightLaf.setup();
        SwingUtilities.invokeLater(() -> {
            JFrame window = new JFrame("홈 영화 조회 예제");
            window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            window.setContentPane(new MovieHomeExample(new SocketMovieClient()));
            window.pack();
            window.setLocationRelativeTo(null);
            window.setVisible(true);
        });
    }

    // 상영작 선택과 상세 표시 영역을 구성하고 목록부터 요청함.
    MovieHomeExample(MovieClient movieClient) {
        super(new BorderLayout(16, 8));
        this.movieClient = movieClient;
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        movieList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        detailButton.setEnabled(false);
        detailButton.addActionListener(event -> loadSelectedMovie());

        JScrollPane listScroll = new JScrollPane(movieList);
        listScroll.setPreferredSize(new Dimension(260, 240));
        JPanel selection = new JPanel(new BorderLayout(0, 8));
        selection.add(listScroll, BorderLayout.CENTER);
        selection.add(detailButton, BorderLayout.SOUTH);

        detailText.setEditable(false);
        detailText.setLineWrap(true);
        detailText.setWrapStyleWord(true);
        detailText.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        poster.setPreferredSize(new Dimension(142, 205));
        poster.setVerticalAlignment(JLabel.TOP);
        backdrop.setVisible(false);

        JPanel details = new JPanel(new BorderLayout(12, 8));
        details.setPreferredSize(new Dimension(520, 400));
        details.add(backdrop, BorderLayout.NORTH);
        details.add(poster, BorderLayout.WEST);
        details.add(new JScrollPane(detailText), BorderLayout.CENTER);

        add(status, BorderLayout.NORTH);
        add(selection, BorderLayout.WEST);
        add(details, BorderLayout.CENTER);

        loadMovies();
    }

    // 화면이 멈추지 않도록 목록 조회를 별도 스레드에서 실행함.
    private void loadMovies() {
        new SwingWorker<MovieListResult, Void>() {
            // 서버에 상영작 목록을 요청함.
            @Override
            protected MovieListResult doInBackground() {
                return movieClient.listMovies();
            }

            // 조회가 끝나면 Swing 화면에 목록이나 실패 이유를 표시함.
            @Override
            protected void done() {
                try {
                    showMovies(get());
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    status.setText("상영작 조회가 중단됐습니다.");
                } catch (ExecutionException error) {
                    status.setText("상영작을 불러오지 못했습니다.");
                }
            }
        }.execute();
    }

    // 목록을 채우고 첫 작품을 대표 영화로 선택해 상세를 조회함.
    private void showMovies(MovieListResult result) {
        boolean failed = !result.success();
        if (failed) {
            status.setText("상영작을 불러오지 못했습니다 (" + result.errorCode() + ").");
            return;
        }

        MovieSummary[] movies = result.movies().toArray(MovieSummary[]::new);
        boolean isEmpty = movies.length == 0;
        if (isEmpty) {
            status.setText("현재 상영작이 없습니다.");
            return;
        }

        movieList.setListData(movies);
        status.setText("현재 상영작 " + movies.length + "편");
        movieList.setSelectedIndex(0);
        loadSelectedMovie();
    }

    // 선택한 영화의 ID로 상세를 요청하고 응답이 올 때까지 중복 요청을 막음.
    private void loadSelectedMovie() {
        MovieSummary selected = movieList.getSelectedValue();
        boolean hasNoSelection = selected == null;
        if (hasNoSelection) {
            return;
        }

        movieList.setEnabled(false);
        detailButton.setEnabled(false);
        poster.setIcon(null);
        poster.setText("");
        backdrop.setIcon(null);
        backdrop.setVisible(false);
        detailText.setText(selected.title() + "의 정보를 불러오는 중…");
        new SwingWorker<MoviePreview, Void>() {
            // 영화 상세를 요청하고 서버가 보낸 경로로 앱 안의 JPEG를 읽음.
            @Override
            protected MoviePreview doInBackground() {
                MovieDetailResult result = movieClient.getMovie(selected.movieId());
                boolean detailFailed = !result.success();
                if (detailFailed) {
                    return new MoviePreview(result, null, null);
                }

                MovieDetail movie = result.movie();
                ImageIcon posterImage = loadImage(movie.summary().posterRef(), 142, 205);
                ImageIcon backdropImage = loadImage(movie.backdropRef(), 520, 145);
                return new MoviePreview(result, posterImage, backdropImage);
            }

            // 상세 조회 결과를 표시하고 다음 영화도 선택할 수 있게 함.
            @Override
            protected void done() {
                try {
                    MoviePreview preview = get();
                    MovieDetailResult result = preview.result();
                    boolean detailSucceeded = result.success();
                    if (detailSucceeded) {
                        showDetail(preview);
                    } else {
                        detailText.setText("영화 정보를 불러오지 못했습니다 (" + result.errorCode() + ").");
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    detailText.setText("영화 정보 조회가 중단됐습니다.");
                } catch (ExecutionException error) {
                    detailText.setText("영화 정보를 불러오지 못했습니다.");
                } finally {
                    movieList.setEnabled(true);
                    detailButton.setEnabled(true);
                }
            }
        }.execute();
    }

    // 포스터, 대표 배경, 줄거리를 함께 표시함.
    private void showDetail(MoviePreview preview) {
        poster.setIcon(preview.poster());
        boolean hasNoPoster = preview.poster() == null;
        if (hasNoPoster) {
            poster.setText("포스터 없음");
        }
        backdrop.setIcon(preview.backdrop());
        boolean hasBackdrop = preview.backdrop() != null;
        backdrop.setVisible(hasBackdrop);

        MovieDetail movie = preview.result().movie();
        MovieSummary summary = movie.summary();
        detailText.setText("""
                %s

                %s · %s · %d분
                개봉일 %s

                %s
                """.formatted(summary.title(), summary.genre(), summary.rating(),
                summary.runtimeMinutes(), movie.releaseDate(), movie.synopsis()));
        detailText.setCaretPosition(0);
    }

    // 앱에 포함된 이미지를 찾아 원본 비율을 유지한 채 표시 크기에 맞춤.
    private static ImageIcon loadImage(String resourcePath, int maxWidth, int maxHeight) {
        boolean isMissingPath = resourcePath == null || resourcePath.isBlank();
        if (isMissingPath) {
            return null;
        }

        URL resource = MovieHomeExample.class.getResource(resourcePath);
        boolean isMissingResource = resource == null;
        if (isMissingResource) {
            return null;
        }

        ImageIcon original = new ImageIcon(resource);
        int width = original.getIconWidth();
        int height = original.getIconHeight();
        boolean isInvalidImage = width <= 0 || height <= 0;
        if (isInvalidImage) {
            return null;
        }

        double scale = Math.min((double) maxWidth / width, (double) maxHeight / height);
        int displayWidth = Math.max(1, (int) Math.round(width * scale));
        int displayHeight = Math.max(1, (int) Math.round(height * scale));
        Image scaled = original.getImage().getScaledInstance(displayWidth, displayHeight, Image.SCALE_SMOOTH);
        return new ImageIcon(scaled);
    }
}
