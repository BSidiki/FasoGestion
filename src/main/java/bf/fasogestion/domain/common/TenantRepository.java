package bf.fasogestion.domain.common;

import java.util.Optional;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

/** L'entreprise elle-meme (table stores) : son identifiant est le storeId de l'utilisateur. */
@NoRepositoryBean
public interface TenantRepository<T, ID> extends Repository<T, ID> {

    Optional<T> findById(ID id);

    <S extends T> S save(S entity);

    <S extends T> S saveAndFlush(S entity);
}
