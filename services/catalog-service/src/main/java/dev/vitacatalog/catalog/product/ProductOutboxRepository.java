package dev.vitacatalog.catalog.product;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ProductOutboxRepository extends JpaRepository<ProductOutboxEntity, Long> {

	List<ProductOutboxEntity> findAllByOrderById(Limit limit);

	/** Takes a PostgreSQL advisory lock until the transaction ends. False if another transaction has it. */
	@Query(value = "select pg_try_advisory_xact_lock(:key)", nativeQuery = true)
	boolean tryLock(@Param("key") long key);

}
