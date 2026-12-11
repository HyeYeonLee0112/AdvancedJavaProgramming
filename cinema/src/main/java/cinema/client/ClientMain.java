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
import cinema.client.booking.SeatPanel;
import cinema.client.home.HomePanel;
import cinema.client.movie.MoviePanel;
import cinema.client.admin.AdminLoginPanel;
import cinema.client.booking.SingleMovieBookingPanel;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.client.booking.BookingConfirmPanel;
import cinema.client.booking.QuickBookingPanel;
import cinema.client.booking.PaymentPanel;
import cinema.client.booking.BookingCompletePanel;
import cinema.client.booking.BookingHistoryPanel;
import cinema.client.transport.AuthClient;
import cinema.client.transport.BookingClient;
import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketBookingClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;

public class ClientMain extends JFrame {
    private static CardLayout cardLayout;
    private static JPanel contentPanel;
    private static NavBarPanel navBarPanel;
    private static String currentPageKey = "HOME";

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

        final boolean[] isLoggedIn = {false};
        final String[] sessionToken = {null};
        final String[] pendingPageAfterLogin = {null};
        final Runnable[] pendingActionAfterLogin = {null};

        final SeatSelectionResult[] pendingPaymentSelection = {null};
        final PaymentPanel[] paymentPanelHolder = new PaymentPanel[1];
        final SeatPanel[] seatPanelHolder = new SeatPanel[1];

