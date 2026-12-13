package dev.vitacatalog.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** What ADR 0008 does not exempt: access control, CSRF, injection, escaping and logging. */
@ExtendWith(OutputCaptureExtension.class)
class SecurityTests extends LegacyTestSupport {

	private static final String MARKER = "zq-marker-7731";

	@ParameterizedTest
	@ValueSource(strings = { "/admin/products", "/admin/products/new", "/admin/products/1" })
	void adminPagesNeedALogin(String uri) {
		assertThat(get(uri)).hasStatus(HttpStatus.FOUND);
		assertThat(get(uri).getResponse().getRedirectedUrl()).endsWith("/login");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/admin/products", "/admin/products/1" })
	void adminWritesNeedALoginAndACsrfToken(String uri) {
		assertThat(mvc.post().uri(uri).with(csrf()).param("sku", "X").exchange()).hasStatus(HttpStatus.FOUND);
		assertThat(mvc.post().uri(uri).with(user("admin").roles("ADMIN")).param("sku", "X").exchange())
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(mvc.post().uri(uri).with(user("other").roles("USER")).with(csrf()).param("sku", "X").exchange())
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void onlyTheRightPasswordLogsIn() {
		assertThat(login(PASSWORD).getResponse().getRedirectedUrl()).isEqualTo("/");
		assertThat(login("wrong").getResponse().getRedirectedUrl()).isEqualTo("/login?error");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/products", "/products/1", "/api/products", "/api/products/1", "/legacy.css" })
	void publicPagesAnswerHeadToo(String uri) {
		assertThat(mvc.head().uri(uri).exchange()).hasStatusOk();
	}

	@Test
	void unlistedPathsAreRefusedEvenForTheAdmin() {
		assertThat(adminGet("/something-else")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(mvc.post().uri("/api/products").with(user("admin").roles("ADMIN")).with(csrf()).exchange())
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@ParameterizedTest
	@ValueSource(strings = { "' OR '1'='1", "'; DROP TABLE products; --", "x') OR 1=1 --" })
	void searchTextIsNeverSql(String q) {
		assertThat(get("/products?q={q}", q)).hasStatusOk().bodyText().contains("No products found.");
		assertThat(get("/products?category={q}", q)).hasStatusOk().bodyText().contains("No products found.");
		assertThat(get("/products?sort={q}", q)).hasStatusOk().bodyText().contains("Liquid Iron");
		assertThat(get("/api/products?q={q}", q)).hasStatusOk().bodyJson().isStrictlyEqualTo("[]");
	}

	@Test
	void outputIsEscaped() {
		String script = "<script>alert(1)</script>";
		jdbc.update("UPDATE products SET name = ?, extra = ?, description = ?", script, script, script);
		assertThat(body(get("/products?q={q}", script))).doesNotContain("<script>").contains("&lt;script&gt;");
		assertThat(body(get("/products/1"))).doesNotContain("<script>").contains("&lt;script&gt;");
		assertThat(body(adminGet("/admin/products"))).doesNotContain("<script>").contains("&lt;script&gt;");
		assertThat(body(adminGet("/admin/products/1"))).doesNotContain("<script>").contains("&lt;script&gt;");
	}

	@Test
	void badInputIsRefusedAndNeverLogged(CapturedOutput output) {
		assertThat(get("/products/" + MARKER)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get("/api/products/" + MARKER)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get("/products?q={q}", MARKER + "\0")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get("/products?q={q}", MARKER)).hasStatusOk();
		assertThat(adminPost("/admin/products", "sku", MARKER, "name", MARKER, "price_us", MARKER)).hasStatusOk();
		assertThat(adminPost("/admin/products", "sku", MARKER + "\0", "name", "x", "price_us", "1"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(output.getAll()).doesNotContain(MARKER);
	}

	/** Without the driver setting, PostgreSQL's detail quotes the whole row: "Failing row contains (...)". */
	@Test
	void databaseErrorsDoNotQuoteValues() {
		Throwable error = catchThrowable(
				() -> jdbc.update("INSERT INTO products (sku, name, price_us) VALUES (?, NULL, 1)", MARKER));
		assertThat(error).isNotNull();
		assertThat(Throwables.getStackTrace(error)).contains("not-null constraint").doesNotContain(MARKER);
	}

	@Test
	void doesNotStartWithoutAUsablePassword() {
		// Reads the real application.yml, without this machine's environment variables.
		var app = new ApplicationContextRunner()
			.withInitializer(context -> context.getEnvironment().getPropertySources().remove("systemEnvironment"))
			.withInitializer(new ConfigDataApplicationContextInitializer())
			.withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
			.withUserConfiguration(AdminAccount.class);
		app.run(context -> assertThat(context).hasFailed());
		for (String password : new String[] { "", "            ", "too-short" }) {
			app.withPropertyValues("LEGACY_ADMIN_PASSWORD=" + password)
				.run(context -> assertThat(context).hasFailed());
		}
		app.withPropertyValues("LEGACY_ADMIN_PASSWORD=" + PASSWORD)
			.run(context -> assertThat(context).hasNotFailed());
	}

	private MvcTestResult login(String password) {
		return mvc.post().uri("/login").with(csrf()).param("username", "admin").param("password", password).exchange();
	}

}
