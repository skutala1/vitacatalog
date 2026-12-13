package dev.vitacatalog.catalogai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CatalogAiApplication {

	public static void main(String[] args) {
		SpringApplication.run(CatalogAiApplication.class, args);
	}

}
