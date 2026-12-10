package com.eranitor.tcc.testinfra;

import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Minimal Spring context: no TccApplication, JPA scan or incomplete baseline validation. */
@SpringBootTest(classes = SmokeContextPostgresIT.SmokeConfiguration.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("ciclo-integration")
@org.junit.jupiter.api.extension.ExtendWith(SmokeContextPostgresIT.HarnessLifecycle.class)
class SmokeContextPostgresIT {
    private static PostgresHarness harness;
    private static java.util.Map<String, String> properties;
    static PostgresHarness completedHarness() { return harness; }
    static java.util.Map<String, String> lastProperties() { return properties; }

    private record HarnessResource(PostgresHarness owner)
            implements org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource, AutoCloseable {
        @Override public void close() { owner.close(); }
    }

    static class HarnessLifecycle implements org.junit.jupiter.api.extension.BeforeAllCallback {
        @Override public void beforeAll(org.junit.jupiter.api.extension.ExtensionContext context) {
            harness = PostgresHarness.start();
            // The class-scoped store is closed even if Spring injection/context creation fails.
            context.getStore(org.junit.jupiter.api.extension.ExtensionContext.Namespace.create(HarnessLifecycle.class))
                    .put("smoke-harness", new HarnessResource(harness));
        }
    }
    @Autowired DataSource datasource;
    @Autowired Environment environment;

    @DynamicPropertySource static void containerProperties(DynamicPropertyRegistry registry) {
        properties = harness.runtimeProperties(); // Flyway already ran in the managed class scope.
        properties.forEach((key, value) -> registry.add(key, () -> value));
    }

    @Test void springUsesOnlyAuthorizedRuntimeConnection() throws Exception {
        try (Connection connection = datasource.getConnection(); var result = connection.createStatement().executeQuery("select current_user")) {
            assertEquals(17, connection.getMetaData().getDatabaseMajorVersion());
            assertTrue(result.next()); assertEquals("smoke_runtime", result.getString(1));
        }
        assertEquals("false", environment.getProperty("spring.flyway.enabled"));
        assertEquals("never", environment.getProperty("spring.sql.init.mode"));
        assertEquals("false", environment.getProperty("api.security.token.legacy-email.enabled"));
        assertEquals(1, harness.flyway().info().applied().length);
    }

    @Configuration(proxyBeanMethods = false)
    static class SmokeConfiguration {
        @Bean DataSource dataSource(Environment environment) {
            var dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName(environment.getRequiredProperty("spring.datasource.driver-class-name"));
            dataSource.setUrl(environment.getRequiredProperty("spring.datasource.url"));
            dataSource.setUsername(environment.getRequiredProperty("spring.datasource.username"));
            dataSource.setPassword(environment.getRequiredProperty("spring.datasource.password"));
            return dataSource;
        }
    }
    @SpringBootTest(classes = FailingConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
    static class FailingContextFixture extends SmokeContextPostgresIT {}

    static final class DeliberateContextFailure extends RuntimeException {
        DeliberateContextFailure() { super("DELIBERATE_SMOKE_CONTEXT_FAILURE"); }
    }

    @Configuration(proxyBeanMethods = false)
    static class FailingConfiguration extends SmokeConfiguration {
        @Bean Object deliberateFailure() { throw new DeliberateContextFailure(); }
    }

}
