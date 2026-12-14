package dev.vitacatalog.catalogai.backfill;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface BackfillJobRepository extends JpaRepository<BackfillJobEntity, UUID> {

	boolean existsByStatusIn(Collection<JobStatus> statuses);

	List<BackfillJobEntity> findByStatus(JobStatus status);

	List<BackfillJobEntity> findByStatusAndUpdatedAtBefore(JobStatus status, Instant time);

}
