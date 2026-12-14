package dev.vitacatalog.catalogai.backfill;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface BackfillResultRepository extends JpaRepository<BackfillResultEntity, UUID> {

	List<BackfillResultEntity> findByItemIdIn(Collection<UUID> itemIds);

}
