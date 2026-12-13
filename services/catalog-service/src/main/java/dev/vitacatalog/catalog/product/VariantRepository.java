package dev.vitacatalog.catalog.product;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface VariantRepository extends JpaRepository<VariantEntity, UUID> {

	List<VariantEntity> findByProductIdOrderByCreatedAtAscIdAsc(UUID productId);

	List<VariantEntity> findByProductIdInOrderByCreatedAtAscIdAsc(Collection<UUID> productIds);

	Optional<VariantEntity> findByIdAndProductId(UUID id, UUID productId);

	long countByProductIdAndLifecycleState(UUID productId, LifecycleState state);

	boolean existsBySku(String sku);

}
