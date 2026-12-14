package dev.vitacatalog.catalogai.backfill;

import org.springframework.boot.test.context.TestComponent;

/** Does what the schedule does, for tests outside this package. */
@TestComponent
public class CollectorRunner {

	private final BackfillCollector collector;

	CollectorRunner(BackfillCollector collector) {
		this.collector = collector;
	}

	public void run() {
		collector.collect();
	}

}
