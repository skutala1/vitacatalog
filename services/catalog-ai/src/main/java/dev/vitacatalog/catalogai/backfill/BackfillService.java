package dev.vitacatalog.catalogai.backfill;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import dev.vitacatalog.catalogai.api.model.BackfillItem;
import dev.vitacatalog.catalogai.api.model.BackfillJob;
import dev.vitacatalog.catalogai.api.model.FieldError;
import dev.vitacatalog.catalogai.backfill.BackfillJobs.NewJob;
import dev.vitacatalog.catalogai.catalog.AttributeRegistry;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.claude.BatchNotCreatedException;
import dev.vitacatalog.catalogai.claude.LabelBatches;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Starts backfill jobs (ADR 0012). The job is saved before Claude is called, so a paid batch always has a record. */
@Service
class BackfillService {

	private static final Logger log = LoggerFactory.getLogger(BackfillService.class);

	private static final String MAY_EXIST = "The batch may exist anyway. Check the batches in the Claude Console before "
			+ "you submit the labels again.";

	private final BackfillJobs jobs;

	private final AttributeRegistry registry;

	private final LabelBatches batches;

	BackfillService(BackfillJobs jobs, AttributeRegistry registry, LabelBatches batches) {
		this.jobs = jobs;
		this.registry = registry;
		this.batches = batches;
	}

	BackfillJob submit(List<BackfillItem> items) {
		refuseDuplicates(items);
		closeInterruptedJobs();
		jobs.requireNoneOpen();
		Map<String, List<AttributeDefinition>> attributesByType = attributesByType(items);

		NewJob job = jobs.open(items);
		String batchId;
		try {
			batchId = batches.submit(job.items().stream()
				.map(item -> new LabelBatches.Label(item.getId().toString(), item.getLabelText(), item.getProductType()))
				.toList(), attributesByType);
		}
		catch (BatchNotCreatedException ex) {
			saveFailure(job.id(), ex.isCertain() ? FailureReason.SUBMISSION_REFUSED : FailureReason.SUBMISSION_UNCLEAR);
			throw new ApiException(ProblemType.AI_UNAVAILABLE, ex.isCertain() ? "No batch was created." : MAY_EXIST);
		}
		try {
			return jobs.running(job.id(), batchId);
		}
		catch (RuntimeException ex) {
			// The job stays open until closeInterrupted fails it.
			log.error("Batch {} of backfill job {} exists, but its id couldn't be saved: {}", batchId, job.id(),
					ex.getClass().getName());
			throw new ApiException(ProblemType.AI_UNAVAILABLE, MAY_EXIST);
		}
	}

	private void closeInterruptedJobs() {
		try {
			jobs.closeInterrupted();
		}
		catch (OptimisticLockingFailureException ex) {
			log.info("Another request closed the interrupted backfill job first");
		}
	}

	/** If this fails too, the caller still has to learn what happened to the batch. closeInterrupted fails the job later. */
	private void saveFailure(UUID jobId, FailureReason reason) {
		try {
			jobs.failed(jobId, reason);
		}
		catch (RuntimeException ex) {
			log.error("The failure of backfill job {} couldn't be saved: {}", jobId, ex.getClass().getName());
		}
	}

	private static void refuseDuplicates(List<BackfillItem> items) {
		List<FieldError> errors = new ArrayList<>();
		Set<UUID> seen = new HashSet<>();
		for (int i = 0; i < items.size(); i++) {
			if (items.get(i) == null) {
				errors.add(ApiException.fieldError("/items/" + i, "required", "Must not be null"));
			}
			else if (!seen.add(items.get(i).getProductId())) {
				errors.add(ApiException.fieldError("/items/" + i + "/productId", "duplicate-product",
						"This product is in the job already"));
			}
		}
		refuse(errors);
	}

	private Map<String, List<AttributeDefinition>> attributesByType(List<BackfillItem> items) {
		Map<String, Optional<List<AttributeDefinition>>> found = new HashMap<>();
		List<FieldError> errors = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			Optional<List<AttributeDefinition>> attributes = found.computeIfAbsent(items.get(i).getProductType(),
					registry::settableAttributes);
			String pointer = "/items/" + i + "/productType";
			if (attributes.isEmpty()) {
				errors.add(ApiException.fieldError(pointer, "unknown-product-type", "No product type with this code"));
			}
			else if (attributes.get().isEmpty()) {
				errors.add(ApiException.fieldError(pointer, "no-attributes", "This product type has no active attributes"));
			}
		}
		refuse(errors);
		Map<String, List<AttributeDefinition>> attributesByType = new HashMap<>();
		found.forEach((type, attributes) -> attributesByType.put(type, attributes.orElseThrow()));
		return attributesByType;
	}

	private static void refuse(List<FieldError> errors) {
		if (!errors.isEmpty()) {
			throw ApiException.validation(errors);
		}
	}

}
