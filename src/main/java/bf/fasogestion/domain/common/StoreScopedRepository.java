package bf.fasogestion.domain.common;

import org.springframework.data.repository.NoRepositoryBean;

/**
 * Table rattachee a une entreprise que l'application peut creer et modifier (colonnes non protegees).
 * Pas de suppression : le role applicatif n'a pas le droit DELETE sur ces tables (V5).
 * <p>
 * Apres un appel de fonction SQL (FasoGestionSql), relire l'entite avec {@code EntityManager.refresh}
 * ou une nouvelle requete : statut, montants et stock ont ete changes par la base.
 */
@NoRepositoryBean
public interface StoreScopedRepository<T, ID> extends ReadOnlyStoreScopedRepository<T, ID> {

    <S extends T> S save(S entity);

    <S extends T> S saveAndFlush(S entity);

    <S extends T> java.util.List<S> saveAll(Iterable<S> entities);

    void flush();
}
