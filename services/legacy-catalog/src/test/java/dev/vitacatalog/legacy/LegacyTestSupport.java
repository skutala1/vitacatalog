package dev.vitacatalog.legacy;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.io.UnsupportedEncodingException;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Base for tests over HTTP against real PostgreSQL. Every test starts from the seed data (data.sql). */
@SpringBootTest(properties = "legacy.admin.password=" + LegacyTestSupport.PASSWORD)
@AutoConfigureMockMvc
@Import(LegacyTestSupport.Database.class)
abstract class LegacyTestSupport {

	static final String PASSWORD = "synthetic-test-password";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void resetToSeedData(@Autowired DataSource dataSource) {
		jdbc.execute("TRUNCATE products, inventory");
		new ResourceDatabasePopulator(new ClassPathResource("data.sql")).execute(dataSource);
	}

	MvcTestResult get(String uri, Object... variables) {
		return mvc.get().uri(uri, variables).exchange();
	}

	MvcTestResult adminGet(String uri) {
		return mvc.get().uri(uri).with(user("admin").roles("ADMIN")).exchange();
	}

	/** Posts a form as the admin: name, value, name, value... */
	MvcTestResult adminPost(String uri, String... fields) {
		var request = mvc.post().uri(uri).with(user("admin").roles("ADMIN")).with(csrf());
		for (int i = 0; i < fields.length; i += 2) {
			request.param(fields[i], fields[i + 1]);
		}
		return request.exchange();
	}

	static String body(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Database {

		// Keep the major version in step with compose.yaml.
		@Bean
		@ServiceConnection
		PostgreSQLContainer postgres() {
			return new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));
		}

	}

}
