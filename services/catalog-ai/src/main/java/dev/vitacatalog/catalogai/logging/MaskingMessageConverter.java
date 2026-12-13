package dev.vitacatalog.catalogai.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/** Logback {@code %m}/{@code %msg}/{@code %message} with {@link LogMasker} applied. Wired in logback-spring.xml. */
public class MaskingMessageConverter extends MessageConverter {

	@Override
	public String convert(ILoggingEvent event) {
		return LogMasker.mask(super.convert(event));
	}

}
