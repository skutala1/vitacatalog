package dev.vitacatalog.catalog.product;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Every write to a product or its variants reports it here, in the same transaction (ADR 0011). */
@Component
class ProductOutbox {

	private final ProductOutboxRepository rows;

	private final Clock clock;

	ProductOutbox(ProductOutboxRepository rows, Clock clock) {
		this.rows = rows;
		this.clock = clock;
	}

	/** Fails without a transaction: the note and the change must be saved together or not at all. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void changed(UUID productId) {
		rows.save(new ProductOutboxEntity(productId, clock.instant()));
	}

}
