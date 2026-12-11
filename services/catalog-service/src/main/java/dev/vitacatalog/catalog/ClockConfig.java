package dev.vitacatalog.catalog;

import java.time.Clock;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One injectable clock, so timestamps are UTC everywhere and tests can control time.
 * It ticks in microseconds, PostgreSQL's timestamp precision, so a resource's timestamps read the same
 * in the response to a write as in later reads.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfig {

	@Bean
	Clock clock() {
		return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
	}

}
