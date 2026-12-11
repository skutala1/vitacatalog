package dev.vitacatalog.catalog.registry;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductTypeRepository extends JpaRepository<ProductTypeEntity, String> {

	@Query("""
			select t from ProductTypeEntity t
			where (:status is null or t.status = :status)
			order by t.code""")
	List<ProductTypeEntity> findAllSorted(@Param("status") RegistryStatus status);

}
