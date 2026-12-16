package bf.fasogestion.domain.common;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

/** Table de liaison a cle composite rattachee a une entreprise (boutique-depot, utilisateur-role...). */
@NoRepositoryBean
public interface AssociationRepository<T, ID> extends Repository<T, ID> {

    Optional<T> findById(ID id);

    List<T> findByStoreId(UUID storeId);

    <S extends T> S save(S entity);

    <S extends T> S saveAndFlush(S entity);

    void delete(T entity);
}
