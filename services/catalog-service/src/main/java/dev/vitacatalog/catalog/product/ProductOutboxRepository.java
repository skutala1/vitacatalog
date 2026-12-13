package dev.vitacatalog.catalog.product;

import org.springframework.data.jpa.repository.JpaRepository;

interface ProductOutboxRepository extends JpaRepository<ProductOutboxEntity, Long> {

}
