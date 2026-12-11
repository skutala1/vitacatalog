package dev.vitacatalog.catalog.registry;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttributeDefinitionRepository extends JpaRepository<AttributeDefinitionEntity, String> {

	/** One keyset page, sorted by code. Null filters match everything; {@code after} is exclusive. */
	@Query("""
			select a from AttributeDefinitionEntity a
			where (:level is null or a.level = :level)
			  and (:status is null or a.status = :status)
			  and (:after is null or a.code > :after)
			order by a.code""")
	List<AttributeDefinitionEntity> page(@Param("level") AttributeLevel level, @Param("status") RegistryStatus status,
			@Param("after") String after, Limit limit);

}
