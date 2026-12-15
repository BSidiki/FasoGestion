package bf.fasogestion.domain.common;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

/** Referentiel commun a toutes les entreprises (unites, permissions, formules), en lecture seule. */
@NoRepositoryBean
public interface GlobalReferenceRepository<T, ID> extends Repository<T, ID> {

    Optional<T> findById(ID id);

    List<T> findAll(Sort sort);
}
