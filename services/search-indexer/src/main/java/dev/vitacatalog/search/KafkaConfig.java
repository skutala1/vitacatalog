package dev.vitacatalog.search;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration(proxyBeanMethods = false)
class KafkaConfig {

	/** Tries again for ever: a skipped message would leave the index wrong without anyone noticing (ADR 0014). */
	@Bean
	DefaultErrorHandler errorHandler() {
		var backOff = new ExponentialBackOff(1_000, 2);
		backOff.setMaxInterval(30_000);
		return new DefaultErrorHandler(backOff);
	}

}
