package dev.vitacatalog.catalogai.backfill;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface BackfillItemRepository extends JpaRepository<BackfillItemEntity, UUID> {

	List<BackfillItemEntity> findByJobIdOrderByProductId(UUID jobId);

}
