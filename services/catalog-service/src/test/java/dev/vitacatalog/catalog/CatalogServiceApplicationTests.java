package dev.vitacatalog.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CatalogServiceApplicationTests {

	@Test
	void contextLoads() {
	}


	@Test
	void ciProofAlwaysFails() {
		org.junit.jupiter.api.Assertions.fail("CI proof: this PR must go red");
	}

}
