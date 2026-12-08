package cinema.client;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.util.List;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.formdev.flatlaf.FlatLightLaf;

import cinema.client.auth.AuthPanel;
import cinema.client.auth.NavBarPanel;
import cinema.client.booking.QuickBookingPanel;
import cinema.client.home.HomePanel;
import cinema.client.movie.MoviePanel;
import cinema.client.booking.SingleMovieBookingPanel;
import cinema.client.booking.BookingConfirmPanel;
import cinema.client.seat.SeatPanel;
import cinema.client.transport.AuthClient;
import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;


public class ClientMain extends JFrame {
    private static CardLayout cardLayout;
    private static JPanel contentPanel;
    private static NavBarPanel navBarPanel;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(ClientMain::showWindow);
    }

    private static void showWindow() {
        if (!FlatLightLaf.setup()) {
            throw new IllegalStateException("FlatLaf 설정에 실패했습니다.");
        }

        JFrame frame = new JFrame("영화 예매");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JPanel rootPanel = new JPanel(new BorderLayout());

        navBarPanel = new NavBarPanel(ClientMain::showPage);
        rootPanel.add(navBarPanel, BorderLayout.NORTH);

        cardLayout = new CardLayout();
        contentPanel = new JPanel(cardLayout);
        
        // client 객체 생성
        AuthClient authClient = new SocketAuthClient();
        MovieClient movieClient = new SocketMovieClient();

        // 영화 목록 API 호출
        MovieListResult movieListResult = movieClient.listMovies();

        // API 응답 확인
        List<MovieSummary> movies;

        if (movieListResult.success()) {
            movies = movieListResult.movies();
            System.out.println("영화 목록 조회 성공: " + movies.size() + "편");

        } else {
            movies = List.of();
            JOptionPane.showMessageDialog(
                    frame,
                    "영화 목록을 불러오지 못했습니다: " + movieListResult.errorCode()
            );
        }

        AuthPanel authPanel = new AuthPanel(authClient, result -> {
            JOptionPane.showMessageDialog(frame, result.displayName() + "님, 로그인됐어요.");
            showPage("HOME");
        });

        
        // 예매 내용 확인 창
        BookingConfirmPanel bookingConfirmPanel = new BookingConfirmPanel(
                () -> {
                    // '좌석 수정' 클릭 시 이전 좌석 선택 화면으로 복귀
                    showPage("SEAT");
                },
                confirmedResult -> {
                    // 추후 S07 모의 결제 화면으로 전달
                    System.out.println("모의 결제로 이동 - 최종금액: " + confirmedResult.totalPrice());
                }
        );
        
        SeatPanel seatPanel = new SeatPanel(
                selectionResult -> {
                    bookingConfirmPanel.setBookingData(selectionResult);
                    showPage("CONFIRM");
                },
                () -> {
                    showPage("MOVIE_SHOWTIME");
                }
        );
        
        // 개별 영화 예매 탭
        final SingleMovieBookingPanel[] singlePanelHolder = new SingleMovieBookingPanel[1];
        singlePanelHolder[0] = new SingleMovieBookingPanel(
                movieClient,
                movies,
                showtimeId -> {
                    ShowtimeSummary chosenShowtime = singlePanelHolder[0].getSelectedShowtime();
                    MovieSummary chosenMovie = singlePanelHolder[0].getSelectedMovie();
                    seatPanel.loadShowtime(chosenMovie, chosenShowtime);
                    showPage("SEAT");
                }
        );
        SingleMovieBookingPanel singleMovieBookingPanel = singlePanelHolder[0];

        // 영화 탭
        MoviePanel moviePanel = new MoviePanel(
                movies,
                movieSummary -> {
                    MovieDetailResult result = movieClient.getMovie(movieSummary.movieId());
                    return result.success() ? result.movie() : null;
                },
                selectedMovie -> {
                    showPage("MOVIE_SHOWTIME");
                }
        );

        // 3. HomePanel 콜백 수정
        HomePanel homePanel = new HomePanel(
                movies,
                movieSummary -> {
                    MovieDetailResult result = movieClient.getMovie(movieSummary.movieId());
                    return result.success() ? result.movie() : null;
                },
                selectedMovie -> {
                	singleMovieBookingPanel.selectMovie(selectedMovie);
                    showPage("MOVIE_SHOWTIME");
                },
                () -> {
                    showPage("MOVIES");
                }
        );

        // 4. CardLayout에 등록
        contentPanel.add(singleMovieBookingPanel, "MOVIE_SHOWTIME");
        
//        BookingPanel bookingPanel = new BookingPanel(movieClient, today, openSeats)
        QuickBookingPanel quickBookingPanel =
                new QuickBookingPanel(
                        movieClient,
                        movies,
                        showtimeId -> {
                            // 추후 좌석 선택 화면 연결
                            System.out.println("선택한 회차 ID: " + showtimeId);
                        }
                );
        
        contentPanel.add(quickBookingPanel, "BOOKING");
        contentPanel.add(bookingConfirmPanel, "CONFIRM");
        contentPanel.add(seatPanel, "SEAT");
        contentPanel.add(homePanel, "HOME");
        contentPanel.add(authPanel, "AUTH");
        contentPanel.add(moviePanel, "MOVIES");
//        contentPanel.add(bookingPanel, "BOOKING");
//        contentPanel.add(createPlaceholderPanel("예매 화면"), "BOOKING");
        contentPanel.add(createPlaceholderPanel("예매 내역 화면"), "HISTORY");

        rootPanel.add(contentPanel, BorderLayout.CENTER);

        showPage("HOME");

        frame.setContentPane(rootPanel);
        frame.pack();
        frame.setSize(1100, 750);
        frame.setMinimumSize(new Dimension(1000, 800));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    public static void showPage(String pageKey) {
        cardLayout.show(contentPanel, pageKey);
        navBarPanel.setActivePage(pageKey);
    }

    private static JPanel createPlaceholderPanel(String title) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(new Color(244, 246, 249));
        JLabel label = new JLabel(title);
        label.setFont(new Font("Malgun Gothic", Font.BOLD, 22));
        panel.add(label);
        return panel;
    }
}