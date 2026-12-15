package bf.fasogestion.domain.common;

import org.springframework.data.repository.NoRepositoryBean;

/** Journal en ajout seulement (audit, historique des prix) : creation et lecture, jamais de modification. */
@NoRepositoryBean
public interface AppendOnlyStoreScopedRepository<T, ID> extends ReadOnlyStoreScopedRepository<T, ID> {

    <S extends T> S save(S entity);
}
