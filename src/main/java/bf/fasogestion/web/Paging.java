package bf.fasogestion.web;

/** Bornes de pagination : page >= 0, taille entre 1 et 200. */
final class Paging {
    private Paging() {}

    static int page(int page) { return Math.max(0, page); }

    static int size(int size) { return Math.clamp(size, 1, 200); }
}
