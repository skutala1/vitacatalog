package dev.vitacatalog.catalogai.backfill;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import dev.vitacatalog.catalogai.api.BackfillJobsApi;
import dev.vitacatalog.catalogai.api.model.BackfillJob;
import dev.vitacatalog.catalogai.api.model.BackfillJobRequest;
import dev.vitacatalog.catalogai.api.model.BackfillResults;

@RestController
class BackfillJobsController implements BackfillJobsApi {

	private final BackfillService service;

	private final BackfillJobs jobs;

	private final BackfillResultStore results;

	BackfillJobsController(BackfillService service, BackfillJobs jobs, BackfillResultStore results) {
		this.service = service;
		this.jobs = jobs;
		this.results = results;
	}

	@Override
	public ResponseEntity<BackfillJob> createBackfillJob(BackfillJobRequest request) {
		BackfillJob job = service.submit(request.getItems());
		URI location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").build(job.getId());
		return ResponseEntity.accepted().location(location).body(job);
	}

	@Override
	public ResponseEntity<BackfillJob> getBackfillJob(UUID jobId) {
		return ResponseEntity.ok(jobs.get(jobId));
	}

	@Override
	public ResponseEntity<BackfillResults> getBackfillResults(UUID jobId) {
		return ResponseEntity.ok(results.read(jobId));
	}

}
