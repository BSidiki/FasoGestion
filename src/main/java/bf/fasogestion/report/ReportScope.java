package bf.fasogestion.report;

import java.util.List;
import java.util.UUID;

/**
 * Perimetre d'un rapport, deja controle : entreprise de l'utilisateur, boutiques et depots retenus.
 * {@code null} = toutes les boutiques / tous les depots de l'entreprise ; liste vide = aucun (utilisateur
 * limite a des boutiques sans depot rattache).
 *
 * @param locations      boutiques (filtre des ventes, depenses, caisses)
 * @param salesDepots    depot choisi par l'utilisateur (filtre des ventes), sinon null
 * @param stockDepots    depots retenus pour le stock : le depot choisi, sinon ceux des boutiques retenues
 */
public record ReportScope(UUID storeId, List<UUID> locations, List<UUID> salesDepots, List<UUID> stockDepots,
                          String label) {

    /** Tableau PostgreSQL au format texte ("{a,b}"), ou null : passe avec CAST(:x AS uuid[]). */
    static String pgArray(List<UUID> ids) {
        if (ids == null) return null;
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) b.append(',');
            b.append(ids.get(i));
        }
        return b.append('}').toString();
    }

    String locs() { return pgArray(locations); }

    String salesDepotsArray() { return pgArray(salesDepots); }

    String stockDepotsArray() { return pgArray(stockDepots); }

    /** Un filtre de boutique est actif (choisi ou impose par les droits de l'utilisateur). */
    boolean restrictedToLocations() { return locations != null; }
}
