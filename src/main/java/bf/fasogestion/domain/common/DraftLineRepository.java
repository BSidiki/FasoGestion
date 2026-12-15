package bf.fasogestion.domain.common;

import org.springframework.data.repository.NoRepositoryBean;

/**
 * Lignes d'un document (vente, achat, reception, retour, transfert, inventaire, allocation).
 * La suppression est permise par V5 ; les triggers la refusent (FG006) si le document n'est plus
 * en brouillon.
 */
@NoRepositoryBean
public interface DraftLineRepository<T, ID> extends StoreScopedRepository<T, ID> {

    void delete(T entity);

    void deleteAll(Iterable<? extends T> entities);
}
