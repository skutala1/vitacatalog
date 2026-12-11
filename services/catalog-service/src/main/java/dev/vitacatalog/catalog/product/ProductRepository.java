package dev.vitacatalog.catalog.product;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<ProductEntity, UUID>, ProductSearch {

	boolean existsBySlug(String slug);

	/**
	 * Loads the product with {@code SELECT ... FOR UPDATE}. Every write that changes a product's
	 * lifecycle or any of its variants takes this lock first, so invariants that span the product and
	 * its variants (an active product keeps an active variant) hold under concurrent requests.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from ProductEntity p where p.id = :id")
	Optional<ProductEntity> findByIdForUpdate(@Param("id") UUID id);

}
