package dev.vitacatalog.catalogai.logging;

import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

import ch.qos.logback.classic.spi.IThrowableProxy;

/**
 * Boot's default exception converter ({@code %wEx}) with {@link LogMasker} applied, so exception
 * messages and their causes in stack traces are masked too. Wired in logback-spring.xml.
 */
public class MaskingThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {

	@Override
	protected String throwableProxyToString(IThrowableProxy tp) {
		return LogMasker.mask(super.throwableProxyToString(tp));
	}

}
