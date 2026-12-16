package bf.fasogestion.common;

import java.util.List;

/** Page de resultats renvoyee par l'API (format stable, independant de Spring Data). */
public record PageResult<T>(List<T> items, int page, int size, long total) {
    public static <T> PageResult<T> of(List<T> items, int page, int size, long total) {
        return new PageResult<>(items, page, size, total);
    }
}
