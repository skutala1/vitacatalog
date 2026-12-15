package dev.vitacatalog.catalogai.backfill;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Runs {@link BackfillCollector}. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class BackfillSchedulingConfig {

}
