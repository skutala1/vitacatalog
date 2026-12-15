package dev.vitacatalog.catalogai.backfill;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface BackfillSuggestionRepository extends JpaRepository<BackfillSuggestionEntity, UUID> {

	/** Locks the row, so that decisions about the same suggestion wait for each other. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BackfillSuggestionEntity> findWithLockById(UUID id);

	List<BackfillSuggestionEntity> findByItemIdInOrderByAttributeCode(Collection<UUID> itemIds);

}