        navBarPanel = new NavBarPanel(
                page -> {
                    if ("HISTORY".equals(page) && !isLoggedIn[0]) {
                        pendingPageAfterLogin[0] = "HISTORY";
                        JOptionPane.showMessageDialog(frame, "예매 내역을 조회하려면 먼저 로그인해 주세요.");
                        showPage("AUTH");
                        return;
                    }
                    showPage(page);
                },
                () -> {
                    if (seatPanelHolder[0] != null) {
                        seatPanelHolder[0].releaseActiveHoldAndReload();
                    }
                    isLoggedIn[0] = false;
                    sessionToken[0] = null;
                    pendingPaymentSelection[0] = null;
                    pendingPageAfterLogin[0] = null;
                    pendingActionAfterLogin[0] = null;
                    navBarPanel.setLoggedInUser(null);
                    JOptionPane.showMessageDialog(frame, "로그아웃됐어요.");

                    if ("CONFIRM".equals(currentPageKey)
                            || "PAYMENT".equals(currentPageKey)
                            || "COMPLETE".equals(currentPageKey)
                            || "HISTORY".equals(currentPageKey)) {
                        showPage("HOME");
                    }
                }
        );
        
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
            isLoggedIn[0] = true;
            sessionToken[0] = result.sessionToken();
            navBarPanel.setLoggedInUser(result.displayName());
            JOptionPane.showMessageDialog(frame, result.displayName() + "님, 로그인됐어요.");
            if (pendingActionAfterLogin[0] != null) {
                Runnable action = pendingActionAfterLogin[0];
                pendingActionAfterLogin[0] = null;
                action.run();
            } else if (pendingPaymentSelection[0] != null) {
                SeatSelectionResult pending = pendingPaymentSelection[0];
                pendingPaymentSelection[0] = null;
                paymentPanelHolder[0].setPaymentData(pending);
                showPage("PAYMENT");
            } else if (pendingPageAfterLogin[0] != null) {
                String target = pendingPageAfterLogin[0];
                pendingPageAfterLogin[0] = null;
                showPage(target);
            } else {
                showPage("HOME");
            }
        });


        // 예매 내용 확인 창
        BookingHistoryPanel bookingHistoryPanel = new BookingHistoryPanel(
                (showtimeId, canceledSeats) -> seatPanelHolder[0].releaseBookedSeats(showtimeId, canceledSeats)
        );
        contentPanel.add(bookingHistoryPanel, "HISTORY");

        BookingCompletePanel bookingCompletePanel = new BookingCompletePanel(
                () -> {
                    showPage("HISTORY");
                },
                () -> {
                    showPage("MOVIES");
                }
        );
        contentPanel.add(bookingCompletePanel, "COMPLETE");

        paymentPanelHolder[0] = new PaymentPanel(
                paymentResult -> {
                    if (paymentResult.selection() != null && paymentResult.selection().showtime() != null) {
                        seatPanelHolder[0].markSeatsBooked(
                                paymentResult.selection().showtime().showtimeId(),
                                paymentResult.selection().selectedSeats()
                        );
                    }
                    seatPanelHolder[0].clearActiveHoldState();
                    bookingHistoryPanel.addBooking(paymentResult);
                    bookingCompletePanel.setCompleteData(paymentResult);
                    showPage("COMPLETE");
                },
                () -> {
                    showPage("CONFIRM");
                }
        );
        PaymentPanel paymentPanel = paymentPanelHolder[0];
        contentPanel.add(paymentPanel, "PAYMENT");

        BookingClient bookingClient = new SocketBookingClient();

        BookingConfirmPanel bookingConfirmPanel = new BookingConfirmPanel(
                () -> {
                    seatPanelHolder[0].releaseActiveHoldAndReload();
                    showPage("SEAT");
                },
                confirmedResult -> {
                    if (!isLoggedIn[0]) {
                        pendingPaymentSelection[0] = confirmedResult;
                        JOptionPane.showMessageDialog(frame, "결제를 진행하려면 먼저 로그인해 주세요.");
                        showPage("AUTH");
                        return;
                    }
                    paymentPanel.setPaymentData(confirmedResult);
                    showPage("PAYMENT");
                }
        );

        final String[] previousShowtimePage = {"MOVIE_SHOWTIME"};
        SeatPanel seatPanel = new SeatPanel(
                movieClient,
                bookingClient,
                () -> sessionToken[0],
                afterLoginAction -> {
                    pendingActionAfterLogin[0] = afterLoginAction;
                    JOptionPane.showMessageDialog(frame, "좌석을 선택 완료하려면 먼저 로그인해 주세요.");
                    showPage("AUTH");
                },
                selectionResult -> {
                    bookingConfirmPanel.setBookingData(selectionResult);
                    showPage("CONFIRM");
                },
                () -> {
                    showPage(previousShowtimePage[0]);
                }
        );
        seatPanelHolder[0] = seatPanel;
        
        // 개별 영화 예매 탭
        final SingleMovieBookingPanel[] singlePanelHolder = new SingleMovieBookingPanel[1];
        singlePanelHolder[0] = new SingleMovieBookingPanel(
                movieClient,
                movies,
                showtimeId -> {
                	ShowtimeSummary chosenShowtime = singlePanelHolder[0].getSelectedShowtime();
                    MovieSummary chosenMovie = singlePanelHolder[0].getSelectedMovie();
                    previousShowtimePage[0] = "MOVIE_SHOWTIME";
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
                item -> {
                    boolean hasMovie = item.originSummary != null;
                    if (hasMovie) {
                        // 이전 영화가 표시되지 않도록 회차 화면을 열기 전에 목록에서 고른 영화를 전달함
                        singleMovieBookingPanel.selectMovie(item.originSummary);
                        showPage("MOVIE_SHOWTIME");
                    }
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
        final QuickBookingPanel[] quickPanelHolder = new QuickBookingPanel[1];
        quickPanelHolder[0] = new QuickBookingPanel(
                movieClient,
                movies,
                showtimeId -> {
                    ShowtimeSummary chosenShowtime = quickPanelHolder[0].getSelectedShowtime();
                    MovieSummary chosenMovie = quickPanelHolder[0].getSelectedMovie();
                    previousShowtimePage[0] = "BOOKING";
                    seatPanel.loadShowtime(chosenMovie, chosenShowtime);
                    showPage("SEAT");
                }
        );
        QuickBookingPanel quickBookingPanel = quickPanelHolder[0];
        
        contentPanel.add(quickBookingPanel, "BOOKING");
        contentPanel.add(bookingConfirmPanel, "CONFIRM");
        contentPanel.add(seatPanel, "SEAT");
        AdminLoginPanel adminLoginPanel = new AdminLoginPanel(
                () -> {
                    showPage("ADMIN_HOME");
                },
                () -> {
                    showPage("HOME");
                }
        );

        contentPanel.add(adminLoginPanel, "ADMIN_AUTH");
        contentPanel.add(createPlaceholderPanel("관리자 화면 (추후 구현)"), "ADMIN_HOME");
        contentPanel.add(homePanel, "HOME");
        contentPanel.add(authPanel, "AUTH");
        contentPanel.add(moviePanel, "MOVIES");
//        contentPanel.add(bookingPanel, "BOOKING");
//        contentPanel.add(createPlaceholderPanel("예매 화면"), "BOOKING");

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
        currentPageKey = pageKey;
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
