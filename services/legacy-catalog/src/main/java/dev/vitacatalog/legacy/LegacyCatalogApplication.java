package dev.vitacatalog.legacy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Deliberately messy (ADR 0008). README.md lists the quirks; anything else that looks wrong is a bug. */
@SpringBootApplication
public class LegacyCatalogApplication {

	public static void main(String[] args) {
		SpringApplication.run(LegacyCatalogApplication.class, args);
	}

}
