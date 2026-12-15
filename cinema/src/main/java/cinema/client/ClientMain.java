package cinema.client;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.List;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import cinema.client.auth.AuthPanel;
import cinema.client.auth.NavBarPanel;
import cinema.client.home.HomePanel;
import cinema.client.movie.MoviePanel;
import cinema.client.admin.AdminLoginPanel;
import cinema.client.booking.*;
import cinema.client.booking.SeatPanel.SeatSelectionResult;
import cinema.client.transport.*;
import cinema.client.admin.*;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.ShowtimeSummary;

import com.formdev.flatlaf.FlatLightLaf;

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
        final String[] adminToken = {null};
        final String[] pendingPageAfterLogin = {null};

        final SeatSelectionResult[] pendingPaymentSelection = {null};
        final PaymentPanel[] paymentPanelHolder = new PaymentPanel[1];
        final SeatPanel[] seatPanelHolder = new SeatPanel[1];
        final BookingConfirmPanel[] confirmPanelHolder = new BookingConfirmPanel[1];
        final Long[] activeHoldId = {null};
        
        BookingClient bookingClient = new SocketBookingClient();
        AuthClient authClient = new SocketAuthClient();
        MovieClient movieClient = new SocketMovieClient();
        AdminClient adminClient = new SocketAdminClient();
        final BookingHistoryPanel[] historyPanelHolder = new BookingHistoryPanel[1];
        final AuthPanel[] authPanelHolder = new AuthPanel[1];
        final AdminManageMovies[] adminManageMoviesHolder = new AdminManageMovies[1];
        final AdminScreeningSchedule[] adminScreeningScheduleHolder = new AdminScreeningSchedule[1];
        final AdminReservationStatus[] adminReservationStatusHolder = new AdminReservationStatus[1];
        final AdminStatistics[] adminStatisticsHolder = new AdminStatistics[1];

        Runnable releaseActiveHold = () -> {
            Long holdToRelease = activeHoldId[0];
            String token = sessionToken[0];
            activeHoldId[0] = null;
            if (holdToRelease != null && token != null) {
                new SwingWorker<Void, Void>() {
                    @Override
                    protected Void doInBackground() {
                        bookingClient.releaseSeatHold(new ReleaseSeatHoldRequest(token, holdToRelease));
                        return null;
                    }
                }.execute();
            }
        };

        navBarPanel = new NavBarPanel(
                page -> {
                    if ("PAYMENT".equals(currentPageKey) && paymentPanelHolder[0] != null) {
                        if (paymentPanelHolder[0].hasUnconfirmedAttempt()) {
                            JOptionPane.showMessageDialog(
                                    frame,
                                    "결제 처리 중이거나 아직 확정 여부가 확인되지 않은 예매가 있습니다.\n결과 확인을 먼저 완료해 주세요.",
                                    "이동 제한",
                                    JOptionPane.WARNING_MESSAGE
                            );
                            return;
                        }
                        if (!"PAYMENT".equals(page)) {
                            paymentPanelHolder[0].stopTimer();
                            releaseActiveHold.run();
                        }
                    }

                    if ("AUTH".equals(page) || "SIGN_UP".equals(page)) {
                        pendingPageAfterLogin[0] = null;
                        pendingPaymentSelection[0] = null;
                        if (authPanelHolder[0] != null) {
                            if ("SIGN_UP".equals(page)) {
                                authPanelHolder[0].showSignUp();
                            } else {
                                authPanelHolder[0].showLogin();
                            }
                        }
                    }

                    if ("HISTORY".equals(page)) {
                        if (!isLoggedIn[0]) {
                            pendingPageAfterLogin[0] = "HISTORY";
                            JOptionPane.showMessageDialog(frame, "예매 내역을 조회하려면 먼저 로그인해 주세요.");
                            showPage("AUTH");
                            return;
                        }
                        showPage("HISTORY");
                        if (historyPanelHolder[0] != null) {
                            historyPanelHolder[0].loadMyBookings();
                        }
                        return;
                    }

                    if ("ADMIN_AUTH".equals(page)) {
                        if (adminToken[0] != null && !adminToken[0].isBlank()) {
                            showPage("ADMIN_HOME");
                        } else {
                            showPage("ADMIN_AUTH");
                        }
                        return;
                    }
                    showPage(page);
                },
                () -> {
                    if (paymentPanelHolder[0] != null) {
                        paymentPanelHolder[0].stopTimer();
                    }

                    final String tokenToLogout = sessionToken[0];
                    final Long holdToRelease = activeHoldId[0];

                    activeHoldId[0] = null;
                    isLoggedIn[0] = false;
                    sessionToken[0] = null;
                    pendingPaymentSelection[0] = null;
                    pendingPageAfterLogin[0] = null;

                    if (historyPanelHolder[0] != null) {
                        historyPanelHolder[0].clearBookings();
                    }
                    navBarPanel.setLoggedInUser(null);

                    if (tokenToLogout != null && !tokenToLogout.isBlank()) {
                        new SwingWorker<Void, Void>() {
                            @Override
                            protected Void doInBackground() {
                                if (holdToRelease != null) {
                                    try {
                                        bookingClient.releaseSeatHold(
                                                new ReleaseSeatHoldRequest(tokenToLogout, holdToRelease)
                                        );
                                    } catch (Exception ignored) {
                                    }
                                }
                                try {
                                    authClient.logout(tokenToLogout);
                                } catch (Exception ignored) {
                                }
                                return null;
                            }
                        }.execute();
                    }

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
        
        Runnable logoutAdmin = () -> {
            String tokenToLogout = adminToken[0];
            adminToken[0] = null;
            if (adminManageMoviesHolder[0] != null) {
                adminManageMoviesHolder[0].clearMovies();
            }
            if (adminScreeningScheduleHolder[0] != null) {
                adminScreeningScheduleHolder[0].clearSchedules();
            }
            if (adminReservationStatusHolder[0] != null) {
                adminReservationStatusHolder[0].clearStatus();
            }
            if (adminStatisticsHolder[0] != null) {
                adminStatisticsHolder[0].clearStatistics();
            }
            if (tokenToLogout != null) {
                new SwingWorker<Void, Void>() {
                    @Override
                    protected Void doInBackground() {
                        authClient.logout(tokenToLogout);
                        return null;
                    }
                }.execute();
            }
            JOptionPane.showMessageDialog(frame, "관리자 로그아웃됐어요.");
            showPage("HOME");
        };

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

        Consumer<SeatSelectionResult> holdSeatsAndProceed = selection -> {
            if (selection == null || selection.showtime() == null || sessionToken[0] == null) {
                return;
            }
            confirmPanelHolder[0].setHoldingSeats(true);

            UUID attemptId = (selection.attemptId() != null) ? selection.attemptId() : UUID.randomUUID();
            AudienceCounts audience = new AudienceCounts(
                    selection.adultCount(),
                    selection.youthCount(),
                    selection.seniorCount(),
                    selection.preferentialCount()
            );
            SeatHoldRequest holdRequest = new SeatHoldRequest(
                    sessionToken[0],
                    attemptId,
                    selection.showtime().showtimeId(),
                    audience,
                    selection.seatIds()
            );

            new SwingWorker<SeatHoldResult, Void>() {
                @Override
                protected SeatHoldResult doInBackground() {
                    return bookingClient.holdSeats(holdRequest);
                }

                @Override
                protected void done() {
                    confirmPanelHolder[0].setHoldingSeats(false);
                    SeatHoldResult holdResult;
                    try {
                        holdResult = get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        holdResult = SeatHoldResult.failure(SeatHoldErrorCode.SERVER_ERROR);
                    } catch (ExecutionException e) {
                        holdResult = SeatHoldResult.failure(SeatHoldErrorCode.SERVER_ERROR);
                    }

                    if (!holdResult.success()) {
                        String errorMsg = switch (holdResult.errorCode()) {
                            case SESSION_EXPIRED -> "로그인 세션이 만료되었습니다. 다시 로그인해 주세요.";
                            case SHOWTIME_CLOSED -> "이미 상영이 시작되어 예매할 수 없는 회차입니다.";
                            case SHOWTIME_NOT_FOUND -> "선택한 상영 회차 정보를 찾을 수 없습니다.";
                            case SEAT_CONFLICT -> {
                                String seatsText = holdResult.conflictSeatIds().stream()
                                        .map(id -> seatPanelHolder[0].getSeatCodeById(id))
                                        .reduce((a, b) -> a + ", " + b)
                                        .orElse("");
                                yield seatsText.isEmpty()
                                        ? "선택한 좌석 중 이미 점유된 좌석이 있습니다."
                                        : "이미 선택되었거나 예매된 좌석입니다: " + seatsText;
                            }
                            case HOLD_EXPIRED -> "좌석 임시 확보 시간이 만료되었습니다. 다시 시도해 주세요.";
                            case NETWORK_ERROR -> "서버와 연결할 수 없습니다.";
                            case REQUEST_TIMEOUT -> "서버 응답 시간이 초과되었습니다.";
                            default -> "좌석을 확보하지 못했습니다.";
                        };
                        JOptionPane.showMessageDialog(frame, errorMsg, "좌석 확보 실패", JOptionPane.WARNING_MESSAGE);

                        if (holdResult.errorCode() == SeatHoldErrorCode.SEAT_CONFLICT) {
                            seatPanelHolder[0].reloadCurrentShowtimeSeatsAndDeselect(holdResult.conflictSeatIds());
                            showPage("SEAT");
                        }
                        return;
                    }

                    activeHoldId[0] = holdResult.holdId();
                    SeatSelectionResult heldSelection = selection.withHold(
                            selection.totalPrice(),
                            selection.discountAmount(),
                            selection.discountDescription(),
                            holdResult.holdId(),
                            holdResult.expiresAt(),
                            attemptId
                    );
                    paymentPanelHolder[0].setPaymentData(heldSelection);
                    showPage("PAYMENT");
                }
            }.execute();
        };
        
        AuthPanel authPanel = authPanelHolder[0] = new AuthPanel(authClient, result -> {
            isLoggedIn[0] = true;
            sessionToken[0] = result.sessionToken();
            navBarPanel.setLoggedInUser(result.displayName());
            JOptionPane.showMessageDialog(frame, result.displayName() + "님, 로그인됐어요.");
            if ("PAYMENT".equals(pendingPageAfterLogin[0]) && paymentPanelHolder[0] != null) {
                pendingPageAfterLogin[0] = null;
                showPage("PAYMENT");
                paymentPanelHolder[0].onRestoredAfterLogin();
            } else if (pendingPaymentSelection[0] != null) {
                SeatSelectionResult pending = pendingPaymentSelection[0];
                pendingPaymentSelection[0] = null;
                showPage("CONFIRM");
                holdSeatsAndProceed.accept(pending);
            } else if ("HISTORY".equals(pendingPageAfterLogin[0])) {
                pendingPageAfterLogin[0] = null;
                showPage("HISTORY");
                if (historyPanelHolder[0] != null) {
                    historyPanelHolder[0].loadMyBookings();
                }
            } else if (pendingPageAfterLogin[0] != null) {
                String target = pendingPageAfterLogin[0];
                pendingPageAfterLogin[0] = null;
                showPage(target);
            } else {
                showPage("HOME");
            }
        });

        // 예매 내역 창
        BookingHistoryPanel bookingHistoryPanel = new BookingHistoryPanel(
                bookingClient,
                () -> sessionToken[0],
                () -> {
                    isLoggedIn[0] = false;
                    sessionToken[0] = null;
                    navBarPanel.setLoggedInUser(null);
                    pendingPageAfterLogin[0] = "HISTORY";
                    showPage("AUTH");
                }
        );
        historyPanelHolder[0] = bookingHistoryPanel;
        contentPanel.add(bookingHistoryPanel, "HISTORY");

        BookingCompletePanel bookingCompletePanel = new BookingCompletePanel(
                () -> {
                    showPage("HISTORY");
                    bookingHistoryPanel.loadMyBookings();
                },
                () -> {
                    showPage("MOVIES");
                }
        );
        contentPanel.add(bookingCompletePanel, "COMPLETE");

        final String[] previousShowtimePage = {"MOVIE_SHOWTIME"};

        paymentPanelHolder[0] = new PaymentPanel(
                bookingClient,
                () -> sessionToken[0],
                paymentResult -> {
                    if (paymentResult.selection() != null && paymentResult.selection().showtime() != null) {
                        seatPanelHolder[0].markSeatsBooked(
                                paymentResult.selection().showtime().showtimeId(),
                                paymentResult.selection().selectedSeats()
                        );
                    }
                    activeHoldId[0] = null;
                    bookingCompletePanel.setCompleteData(paymentResult);
                    showPage("COMPLETE");
                },
                () -> {
                    releaseActiveHold.run();
                    showPage("CONFIRM");
                },
                conflictSeatIds -> {
                    activeHoldId[0] = null;
                    seatPanelHolder[0].reloadCurrentShowtimeSeatsAndDeselect(conflictSeatIds);
                    showPage("SEAT");
                },
                () -> {
                    activeHoldId[0] = null;
                    showPage(previousShowtimePage[0]);
                },
                () -> {
                    isLoggedIn[0] = false;
                    sessionToken[0] = null;
                    navBarPanel.setLoggedInUser(null);
                    pendingPageAfterLogin[0] = "PAYMENT";
                    showPage("AUTH");
                }
        );
        
        PaymentPanel paymentPanel = paymentPanelHolder[0];
        contentPanel.add(paymentPanel, "PAYMENT");

        BookingConfirmPanel bookingConfirmPanel = new BookingConfirmPanel(
                bookingClient,
                () -> {
                    // BookingConfirmPanel에서 '좌석 수정'으로 돌아갈 때 임시 확보 해제
                    releaseActiveHold.run();
                    showPage("SEAT");
                },
                confirmedResult -> {
                    if (!isLoggedIn[0] || sessionToken[0] == null) {
                        pendingPaymentSelection[0] = confirmedResult;
                        JOptionPane.showMessageDialog(frame, "결제를 진행하려면 먼저 로그인해 주세요.");
                        showPage("AUTH");
                        return;
                    }
                    holdSeatsAndProceed.accept(confirmedResult);
                }
        );
        confirmPanelHolder[0] = bookingConfirmPanel;

        SeatPanel seatPanel = new SeatPanel(
                movieClient,
                selectionResult -> {
                    bookingConfirmPanel.setBookingData(selectionResult);
                    showPage("CONFIRM");
                },
                () -> {
                    releaseActiveHold.run();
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
                (chosenMovie, chosenDate, chosenTimeBand) -> {
                    quickPanelHolder[0].applyQuickFilter(chosenMovie, chosenDate, chosenTimeBand);
                    showPage("BOOKING");
                },
                () -> {
                    showPage("MOVIES");
                }
        );

        // 4. CardLayout에 등록
        contentPanel.add(singleMovieBookingPanel, "MOVIE_SHOWTIME");
        
        contentPanel.add(quickBookingPanel, "BOOKING");
        contentPanel.add(bookingConfirmPanel, "CONFIRM");
        contentPanel.add(seatPanel, "SEAT");
        AdminLoginPanel adminLoginPanel = new AdminLoginPanel(
                authClient,
                result -> {
                    adminToken[0] = result.sessionToken();
                    showPage("ADMIN_HOME");
                    if (adminManageMoviesHolder[0] != null) {
                        adminManageMoviesHolder[0].loadMovies();
                    }
                },
                () -> {
                    showPage("HOME");
                }
        );

        Consumer<String> switchAdminTab = targetTab -> {
            showPage(targetTab);
            if ("ADMIN_HOME".equals(targetTab) && adminManageMoviesHolder[0] != null) {
                adminManageMoviesHolder[0].loadMovies();
            } else if ("ADMIN_SCHEDULE".equals(targetTab) && adminScreeningScheduleHolder[0] != null) {
                adminScreeningScheduleHolder[0].loadSchedules();
            } else if ("ADMIN_STATUS".equals(targetTab) && adminReservationStatusHolder[0] != null) {
                adminReservationStatusHolder[0].loadMoviesAndShowtimes();
            }
        };

        Runnable onAdminSessionInvalid = () -> {
            adminToken[0] = null;
            if (adminManageMoviesHolder[0] != null) {
                adminManageMoviesHolder[0].clearMovies();
            }
            if (adminScreeningScheduleHolder[0] != null) {
                adminScreeningScheduleHolder[0].clearSchedules();
            }
            if (adminReservationStatusHolder[0] != null) {
                adminReservationStatusHolder[0].clearStatus();
            }
            if (adminStatisticsHolder[0] != null) {
                adminStatisticsHolder[0].clearStatistics();
            }
            showPage("ADMIN_AUTH");
        };

        Runnable refreshAllMovieViews = () -> {
            new SwingWorker<MovieListResult, Void>() {
                @Override
                protected MovieListResult doInBackground() {
                    return movieClient.listMovies();
                }

                @Override
                protected void done() {
                    try {
                        MovieListResult res = get();
                        if (res.success()) {
                            List<MovieSummary> latestMovies = res.movies();
                            homePanel.updateMovies(latestMovies);
                            moviePanel.updateMovies(latestMovies);
                            singleMovieBookingPanel.updateMovies(latestMovies);
                            quickBookingPanel.updateMovies(latestMovies);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException ignored) {
                    }
                }
            }.execute();
        };

        AdminManageMovies adminManageMovies = new AdminManageMovies(
                adminClient,
                () -> adminToken[0],
                switchAdminTab,
                logoutAdmin,
                onAdminSessionInvalid,
                refreshAllMovieViews
        );
        adminManageMoviesHolder[0] = adminManageMovies;

        AdminScreeningSchedule adminScreeningSchedule = new AdminScreeningSchedule(
                adminClient,
                () -> adminToken[0],
                switchAdminTab,
                selectedRef -> {
                    showPage("ADMIN_STATUS");
                    if (adminReservationStatusHolder[0] != null) {
                        adminReservationStatusHolder[0].openFromSchedule(selectedRef);
                    }
                },
                logoutAdmin,
                onAdminSessionInvalid
        );
        adminScreeningScheduleHolder[0] = adminScreeningSchedule;

        AdminReservationStatus adminReservationStatus = new AdminReservationStatus(
                adminClient,
                () -> adminToken[0],
                switchAdminTab,
                logoutAdmin,
                onAdminSessionInvalid
        );
        adminReservationStatusHolder[0] = adminReservationStatus;

        AdminStatistics adminStatistics = new AdminStatistics(
                adminClient,
                () -> adminToken[0],
                switchAdminTab,
                logoutAdmin,
                onAdminSessionInvalid
        );
        adminStatisticsHolder[0] = adminStatistics;

        contentPanel.add(adminLoginPanel, "ADMIN_AUTH");
        contentPanel.add(adminManageMovies, "ADMIN_HOME");
        contentPanel.add(adminScreeningSchedule, "ADMIN_SCHEDULE");
        contentPanel.add(adminReservationStatus, "ADMIN_STATUS");
        contentPanel.add(adminStatistics, "ADMIN_STATS");
        contentPanel.add(homePanel, "HOME");
        contentPanel.add(authPanel, "AUTH");
        contentPanel.add(moviePanel, "MOVIES");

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
        String cardKey = "SIGN_UP".equals(pageKey) ? "AUTH" : pageKey;
        cardLayout.show(contentPanel, cardKey);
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
