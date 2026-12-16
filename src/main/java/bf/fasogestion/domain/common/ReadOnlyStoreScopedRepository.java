package bf.fasogestion.domain.common;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

/**
 * Lecture d'une table rattachee a une entreprise (colonne store_id).
 * <p>
 * Toutes les recherches prennent l'entreprise en premier parametre : il n'existe volontairement ni
 * {@code findById} ni {@code findAll}, pour qu'aucun service ne lise par megarde la donnee d'une autre
 * entreprise. Le storeId vient toujours de {@code CurrentUser}, jamais du corps de la requete.
 */
@NoRepositoryBean
public interface ReadOnlyStoreScopedRepository<T, ID> extends Repository<T, ID> {

    Optional<T> findByStoreIdAndId(UUID storeId, ID id);

    boolean existsByStoreIdAndId(UUID storeId, ID id);

    List<T> findByStoreId(UUID storeId, Sort sort);

    Page<T> findByStoreId(UUID storeId, Pageable pageable);
}
