package cinema.client.check;

import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketMovieClient;

// Swing 화면을 연결하기 전에 영화 조회가 되는지 콘솔에서 확인함.
public final class MovieReadCheck {
    // 서버에 목록과 상세를 요청하고 받은 값을 콘솔에 표시함.
    public static void main(String[] args) {
        MovieClient client = new SocketMovieClient();
        var list = client.listMovies();
        boolean isFailed = !list.success();
        if (isFailed) {
            System.out.println(list.errorCode());
            return;
        }

        System.out.println("상영작 " + list.movies().size() + "편");
        for (var movie : list.movies()) {
            System.out.println(movie.movieId() + " " + movie.title());
        }

        boolean hasMovie = !list.movies().isEmpty();
        if (hasMovie) {
            long featuredId = list.movies().getFirst().movieId();
            var detail = client.getMovie(featuredId);
            boolean detailSucceeded = detail.success();
            if (detailSucceeded) {
                System.out.println(detail.movie().synopsis());
            } else {
                System.out.println(detail.errorCode());
            }
        }

        System.out.println("0번 조회 " + client.getMovie(0).errorCode());
        System.out.println("없는 영화 조회 " + client.getMovie(99999L).errorCode());
    }
}
