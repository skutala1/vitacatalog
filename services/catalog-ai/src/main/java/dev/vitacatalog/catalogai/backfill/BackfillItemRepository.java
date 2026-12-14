package dev.vitacatalog.catalogai.backfill;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface BackfillItemRepository extends JpaRepository<BackfillItemEntity, UUID> {

}
